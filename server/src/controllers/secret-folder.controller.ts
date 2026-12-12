import {
  Body,
  Controller,
  Delete,
  Get,
  Headers,
  HttpCode,
  HttpStatus,
  Next,
  Param,
  Patch,
  Post,
  Query,
  Res,
} from '@nestjs/common';
import { ApiExcludeController } from '@nestjs/swagger';
import { type NextFunction, type Response } from 'express';
import { type AuthDto } from 'src/dtos/auth.dto.js';
import {
  SecretFolderAssetItemDto,
  SecretFolderAssetsDto,
  SecretFolderCreateDto,
  SecretFolderResponseDto,
  SecretFolderUnlockDto,
  SecretFolderUnlockResponseDto,
  SecretFolderUpdateDto,
} from 'src/dtos/secret-folder.dto.js';
import { AssetMediaSize } from 'src/dtos/asset-media.dto.js';
import { Auth, Authenticated } from 'src/middleware/auth.guard.js';
import { AssetMediaService } from 'src/services/asset-media.service.js';
import { LoggingRepository } from 'src/repositories/logging.repository.js';
import { SecretFolderService } from 'src/services/secret-folder.service.js';
import { ImmichFileResponse, sendFile } from 'src/utils/file.js';
import { UUIDv7ParamDto } from 'src/validation.js';

const SECRET_FOLDER_TOKEN_HEADER = 'x-secret-folder-token';

@ApiExcludeController()
@Controller('secret-folders')
export class SecretFolderController {
  private readonly logger: LoggingRepository;

  constructor(
    private service: SecretFolderService,
    private assetMediaService: AssetMediaService,
    logger: LoggingRepository,
  ) {
    this.logger = logger;
  }

  @Get()
  @Authenticated()
  listSecretFolders(@Auth() auth: AuthDto): Promise<SecretFolderResponseDto[]> {
    return this.service.list(auth);
  }

  @Post()
  @Authenticated()
  createSecretFolder(@Auth() auth: AuthDto, @Body() dto: SecretFolderCreateDto): Promise<SecretFolderResponseDto> {
    return this.service.create(auth, dto);
  }

  @Patch(':id')
  @Authenticated()
  updateSecretFolder(
    @Auth() auth: AuthDto,
    @Param() { id }: UUIDv7ParamDto,
    @Body() dto: SecretFolderUpdateDto,
  ): Promise<SecretFolderResponseDto> {
    return this.service.update(auth, id, dto);
  }

  @Delete(':id')
  @Authenticated()
  @HttpCode(HttpStatus.NO_CONTENT)
  deleteSecretFolder(
    @Auth() auth: AuthDto,
    @Param() { id }: UUIDv7ParamDto,
    @Headers(SECRET_FOLDER_TOKEN_HEADER) token?: string,
  ): Promise<void> {
    return this.service.remove(auth, id, token);
  }

  @Post(':id/unlock')
  @Authenticated()
  @HttpCode(HttpStatus.OK)
  unlockSecretFolder(
    @Auth() auth: AuthDto,
    @Param() { id }: UUIDv7ParamDto,
    @Body() dto: SecretFolderUnlockDto,
  ): Promise<SecretFolderUnlockResponseDto> {
    return this.service.unlock(auth, id, dto);
  }

  @Get(':id/assets')
  @Authenticated()
  getSecretFolderAssets(
    @Auth() auth: AuthDto,
    @Param() { id }: UUIDv7ParamDto,
    @Headers(SECRET_FOLDER_TOKEN_HEADER) token?: string,
  ): Promise<SecretFolderAssetItemDto[]> {
    return this.service.getAssets(auth, id, token);
  }

  @Post(':id/assets')
  @Authenticated()
  @HttpCode(HttpStatus.OK)
  addAssetsToSecretFolder(
    @Auth() auth: AuthDto,
    @Param() { id }: UUIDv7ParamDto,
    @Body() dto: SecretFolderAssetsDto,
    @Headers(SECRET_FOLDER_TOKEN_HEADER) token?: string,
  ): Promise<{ count: number }> {
    return this.service.addAssets(auth, id, dto.assetIds, token);
  }

  @Delete(':id/assets')
  @Authenticated()
  @HttpCode(HttpStatus.OK)
  removeAssetsFromSecretFolder(
    @Auth() auth: AuthDto,
    @Param() { id }: UUIDv7ParamDto,
    @Body() dto: SecretFolderAssetsDto,
    @Headers(SECRET_FOLDER_TOKEN_HEADER) token?: string,
  ): Promise<{ count: number }> {
    return this.service.removeAssets(auth, id, dto.assetIds, token);
  }

  @Get(':id/assets/:assetId/thumbnail')
  @Authenticated()
  async getSecretAssetThumbnail(
    @Auth() auth: AuthDto,
    @Param('id') id: string,
    @Param('assetId') assetId: string,
    @Query('size') size?: string,
    @Query('token') queryToken?: string,
    @Headers(SECRET_FOLDER_TOKEN_HEADER) headerToken?: string,
    @Res() res?: Response,
    @Next() next?: NextFunction,
  ): Promise<void> {
    const elevatedAuth = await this.service.assertAssetAccess(auth, id, assetId, headerToken || queryToken);
    const targetSize =
      size === AssetMediaSize.PREVIEW
        ? AssetMediaSize.PREVIEW
        : size === AssetMediaSize.FULLSIZE
          ? AssetMediaSize.FULLSIZE
          : AssetMediaSize.THUMBNAIL;

    const result = await this.assetMediaService.viewThumbnail(elevatedAuth, assetId, { size: targetSize });
    if (result instanceof ImmichFileResponse) {
      await sendFile(res!, next!, () => Promise.resolve(result), this.logger);
    } else {
      await sendFile(res!, next!, () => this.assetMediaService.downloadOriginal(elevatedAuth, assetId, {}), this.logger);
    }
  }

  @Get(':id/assets/:assetId/playback')
  @Authenticated()
  async playSecretAssetVideo(
    @Auth() auth: AuthDto,
    @Param('id') id: string,
    @Param('assetId') assetId: string,
    @Query('token') queryToken?: string,
    @Headers(SECRET_FOLDER_TOKEN_HEADER) headerToken?: string,
    @Res() res?: Response,
    @Next() next?: NextFunction,
  ): Promise<void> {
    const elevatedAuth = await this.service.assertAssetAccess(auth, id, assetId, headerToken || queryToken);
    await sendFile(res!, next!, () => this.assetMediaService.playbackVideo(elevatedAuth, assetId), this.logger);
  }
}
