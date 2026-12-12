import {
  Column,
  CreateDateColumn,
  ForeignKeyColumn,
  Table,
  Timestamp,
  Unique,
  UpdateDateColumn,
  type Generated,
} from '@immich/sql-tools';
import { PrimaryGeneratedUuidV7Column, UpdatedAtTrigger } from 'src/decorators.js';
import { UserTable } from 'src/schema/tables/user.table.js';

@Table({ name: 'secret_folder' })
@UpdatedAtTrigger('secret_folder_updatedAt')
@Unique({ columns: ['userId', 'name'] })
export class SecretFolderTable {
  @PrimaryGeneratedUuidV7Column()
  id!: Generated<string>;

  @ForeignKeyColumn(() => UserTable, { onUpdate: 'CASCADE', onDelete: 'CASCADE', index: true })
  userId!: string;

  @Column({ type: 'character varying' })
  name!: string;

  @Column({ type: 'character varying' })
  pinHash!: string;

  @CreateDateColumn()
  createdAt!: Generated<Timestamp>;

  @UpdateDateColumn()
  updatedAt!: Generated<Timestamp>;
}
