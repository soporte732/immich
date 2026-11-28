import { Body, Controller, Delete, Get, Headers, HttpCode, HttpStatus, Param, Patch, Post } from '@nestjs/common';
import { ApiExcludeController } from '@nestjs/swagger';
import { AuthDto } from 'src/dtos/auth.dto';
import {
  SecretFolderAssetItemDto,
  SecretFolderAssetsDto,
  SecretFolderCreateDto,
  SecretFolderResponseDto,
  SecretFolderUnlockDto,
  SecretFolderUnlockResponseDto,
  SecretFolderUpdateDto,
} from 'src/dtos/secret-folder.dto';
import { Auth, Authenticated } from 'src/middleware/auth.guard';
import { SecretFolderService } from 'src/services/secret-folder.service';
import { UUIDv7ParamDto } from 'src/validation';

const SECRET_FOLDER_TOKEN_HEADER = 'x-secret-folder-token';

@ApiExcludeController()
@Controller('secret-folders')
export class SecretFolderController {
  constructor(private service: SecretFolderService) {}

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
}
