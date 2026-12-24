import { BadRequestException } from '@nestjs/common';
import { lstat, mkdtemp, readlink, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  DEFAULT_STORAGE_VOLUME_ID,
  assignUserToStorageVolume,
  detectUserStorageVolume,
  getStorageVolumes,
  parseConfiguredStorageVolumes,
  parseProcMounts,
  resolveAllStorageVolumes,
  validateStorageVolume,
} from 'src/utils/storage-volumes.js';

describe('storage-volumes', () => {
  let tempRoot: string;
  let mediaDir: string;
  let extraVolDir: string;

  beforeEach(async () => {
    tempRoot = await mkdtemp(join(tmpdir(), 'immich-vol-test-'));
    mediaDir = join(tempRoot, 'media');
    extraVolDir = join(tempRoot, 'vol_ia');
    await Promise.all([
      import('node:fs/promises').then((fs) => fs.mkdir(mediaDir, { recursive: true })),
      import('node:fs/promises').then((fs) => fs.mkdir(extraVolDir, { recursive: true })),
    ]);
  });

  afterEach(async () => {
    await rm(tempRoot, { recursive: true, force: true });
  });

  it('parses default and configured storage volumes with labels', () => {
    const raw = `${extraVolDir}:Disco IA (Sin respaldo), /nonexistent/path`;
    const volumes = parseConfiguredStorageVolumes(raw, mediaDir);

    expect(volumes).toHaveLength(3);
    expect(volumes[0]).toEqual({
      id: DEFAULT_STORAGE_VOLUME_ID,
      label: 'Default',
      path: resolve(mediaDir),
      isDefault: true,
    });
    expect(volumes[1]).toEqual({
      id: resolve(extraVolDir),
      label: 'Disco IA (Sin respaldo)',
      path: resolve(extraVolDir),
      isDefault: false,
    });
  });

  it('reports availability and disk stats for existing volumes', async () => {
    const missingDir = join(tempRoot, 'does_not_exist');
    const volumes = await getStorageVolumes(`${extraVolDir}:Disco IA,${missingDir}:Missing`, mediaDir);

    expect(volumes[0].available).toBe(true);
    expect(volumes[0].totalBytes).toBeGreaterThan(0);
    expect(volumes[1].available).toBe(true);
    expect(volumes[1].label).toBe('Disco IA');
    expect(volumes[2].available).toBe(false);
    expect(volumes[2].freeBytes).toBeNull();
  });

  it('rejects unconfigured storage volumes', async () => {
    await expect(validateStorageVolume(join(tempRoot, 'unknown'), `${extraVolDir}:Disco IA`, mediaDir)).rejects.toThrow(
      BadRequestException,
    );
  });

  it('returns null for default storage volume', async () => {
    await expect(validateStorageVolume(DEFAULT_STORAGE_VOLUME_ID, `${extraVolDir}:Disco IA`, mediaDir)).resolves.toBeNull();
    await expect(validateStorageVolume(undefined, `${extraVolDir}:Disco IA`, mediaDir)).resolves.toBeNull();
  });

  it('assigns and detects user symlink on configured storage volume', async () => {
    const userId = '5fda8b86-48a9-46f0-95b9-fa2dc1cb546d';
    const rawEnv = `${extraVolDir}:Disco IA`;
    const volume = await validateStorageVolume(resolve(extraVolDir), rawEnv, mediaDir);
    expect(volume).not.toBeNull();

    const assigned = await assignUserToStorageVolume(userId, volume!, mediaDir);
    expect(assigned).toEqual({
      path: join(resolve(extraVolDir), userId),
      label: 'Disco IA',
    });

    const linkPath = join(resolve(mediaDir), 'upload', userId);
    const stats = await lstat(linkPath);
    expect(stats.isSymbolicLink()).toBe(true);
    expect(resolve(await readlink(linkPath))).toBe(resolve(join(extraVolDir, userId)));

    const detected = await detectUserStorageVolume(userId, rawEnv, mediaDir);
    expect(detected).toEqual({
      label: 'Disco IA',
      path: resolve(join(extraVolDir, userId)),
    });
  });

  it('auto-detects /mnt mount points from /proc/mounts and ignores pseudo-filesystems', () => {
    const procMounts = [
      '/dev/mapper/DATA-vm--1021--disk--1 / ext4 rw,relatime 0 0',
      'tmpfs /mnt/temp tmpfs rw,nosuid,nodev 0 0',
      '/dev/mapper/DATA-vm--1021--disk--0 /mnt/vol_ia ext4 rw,relatime 0 0',
      '192.168.0.10:/export/fotos /mnt/nas_fotos nfs4 rw,relatime 0 0',
    ].join('\n');

    const detected = parseProcMounts(procMounts);
    expect(detected).toEqual([
      { id: '/mnt/vol_ia', label: 'vol_ia', path: '/mnt/vol_ia', isDefault: false },
      { id: '/mnt/nas_fotos', label: 'nas_fotos', path: '/mnt/nas_fotos', isDefault: false },
    ]);
  });

  it('merges auto-detected volumes while preserving custom env labels', async () => {
    const autoDetected = [
      { id: resolve(extraVolDir), label: 'vol_ia', path: resolve(extraVolDir), isDefault: false },
      { id: '/mnt/vol_familia', label: 'vol_familia', path: '/mnt/vol_familia', isDefault: false },
    ];

    const merged = await resolveAllStorageVolumes(`${extraVolDir}:Disco IA (Sin respaldo)`, mediaDir, autoDetected);
    expect(merged.map((v) => ({ path: v.path, label: v.label }))).toEqual([
      { path: resolve(mediaDir), label: 'Default' },
      { path: resolve(extraVolDir), label: 'Disco IA (Sin respaldo)' },
      { path: '/mnt/vol_familia', label: 'vol_familia' },
    ]);
  });
});
