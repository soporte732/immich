import { CreateDateColumn, ForeignKeyColumn, Table, Timestamp, type Generated } from '@immich/sql-tools';
import { AssetTable } from 'src/schema/tables/asset.table.js';
import { SecretFolderTable } from 'src/schema/tables/secret-folder.table.js';

@Table({ name: 'secret_folder_asset' })
export class SecretFolderAssetTable {
  @ForeignKeyColumn(() => AssetTable, { onUpdate: 'CASCADE', onDelete: 'CASCADE', primary: true, index: true })
  assetId!: string;

  @ForeignKeyColumn(() => SecretFolderTable, { onUpdate: 'CASCADE', onDelete: 'CASCADE', index: true })
  folderId!: string;

  @CreateDateColumn()
  createdAt!: Generated<Timestamp>;
}
