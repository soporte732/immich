import { BadRequestException } from '@nestjs/common';
import { constants } from 'node:fs';
import { access, lstat, mkdir, readFile, readlink, statfs, symlink } from 'node:fs/promises';
import { basename, dirname, isAbsolute, join, resolve, sep } from 'node:path';
import { StorageCore } from 'src/cores/storage.core.js';
import { StorageFolder } from 'src/enum.js';

export const DEFAULT_STORAGE_VOLUME_ID = 'default';

const IGNORED_FS_TYPES = new Set([
  'autofs',
  'cgroup',
  'cgroup2',
  'configfs',
  'debugfs',
  'devpts',
  'devtmpfs',
  'fusectl',
  'hugetlbfs',
  'mqueue',
  'proc',
  'pstore',
  'ramfs',
  'securityfs',
  'sysfs',
  'tmpfs',
  'tracefs',
]);

export interface ConfiguredStorageVolume {
  id: string;
  label: string;
  path: string;
  isDefault: boolean;
}

export interface StorageVolumeInfo extends ConfiguredStorageVolume {
  available: boolean;
  totalBytes: number | null;
  freeBytes: number | null;
}

export interface DetectedUserStorageVolume {
  label: string | null;
  path: string | null;
}

const getSafeMediaLocation = (override?: string): string | null => {
  if (override) {
    return resolve(override);
  }

  try {
    return resolve(StorageCore.getMediaLocation());
  } catch {
    return process.env.IMMICH_MEDIA_LOCATION ? resolve(process.env.IMMICH_MEDIA_LOCATION) : null;
  }
};

export const parseConfiguredStorageVolumes = (
  rawEnv: string | undefined = process.env.IMMICH_STORAGE_VOLUMES,
  mediaLocationOverride?: string,
): ConfiguredStorageVolume[] => {
  const mediaLocation = getSafeMediaLocation(mediaLocationOverride);
  const volumes: ConfiguredStorageVolume[] = [];

  if (mediaLocation) {
    volumes.push({
      id: DEFAULT_STORAGE_VOLUME_ID,
      label: 'Default',
      path: mediaLocation,
      isDefault: true,
    });
  }

  if (!rawEnv?.trim()) {
    return volumes;
  }

  const seenPaths = new Set<string>(mediaLocation ? [mediaLocation] : []);

  for (const rawEntry of rawEnv.split(',')) {
    const entry = rawEntry.trim();
    if (!entry) {
      continue;
    }

    // Split on the first ':' that is not a Windows drive separator (e.g. C:\...)
    const searchFrom = /^[A-Za-z]:[\\/]/.test(entry) ? 2 : 0;
    const colonIndex = entry.indexOf(':', searchFrom);

    const rawPath = (colonIndex >= 0 ? entry.slice(0, colonIndex) : entry).trim();
    const rawLabel = (colonIndex >= 0 ? entry.slice(colonIndex + 1) : '').trim();

    if (!rawPath || !isAbsolute(rawPath)) {
      continue;
    }

    const normalizedPath = resolve(rawPath);
    if (seenPaths.has(normalizedPath)) {
      continue;
    }
    seenPaths.add(normalizedPath);

    volumes.push({
      id: normalizedPath,
      label: rawLabel || basename(normalizedPath) || normalizedPath,
      path: normalizedPath,
      isDefault: false,
    });
  }

  return volumes;
};

export const parseProcMounts = (content: string, mountPrefix = '/mnt/'): ConfiguredStorageVolume[] => {
  const volumes: ConfiguredStorageVolume[] = [];
  const seenPaths = new Set<string>();

  for (const rawLine of content.split('\n')) {
    const line = rawLine.trim();
    if (!line || line.startsWith('#')) {
      continue;
    }

    const parts = line.split(/\s+/);
    if (parts.length < 3) {
      continue;
    }

    const rawMountPoint = parts[1].replaceAll('\\040', ' ').replaceAll('\\011', '\t');
    const fsType = parts[2];

    if (!rawMountPoint.startsWith(mountPrefix) || rawMountPoint === mountPrefix.replace(/\/$/, '')) {
      continue;
    }

    if (IGNORED_FS_TYPES.has(fsType)) {
      continue;
    }

    const normalizedPath = rawMountPoint.replace(/\/+$/, '');
    if (seenPaths.has(normalizedPath)) {
      continue;
    }
    seenPaths.add(normalizedPath);

    volumes.push({
      id: normalizedPath,
      label: basename(normalizedPath) || normalizedPath,
      path: normalizedPath,
      isDefault: false,
    });
  }

  return volumes;
};

const discoverMountedVolumes = async (): Promise<ConfiguredStorageVolume[]> => {
  if (process.platform !== 'linux') {
    return [];
  }

  try {
    const content = await readFile('/proc/mounts', 'utf8');
    return parseProcMounts(content);
  } catch {
    return [];
  }
};

