import { Kysely, sql } from 'kysely';

export async function up(db: Kysely<any>): Promise<void> {
  await sql`CREATE TABLE "secret_folder" (
    "id" uuid NOT NULL DEFAULT immich_uuid_v7(),
    "userId" uuid NOT NULL,
    "name" character varying NOT NULL,
    "pinHash" character varying NOT NULL,
    "createdAt" timestamp with time zone NOT NULL DEFAULT now(),
    "updatedAt" timestamp with time zone NOT NULL DEFAULT now(),
    CONSTRAINT "secret_folder_userId_fkey" FOREIGN KEY ("userId") REFERENCES "user" ("id") ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT "secret_folder_userId_name_uq" UNIQUE ("userId", "name"),
    CONSTRAINT "secret_folder_pkey" PRIMARY KEY ("id")
  );`.execute(db);

  await sql`CREATE INDEX "secret_folder_userId_idx" ON "secret_folder" ("userId");`.execute(db);

  await sql`CREATE TRIGGER "secret_folder_updatedAt"
    BEFORE UPDATE ON "secret_folder"
    FOR EACH ROW EXECUTE FUNCTION updated_at();`.execute(db);

  await sql`CREATE TABLE "secret_folder_asset" (
    "assetId" uuid NOT NULL,
    "folderId" uuid NOT NULL,
    "createdAt" timestamp with time zone NOT NULL DEFAULT now(),
    CONSTRAINT "secret_folder_asset_assetId_fkey" FOREIGN KEY ("assetId") REFERENCES "asset" ("id") ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT "secret_folder_asset_folderId_fkey" FOREIGN KEY ("folderId") REFERENCES "secret_folder" ("id") ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT "secret_folder_asset_pkey" PRIMARY KEY ("assetId")
  );`.execute(db);

  await sql`CREATE INDEX "secret_folder_asset_folderId_idx" ON "secret_folder_asset" ("folderId");`.execute(db);
}

export async function down(db: Kysely<any>): Promise<void> {
  await sql`DROP TABLE IF EXISTS "secret_folder_asset";`.execute(db);
  await sql`DROP TABLE IF EXISTS "secret_folder";`.execute(db);
}
