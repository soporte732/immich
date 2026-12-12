import { Injectable } from '@nestjs/common';
import { type Kysely, sql } from 'kysely';
import { InjectKysely } from 'nestjs-kysely';
import { AssetVisibility } from 'src/enum.js';
import { type DB } from 'src/schema/index.js';

export interface SecretFolderWithCount {
  id: string;
  userId: string;
  name: string;
  pinHash: string;
  createdAt: Date;
  updatedAt: Date;
  assetCount: number;
}

@Injectable()
export class SecretFolderRepository {
  constructor(@InjectKysely() private db: Kysely<DB>) {}

  async listByUser(userId: string): Promise<SecretFolderWithCount[]> {
    const rows = await this.db
      .selectFrom('secret_folder')
      .leftJoin('secret_folder_asset', 'secret_folder_asset.folderId', 'secret_folder.id')
      .select([
        'secret_folder.id',
        'secret_folder.userId',
        'secret_folder.name',
        'secret_folder.pinHash',
        'secret_folder.createdAt',
        'secret_folder.updatedAt',
        sql<number>`count("secret_folder_asset"."assetId")::int`.as('assetCount'),
      ])
      .where('secret_folder.userId', '=', userId)
      .groupBy('secret_folder.id')
      .orderBy('secret_folder.createdAt', 'asc')
      .execute();

    return rows;
  }

  async getById(userId: string, folderId: string): Promise<SecretFolderWithCount | undefined> {
    return this.db
      .selectFrom('secret_folder')
      .leftJoin('secret_folder_asset', 'secret_folder_asset.folderId', 'secret_folder.id')
      .select([
        'secret_folder.id',
        'secret_folder.userId',
        'secret_folder.name',
        'secret_folder.pinHash',
        'secret_folder.createdAt',
        'secret_folder.updatedAt',
        sql<number>`count("secret_folder_asset"."assetId")::int`.as('assetCount'),
      ])
      .where('secret_folder.id', '=', folderId)
      .where('secret_folder.userId', '=', userId)
      .groupBy('secret_folder.id')
      .executeTakeFirst();
  }

  async create(userId: string, name: string, pinHash: string) {
    return this.db
      .insertInto('secret_folder')
      .values({ userId, name, pinHash })
      .returningAll()
      .executeTakeFirstOrThrow();
  }

  async update(folderId: string, values: { name?: string; pinHash?: string }) {
    return this.db
      .updateTable('secret_folder')
      .set(values)
      .where('id', '=', folderId)
      .returningAll()
      .executeTakeFirstOrThrow();
  }

  async deleteAndRestoreAssets(userId: string, folderId: string): Promise<void> {
    await this.db.transaction().execute(async (tx) => {
      const folderAssets = await tx
        .selectFrom('secret_folder_asset')
        .select('assetId')
        .where('folderId', '=', folderId)
        .execute();

      const assetIds = folderAssets.map((row) => row.assetId);
      if (assetIds.length > 0) {
        await tx
          .updateTable('asset')
          .set({ visibility: AssetVisibility.Timeline, updatedAt: new Date() })
          .where('id', 'in', assetIds)
          .where('ownerId', '=', userId)
          .execute();
      }

      await tx.deleteFrom('secret_folder').where('id', '=', folderId).where('userId', '=', userId).execute();
    });
  }

  async hasAssetInFolder(userId: string, folderId: string, assetId: string): Promise<boolean> {
    const row = await this.db
      .selectFrom('secret_folder_asset')
      .innerJoin('secret_folder', 'secret_folder.id', 'secret_folder_asset.folderId')
      .select('secret_folder_asset.assetId')
      .where('secret_folder_asset.folderId', '=', folderId)
      .where('secret_folder_asset.assetId', '=', assetId)
      .where('secret_folder.userId', '=', userId)
      .executeTakeFirst();
    return Boolean(row);
  }

  async getFolderAssets(userId: string, folderId: string) {
    return this.db
      .selectFrom('secret_folder_asset')
      .innerJoin('asset', 'asset.id', 'secret_folder_asset.assetId')
      .select([
        'asset.id',
        'asset.type',
        'asset.originalFileName',
        'asset.localDateTime',
        'asset.duration',
      ])
      .where('secret_folder_asset.folderId', '=', folderId)
      .where('asset.ownerId', '=', userId)
      .where('asset.deletedAt', 'is', null)
      .orderBy('asset.localDateTime', 'desc')
      .execute();
  }

  async addAssetsToFolder(userId: string, folderId: string, assetIds: string[]): Promise<number> {
    if (assetIds.length === 0) {
      return 0;
    }

    return this.db.transaction().execute(async (tx) => {
      const ownedAssets = await tx
        .selectFrom('asset')
        .select('id')
        .where('id', 'in', assetIds)
        .where('ownerId', '=', userId)
        .where('deletedAt', 'is', null)
        .execute();

      const validIds = ownedAssets.map((a) => a.id);
      if (validIds.length === 0) {
        return 0;
      }

      await tx
        .insertInto('secret_folder_asset')
        .values(validIds.map((assetId) => ({ assetId, folderId })))
        .onConflict((oc) => oc.column('assetId').doUpdateSet({ folderId }))
        .execute();

      await tx.deleteFrom('album_asset').where('assetId', 'in', validIds).execute();

      await tx
        .updateTable('asset')
        .set({ visibility: AssetVisibility.Locked, updatedAt: new Date() })
        .where('id', 'in', validIds)
        .where('ownerId', '=', userId)
        .execute();

      return validIds.length;
    });
  }

  async removeAssetsFromFolder(userId: string, folderId: string, assetIds: string[]): Promise<number> {
    if (assetIds.length === 0) {
      return 0;
    }

    return this.db.transaction().execute(async (tx) => {
      const removed = await tx
        .deleteFrom('secret_folder_asset')
        .where('folderId', '=', folderId)
        .where('assetId', 'in', assetIds)
        .returning('assetId')
        .execute();

      const removedIds = removed.map((r) => r.assetId);
      if (removedIds.length > 0) {
        await tx
          .updateTable('asset')
          .set({ visibility: AssetVisibility.Timeline, updatedAt: new Date() })
          .where('id', 'in', removedIds)
          .where('ownerId', '=', userId)
          .execute();
      }

      return removedIds.length;
    });
  }
}
