import { BadRequestException, Injectable, NotFoundException, UnauthorizedException } from '@nestjs/common';
import { type AuthDto } from 'src/dtos/auth.dto.js';
import {
  SecretFolderAssetItemDto,
  SecretFolderCreateDto,
  SecretFolderResponseDto,
  SecretFolderUnlockDto,
  SecretFolderUnlockResponseDto,
  SecretFolderUpdateDto,
} from 'src/dtos/secret-folder.dto.js';
import { CryptoRepository } from 'src/repositories/crypto.repository.js';
import { SecretFolderRepository, type SecretFolderWithCount } from 'src/repositories/secret-folder.repository.js';
import { asDateTimeString } from 'src/utils/date.js';

const BCRYPT_ROUNDS = 10;
const UNLOCK_TTL_SECONDS = 15 * 60;

interface SecretFolderTokenPayload {
  sub: string;
  folderId: string;
  purpose: 'secret-folder';
}

@Injectable()
export class SecretFolderService {
  constructor(
    private repository: SecretFolderRepository,
    private cryptoRepository: CryptoRepository,
  ) {}

  private getJwtSecret(): string {
    return (
      process.env.IMMICH_SECRET_FOLDER_JWT_SECRET ||
      process.env.DB_PASSWORD ||
      'immich-secret-folder-fallback-key'
    );
  }

  private mapFolder(folder: SecretFolderWithCount): SecretFolderResponseDto {
    return {
      id: folder.id,
      name: folder.name,
      assetCount: Number(folder.assetCount ?? 0),
      createdAt: asDateTimeString(folder.createdAt),
      updatedAt: asDateTimeString(folder.updatedAt),
    };
  }

  private assertFolderToken(auth: AuthDto, folderId: string, token?: string): void {
    if (!token) {
      throw new UnauthorizedException('Se requiere desbloquear la carpeta secreta con su PIN.');
    }
    try {
      const payload = this.cryptoRepository.verifyJwt<SecretFolderTokenPayload>(token, this.getJwtSecret());
      if (payload.purpose !== 'secret-folder' || payload.sub !== auth.user.id || payload.folderId !== folderId) {
        throw new UnauthorizedException('Token de carpeta secreta invÃ¡lido para este usuario o carpeta.');
      }
    } catch {
      throw new UnauthorizedException('La sesiÃ³n de la carpeta secreta expirÃ³ o es invÃ¡lida. Ingresa el PIN nuevamente.');
    }
  }

  async list(auth: AuthDto): Promise<SecretFolderResponseDto[]> {
    const folders = await this.repository.listByUser(auth.user.id);
    return folders.map((folder) => this.mapFolder(folder));
  }

  async create(auth: AuthDto, dto: SecretFolderCreateDto): Promise<SecretFolderResponseDto> {
    const pinHash = await this.cryptoRepository.hashBcrypt(dto.pin, BCRYPT_ROUNDS);
    try {
      const created = await this.repository.create(auth.user.id, dto.name.trim(), pinHash);
      return this.mapFolder({ ...created, assetCount: 0 });
    } catch {
      throw new BadRequestException('Ya existe una carpeta secreta con ese nombre.');
    }
  }

  async update(auth: AuthDto, folderId: string, dto: SecretFolderUpdateDto): Promise<SecretFolderResponseDto> {
    const folder = await this.repository.getById(auth.user.id, folderId);
    if (!folder) {
      throw new NotFoundException('Carpeta secreta no encontrada.');
    }

    const validPin = this.cryptoRepository.compareBcrypt(dto.currentPin, folder.pinHash);
    if (!validPin) {
      throw new UnauthorizedException('PIN actual incorrecto.');
    }

    const updates: { name?: string; pinHash?: string } = {};
    if (dto.name && dto.name.trim().length > 0) {
      updates.name = dto.name.trim();
    }
    if (dto.newPin) {
      updates.pinHash = await this.cryptoRepository.hashBcrypt(dto.newPin, BCRYPT_ROUNDS);
    }

    if (Object.keys(updates).length > 0) {
      await this.repository.update(folderId, updates);
    }

    const refreshed = await this.repository.getById(auth.user.id, folderId);
    if (!refreshed) {
      throw new NotFoundException('Carpeta secreta no encontrada.');
    }
    return this.mapFolder(refreshed);
  }

