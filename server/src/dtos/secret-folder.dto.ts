import { createZodDto } from 'nestjs-zod';
import z from 'zod';

const SecretFolderCreateSchema = z
  .object({
    name: z.string().trim().min(1).max(80).describe('Secret folder name'),
    pin: z.string().min(4).max(32).describe('PIN or passphrase for this secret folder'),
  })
  .meta({ id: 'SecretFolderCreateDto' });

const SecretFolderUpdateSchema = z
  .object({
    currentPin: z.string().min(4).max(32).describe('Current PIN for verification'),
    name: z.string().trim().min(1).max(80).optional().describe('New folder name'),
    newPin: z.string().min(4).max(32).optional().describe('New PIN'),
  })
  .meta({ id: 'SecretFolderUpdateDto' });

const SecretFolderUnlockSchema = z
  .object({
    pin: z.string().min(1).max(32).describe('PIN to unlock this secret folder'),
  })
  .meta({ id: 'SecretFolderUnlockDto' });

const SecretFolderAssetsSchema = z
  .object({
    assetIds: z.array(z.uuid()).min(1).describe('Asset IDs to move'),
  })
  .meta({ id: 'SecretFolderAssetsDto' });

export const SecretFolderResponseSchema = z
  .object({
    id: z.uuid().describe('Secret folder ID'),
    name: z.string().describe('Secret folder name'),
    assetCount: z.number().int().describe('Number of assets in this folder'),
    createdAt: z.string().meta({ format: 'date-time' }),
    updatedAt: z.string().meta({ format: 'date-time' }),
  })
  .meta({ id: 'SecretFolderResponseDto' });

export const SecretFolderUnlockResponseSchema = z
  .object({
    token: z.string().describe('Short-lived JWT token scoped to this secret folder'),
    expiresAt: z.string().meta({ format: 'date-time' }),
    folder: SecretFolderResponseSchema,
  })
  .meta({ id: 'SecretFolderUnlockResponseDto' });

export const SecretFolderAssetItemSchema = z
  .object({
    id: z.uuid(),
    type: z.string(),
    originalFileName: z.string(),
    localDateTime: z.string(),
    duration: z.string().nullable(),
  })
  .meta({ id: 'SecretFolderAssetItemDto' });

export class SecretFolderCreateDto extends createZodDto(SecretFolderCreateSchema) {}
export class SecretFolderUpdateDto extends createZodDto(SecretFolderUpdateSchema) {}
export class SecretFolderUnlockDto extends createZodDto(SecretFolderUnlockSchema) {}
export class SecretFolderAssetsDto extends createZodDto(SecretFolderAssetsSchema) {}
export class SecretFolderResponseDto extends createZodDto(SecretFolderResponseSchema) {}
export class SecretFolderUnlockResponseDto extends createZodDto(SecretFolderUnlockResponseSchema) {}
export class SecretFolderAssetItemDto extends createZodDto(SecretFolderAssetItemSchema) {}
