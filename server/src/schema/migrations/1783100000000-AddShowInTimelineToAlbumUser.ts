import { Kysely, sql } from 'kysely';

export async function up(db: Kysely<any>): Promise<void> {
  await sql`ALTER TABLE "album_user" ADD COLUMN IF NOT EXISTS "showInTimeline" boolean NOT NULL DEFAULT false;`.execute(db);
}

export async function down(db: Kysely<any>): Promise<void> {
  await sql`ALTER TABLE "album_user" DROP COLUMN IF EXISTS "showInTimeline";`.execute(db);
}