  async unlock(auth: AuthDto, folderId: string, dto: SecretFolderUnlockDto): Promise<SecretFolderUnlockResponseDto> {
    const folder = await this.repository.getById(auth.user.id, folderId);
    if (!folder) {
      throw new NotFoundException('Carpeta secreta no encontrada.');
    }

    const validPin = this.cryptoRepository.compareBcrypt(dto.pin, folder.pinHash);
    if (!validPin) {
      throw new UnauthorizedException('PIN incorrecto.');
    }

    const payload: SecretFolderTokenPayload = {
      sub: auth.user.id,
      folderId: folder.id,
      purpose: 'secret-folder',
    };
    const token = this.cryptoRepository.signJwt(payload, this.getJwtSecret(), {
      expiresIn: UNLOCK_TTL_SECONDS,
    });
    const expiresAt = new Date(Date.now() + UNLOCK_TTL_SECONDS * 1000).toISOString();

    return {
      token,
      expiresAt,
      folder: this.mapFolder(folder),
    };
  }

  async remove(auth: AuthDto, folderId: string, token?: string): Promise<void> {
    const folder = await this.repository.getById(auth.user.id, folderId);
    if (!folder) {
      throw new NotFoundException('Carpeta secreta no encontrada.');
    }
    this.assertFolderToken(auth, folderId, token);
    await this.repository.deleteAndRestoreAssets(auth.user.id, folderId);
  }

  async assertAssetAccess(auth: AuthDto, folderId: string, assetId: string, token?: string): Promise<AuthDto> {
    this.assertFolderToken(auth, folderId, token);
    const exists = await this.repository.hasAssetInFolder(auth.user.id, folderId, assetId);
    if (!exists) {
      throw new NotFoundException('Elemento no encontrado en esta carpeta secreta.');
    }
    return {
      ...auth,
      session: auth.session
        ? { ...auth.session, hasElevatedPermission: true }
        : ({ id: 'secret-folder', hasElevatedPermission: true } as AuthDto['session']),
    };
  }

  async getAssets(auth: AuthDto, folderId: string, token?: string): Promise<SecretFolderAssetItemDto[]> {
    const folder = await this.repository.getById(auth.user.id, folderId);
    if (!folder) {
      throw new NotFoundException('Carpeta secreta no encontrada.');
    }
    this.assertFolderToken(auth, folderId, token);
    const items = await this.repository.getFolderAssets(auth.user.id, folderId);
    return items.map((item) => ({
      id: item.id,
      type: item.type,
      originalFileName: item.originalFileName,
      localDateTime: asDateTimeString(item.localDateTime),
      duration: item.duration != null ? String(item.duration) : null,
    }));
  }

  async addAssets(auth: AuthDto, folderId: string, assetIds: string[], _token?: string): Promise<{ count: number }> {
    const folder = await this.repository.getById(auth.user.id, folderId);
    if (!folder) {
      throw new NotFoundException('Carpeta secreta no encontrada.');
    }
    const count = await this.repository.addAssetsToFolder(auth.user.id, folderId, assetIds);
    return { count };
  }

  async removeAssets(auth: AuthDto, folderId: string, assetIds: string[], token?: string): Promise<{ count: number }> {
    const folder = await this.repository.getById(auth.user.id, folderId);
    if (!folder) {
      throw new NotFoundException('Carpeta secreta no encontrada.');
    }
    this.assertFolderToken(auth, folderId, token);
    const count = await this.repository.removeAssetsFromFolder(auth.user.id, folderId, assetIds);
    return { count };
  }
}