export const resolveAllStorageVolumes = async (
  rawEnv: string | undefined = process.env.IMMICH_STORAGE_VOLUMES,
  mediaLocationOverride?: string,
  autoDetectedOverride?: ConfiguredStorageVolume[],
): Promise<ConfiguredStorageVolume[]> => {
  const configured = parseConfiguredStorageVolumes(rawEnv, mediaLocationOverride);
  const autoDetected = autoDetectedOverride ?? (await discoverMountedVolumes());

  const seenPaths = new Set(configured.map((volume) => volume.path));
  const merged = [...configured];

  for (const volume of autoDetected) {
    if (seenPaths.has(volume.path)) {
      continue;
    }
    seenPaths.add(volume.path);
    merged.push(volume);
  }

  return merged;
};

export const getStorageVolumes = async (
  rawEnv: string | undefined = process.env.IMMICH_STORAGE_VOLUMES,
  mediaLocationOverride?: string,
): Promise<StorageVolumeInfo[]> => {
  const configured = await resolveAllStorageVolumes(rawEnv, mediaLocationOverride);

  return Promise.all(
    configured.map(async (volume): Promise<StorageVolumeInfo> => {
      try {
        await access(volume.path, constants.W_OK);
        const stats = await statfs(volume.path);
        const blockSize = Number(stats.bsize);
        const totalBytes = Number(stats.blocks) * blockSize;
        const freeBytes = Number(stats.bavail) * blockSize;
        return {
          ...volume,
          available: true,
          totalBytes: Number.isFinite(totalBytes) ? totalBytes : null,
          freeBytes: Number.isFinite(freeBytes) ? freeBytes : null,
        };
      } catch {
        return {
          ...volume,
          available: false,
          totalBytes: null,
          freeBytes: null,
        };
      }
    }),
  );
};

export const validateStorageVolume = async (
  volumeId: string | null | undefined,
  rawEnv: string | undefined = process.env.IMMICH_STORAGE_VOLUMES,
  mediaLocationOverride?: string,
): Promise<ConfiguredStorageVolume | null> => {
  if (!volumeId || volumeId === DEFAULT_STORAGE_VOLUME_ID) {
    return null;
  }

  const configured = await resolveAllStorageVolumes(rawEnv, mediaLocationOverride);
  const match = configured.find((volume) => !volume.isDefault && (volume.id === volumeId || volume.path === volumeId));
  if (!match) {
    throw new BadRequestException(`Storage volume "${volumeId}" is not configured`);
  }

  try {
    await access(match.path, constants.W_OK);
  } catch {
    throw new BadRequestException(`Storage volume "${match.label}" (${match.path}) is not accessible or writable`);
  }

  return match;
};

export const assignUserToStorageVolume = async (
  userId: string,
  volume: ConfiguredStorageVolume,
  mediaLocationOverride?: string,
): Promise<{ path: string; label: string }> => {
  const mediaLocation = getSafeMediaLocation(mediaLocationOverride);
  if (!mediaLocation) {
    throw new BadRequestException('Media location is not configured');
  }

  const targetDir = join(volume.path, userId);
  await mkdir(targetDir, { recursive: true, mode: 0o700 });

  const uploadBaseDir = join(mediaLocation, StorageFolder.Upload);
  await mkdir(uploadBaseDir, { recursive: true });

  const symlinkPath = join(uploadBaseDir, userId);
  try {
    await lstat(symlinkPath);
    throw new BadRequestException(`Upload path already exists for user ${userId}`);
  } catch (error: any) {
    if (error instanceof BadRequestException) {
      throw error;
    }
    if (error?.code !== 'ENOENT') {
      throw error;
    }
  }

  await symlink(targetDir, symlinkPath, 'dir');

  return { path: targetDir, label: volume.label };
};

export const detectUserStorageVolume = async (
  userId: string,
  rawEnv: string | undefined = process.env.IMMICH_STORAGE_VOLUMES,
  mediaLocationOverride?: string,
): Promise<DetectedUserStorageVolume> => {
  const mediaLocation = getSafeMediaLocation(mediaLocationOverride);
  if (!mediaLocation) {
    return { label: null, path: null };
  }

  const uploadBaseDir = join(mediaLocation, StorageFolder.Upload);
  const userUploadPath = join(uploadBaseDir, userId);

  try {
    const stats = await lstat(userUploadPath);
    if (!stats.isSymbolicLink()) {
      return { label: null, path: null };
    }

    const rawTarget = await readlink(userUploadPath);
    const resolvedTarget = resolve(uploadBaseDir, rawTarget);
    const configured = await resolveAllStorageVolumes(rawEnv, mediaLocation);
    const matched = configured.find(
      (volume) =>
        !volume.isDefault && (resolvedTarget === volume.path || resolvedTarget.startsWith(`${volume.path}${sep}`)),
    );

    return {
      label: matched?.label ?? (basename(dirname(resolvedTarget)) || resolvedTarget),
      path: resolvedTarget,
    };
  } catch {
    return { label: null, path: null };
  }
};
