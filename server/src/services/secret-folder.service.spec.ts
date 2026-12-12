import { BadRequestException, NotFoundException, UnauthorizedException } from '@nestjs/common';
import type { AuthDto } from 'src/dtos/auth.dto.js';
import { CryptoRepository } from 'src/repositories/crypto.repository.js';
import type { SecretFolderRepository } from 'src/repositories/secret-folder.repository.js';
import { SecretFolderService } from 'src/services/secret-folder.service.js';
import { beforeEach, describe, expect, it, vi } from 'vitest';

describe(SecretFolderService.name, () => {
  let sut: SecretFolderService;
  let repositoryMock: {
    listByUser: ReturnType<typeof vi.fn>;
    getById: ReturnType<typeof vi.fn>;
    create: ReturnType<typeof vi.fn>;
    update: ReturnType<typeof vi.fn>;
    deleteAndRestoreAssets: ReturnType<typeof vi.fn>;
    getFolderAssets: ReturnType<typeof vi.fn>;
    addAssetsToFolder: ReturnType<typeof vi.fn>;
    removeAssetsFromFolder: ReturnType<typeof vi.fn>;
  };
  let crypto: CryptoRepository;

  const auth = {
    user: { id: '11111111-1111-4111-8111-111111111111' },
  } as AuthDto;

  beforeEach(() => {
    repositoryMock = {
      listByUser: vi.fn(),
      getById: vi.fn(),
      create: vi.fn(),
      update: vi.fn(),
      deleteAndRestoreAssets: vi.fn(),
      getFolderAssets: vi.fn(),
      addAssetsToFolder: vi.fn(),
      removeAssetsFromFolder: vi.fn(),
    };
    crypto = new CryptoRepository();
    sut = new SecretFolderService(repositoryMock as unknown as SecretFolderRepository, crypto);
  });

  it('creates a secret folder with a bcrypt-hashed PIN', async () => {
    const now = new Date();
    repositoryMock.create.mockImplementation(async (userId: string, name: string, pinHash: string) => ({
      id: '22222222-2222-4222-8222-222222222222',
      userId,
      name,
      pinHash,
      createdAt: now,
      updatedAt: now,
    }));

    const result = await sut.create(auth, { name: 'Documentos', pin: '1234' });
    expect(result.name).toBe('Documentos');
    expect(result.assetCount).toBe(0);
    const savedHash = repositoryMock.create.mock.calls[0][2] as string;
    expect(savedHash).not.toBe('1234');
    expect(crypto.compareBcrypt('1234', savedHash)).toBe(true);
  });

  it('throws BadRequestException on duplicate folder name', async () => {
    repositoryMock.create.mockRejectedValue(new Error('duplicate key'));
    await expect(sut.create(auth, { name: 'Duplicada', pin: '1234' })).rejects.toThrow(BadRequestException);
  });

  it('unlocks a folder with valid PIN and grants scoped asset access', async () => {
    const pinHash = await crypto.hashBcrypt('9876', 4);
    const now = new Date();
    const folder = {
      id: '33333333-3333-4333-8333-333333333333',
      userId: auth.user.id,
      name: 'Personal',
      pinHash,
      createdAt: now,
      updatedAt: now,
      assetCount: 1,
    };
    repositoryMock.getById.mockResolvedValue(folder);
    repositoryMock.getFolderAssets.mockResolvedValue([
      {
        id: '44444444-4444-4444-8444-444444444444',
        type: 'IMAGE',
        originalFileName: 'foto.jpg',
        localDateTime: now,
        duration: null,
      },
    ]);

    await expect(sut.unlock(auth, folder.id, { pin: '0000' })).rejects.toThrow(UnauthorizedException);

    const unlocked = await sut.unlock(auth, folder.id, { pin: '9876' });
    expect(unlocked.token).toBeTruthy();

    await expect(sut.getAssets(auth, folder.id, undefined)).rejects.toThrow(UnauthorizedException);

    const assets = await sut.getAssets(auth, folder.id, unlocked.token);
    expect(assets).toHaveLength(1);
    expect(assets[0].originalFileName).toBe('foto.jpg');
  });

  it('throws NotFoundException when folder does not exist', async () => {
    repositoryMock.getById.mockResolvedValue(undefined);
    await expect(sut.unlock(auth, '55555555-5555-4555-8555-555555555555', { pin: '1234' })).rejects.toThrow(
      NotFoundException,
    );
  });
});
