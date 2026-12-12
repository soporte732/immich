import { Injectable } from '@nestjs/common';
import type { Insertable, Kysely, Updateable } from 'kysely';
import { InjectKysely } from 'nestjs-kysely';
import { DummyValue, GenerateSql } from 'src/decorators.js';
import { AlbumUserRole } from 'src/enum.js';
import { DB } from 'src/schema/index.js';
import { AlbumUserTable } from 'src/schema/tables/album-user.table.js';

export type AlbumPermissionId = {
  albumId: string;
  userId: string;
};

@Injectable()
export class AlbumUserRepository {
  constructor(@InjectKysely() private db: Kysely<DB>) {}

  @GenerateSql({ params: [{ userId: DummyValue.UUID, albumId: DummyValue.UUID }] })
  create(albumUser: Insertable<AlbumUserTable>) {
    return this.db
      .insertInto('album_user')
      .values(albumUser)
      .returning(['userId', 'albumId', 'role'])
      .executeTakeFirstOrThrow();
  }

  @GenerateSql({ params: [{ userId: DummyValue.UUID, albumId: DummyValue.UUID }, { role: AlbumUserRole.Viewer }] })
  async update({ userId, albumId }: AlbumPermissionId, dto: Updateable<AlbumUserTable>) {
    await this.db
      .updateTable('album_user')
      .set(dto)
      .where('userId', '=', userId)
      .where('albumId', '=', albumId)
      .execute();
  }

  @GenerateSql({ params: [{ userId: DummyValue.UUID, albumId: DummyValue.UUID }] })
  async delete({ userId, albumId }: AlbumPermissionId): Promise<void> {
    await this.db.deleteFrom('album_user').where('userId', '=', userId).where('albumId', '=', albumId).execute();
  }

  getMembership({ userId, albumId }: AlbumPermissionId) {
    return this.db
      .selectFrom('album_user')
      .select(['albumId', 'userId', 'role', 'showInTimeline'])
      .where('userId', '=', userId)
      .where('albumId', '=', albumId)
      .executeTakeFirst();
  }

  async getSharedTimelineAlbumIds(userId: string): Promise<string[]> {
    const rows = await this.db
      .selectFrom('album_user')
      .innerJoin('album', 'album.id', 'album_user.albumId')
      .select('album_user.albumId')
      .where('album_user.userId', '=', userId)
      .where('album_user.role', '!=', AlbumUserRole.Owner)
      .where('album_user.showInTimeline', '=', true)
      .where('album.deletedAt', 'is', null)
      .execute();

    return rows.map((row) => row.albumId);
  }
}
