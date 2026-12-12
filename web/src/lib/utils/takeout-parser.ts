import { extractZipEntryText, type ZipEntry } from './takeout-zip';

export interface TakeoutJsonMetadata {
  dateTimeOriginal?: string;
  latitude?: number;
  longitude?: number;
  description?: string;
  isFavorite?: boolean;
  isArchived?: boolean;
  isTrashed?: boolean;
}

export interface TakeoutMediaItem {
  id: string;
  entry: ZipEntry;
  jsonEntry?: ZipEntry;
  fileName: string;
  folderPath: string;
  albumName?: string;
  isVideo: boolean;
  isTrashedPath: boolean;
  mimeType: string;
}

const IMAGE_EXTENSIONS = new Set([
  'jpg',
  'jpeg',
  'png',
  'gif',
  'webp',
  'heic',
  'heif',
  'avif',
  'bmp',
  'tif',
  'tiff',
  'dng',
  'cr2',
  'cr3',
  'nef',
  'arw',
  'orf',
  'rw2',
  'raf',
  'jxl',
]);

const VIDEO_EXTENSIONS = new Set([
  'mp4',
  'mov',
  'm4v',
  'avi',
  'mkv',
  'webm',
  '3gp',
  '3g2',
  'mts',
  'm2ts',
  'mpg',
  'mpeg',
  'wmv',
]);

const MIME_BY_EXT: Record<string, string> = {
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  png: 'image/png',
  gif: 'image/gif',
  webp: 'image/webp',
  heic: 'image/heic',
  heif: 'image/heif',
  avif: 'image/avif',
  bmp: 'image/bmp',
  tif: 'image/tiff',
  tiff: 'image/tiff',
  mp4: 'video/mp4',
  mov: 'video/quicktime',
  m4v: 'video/x-m4v',
  avi: 'video/x-msvideo',
  mkv: 'video/x-matroska',
  webm: 'video/webm',
  '3gp': 'video/3gpp',
};

const AUTO_FOLDER_PATTERNS = [
  /^photos from \d{4}$/i,
  /^fotos de \d{4}$/i,
  /^archive$/i,
  /^archivo$/i,
  /^trash$/i,
  /^papelera$/i,
  /^bin$/i,
  /^locked folder$/i,
  /^carpeta privada$/i,
  /^carpeta bloqueada$/i,
  /^untitled$/i,
  /^sin t[ií]tulo$/i,
  /^google photos$/i,
  /^google fotos$/i,
  /^takeout$/i,
];

function getExtension(fileName: string): string {
  const dot = fileName.lastIndexOf('.');
  if (dot <= 0) return '';
  return fileName.slice(dot + 1).toLowerCase();
}

function splitPath(fullPath: string): { dir: string; name: string } {
  const idx = fullPath.lastIndexOf('/');
  if (idx === -1) return { dir: '', name: fullPath };
  return { dir: fullPath.slice(0, idx), name: fullPath.slice(idx + 1) };
}

function detectAlbumName(folderPath: string): string | undefined {
  const parts = folderPath.split('/').filter(Boolean);
  if (parts.length === 0) return undefined;
  const leaf = parts[parts.length - 1];
  if (AUTO_FOLDER_PATTERNS.some((re) => re.test(leaf))) {
    return undefined;
  }
  return leaf;
}

function isTrashedFolderPath(folderPath: string): boolean {
  return folderPath
    .split('/')
    .some((segment) => /^(trash|papelera|bin)$/i.test(segment.trim()));
}

/**
 * Generates candidate JSON filenames in priority order for a Google Takeout media file.
 * Handles:
 * - Standard .json & .supplemental-metadata.json (2024+ format)
 * - Truncated names (Google Takeout truncates filenames around 46 chars)
 * - Duplicate numbered files: IMG_1234(1).jpg -> IMG_1234.jpg(1).json & IMG_1234.jpg.supplemental-metadata(1).json
 * - Edited files: IMG_1234-edited.jpg / IMG_1234-editado.jpg -> IMG_1234.jpg
 */
function buildJsonCandidateKeys(dir: string, fileName: string): string[] {
  const candidates: string[] = [];
  const lowerDir = dir.toLowerCase();
  const add = (name: string) => {
    const key = lowerDir ? `${lowerDir}/${name.toLowerCase()}` : name.toLowerCase();
    if (!candidates.includes(key)) candidates.push(key);
  };

  // 1. Direct matches
  add(`${fileName}.supplemental-metadata.json`);
  add(`${fileName}.supplemental-metadat.json`);
  add(`${fileName}.supplemental-metada.json`);
  add(`${fileName}.supplemental-metad.json`);
  add(`${fileName}.supplemental-meta.json`);
  add(`${fileName}.supplemental-met.json`);
  add(`${fileName}.supplemental-me.json`);
  add(`${fileName}.supplemental-m.json`);
  add(`${fileName}.supplemental-.json`);
  add(`${fileName}.supplemental.json`);
  add(`${fileName}.suppleme.json`);
  add(`${fileName}.suppl.json`);
  add(`${fileName}.json`);

  // 2. Truncated at 46 chars (classic Google Takeout behavior)
  if (fileName.length > 46) {
    const trunc = fileName.slice(0, 46);
    add(`${trunc}.json`);
    add(`${trunc}.supplemental-metadata.json`);
  }

  // 3. Duplicate numbering: photo(1).jpg -> photo.jpg(1).json / photo.jpg.supplemental-metadata(1).json
  const dupMatch = /^(.*)\((\d+)\)(\.[^.]+)$/.exec(fileName);
  if (dupMatch) {
    const [, base, num, ext] = dupMatch;
    add(`${base}${ext}.supplemental-metadata(${num}).json`);
    add(`${base}${ext}(${num}).json`);
    add(`${base}${ext}.supplemental-metadata.json`);
    add(`${base}${ext}.json`);
  }

  // 4. Edited variants: photo-edited.jpg / photo-editado.jpg -> photo.jpg
  const editedMatch = /^(.*)-(edited|editado)(\.[^.]+)$/i.exec(fileName);
  if (editedMatch) {
    const [, base, , ext] = editedMatch;
    add(`${base}${ext}.supplemental-metadata.json`);
    add(`${base}${ext}.json`);
  }

  // 5. Base name without extension (e.g., Live Photo MP4 paired with HEIC/JPG)
  const dot = fileName.lastIndexOf('.');
  if (dot > 0) {
    const base = fileName.slice(0, dot);
    for (const siblingExt of ['heic', 'HEIC', 'jpg', 'JPG', 'jpeg', 'JPEG', 'png', 'PNG']) {
      add(`${base}.${siblingExt}.supplemental-metadata.json`);
      add(`${base}.${siblingExt}.json`);
    }
    add(`${base}.json`);
  }

  return candidates;
}

/**
 * Matches media entries across one or more Takeout ZIPs with their JSON sidecars.
 */
export function buildTakeoutPlan(allEntries: ZipEntry[]): TakeoutMediaItem[] {
  const jsonByFullKey = new Map<string, ZipEntry>();
  const jsonByDir = new Map<string, { lowerName: string; entry: ZipEntry }[]>();
  const mediaEntries: ZipEntry[] = [];

  for (const entry of allEntries) {
    if (entry.isDirectory || entry.uncompressedSize === 0) continue;
    const { dir, name } = splitPath(entry.path);
    if (!name || name.startsWith('._') || name === '.DS_Store') continue;

    const ext = getExtension(name);
    if (ext === 'json') {
      const lowerDir = dir.toLowerCase();
      const lowerName = name.toLowerCase();
      const key = lowerDir ? `${lowerDir}/${lowerName}` : lowerName;
      jsonByFullKey.set(key, entry);
      let list = jsonByDir.get(lowerDir);
      if (!list) {
        list = [];
        jsonByDir.set(lowerDir, list);
      }
      list.push({ lowerName, entry });
      continue;
    }

    if (IMAGE_EXTENSIONS.has(ext) || VIDEO_EXTENSIONS.has(ext)) {
      mediaEntries.push(entry);
    }
  }

  const items: TakeoutMediaItem[] = [];
  let seq = 0;

  for (const entry of mediaEntries) {
    const { dir, name } = splitPath(entry.path);
    const ext = getExtension(name);
    const lowerDir = dir.toLowerCase();

    // Try exact & rule-based JSON candidates first
    let matchedJson: ZipEntry | undefined;
    for (const key of buildJsonCandidateKeys(dir, name)) {
      const found = jsonByFullKey.get(key);
      if (found) {
        matchedJson = found;
        break;
      }
    }

    // Fallback: prefix match in same directory for aggressively truncated .supplemental-*.json
    if (!matchedJson) {
      const dirJsons = jsonByDir.get(lowerDir);
      if (dirJsons && dirJsons.length > 0) {
        const lowerFile = name.toLowerCase();
        const prefix40 = lowerFile.slice(0, Math.min(40, lowerFile.length));
        const prefixHit = dirJsons.find(
          (j) =>
            j.lowerName.startsWith(`${lowerFile}.`) ||
            (prefix40.length >= 20 && j.lowerName.startsWith(prefix40)),
        );
        if (prefixHit) {
          matchedJson = prefixHit.entry;
        }
      }
    }

    items.push({
      id: `${++seq}-${entry.path}`,
      entry,
      jsonEntry: matchedJson,
      fileName: name,
      folderPath: dir,
      albumName: detectAlbumName(dir),
      isVideo: VIDEO_EXTENSIONS.has(ext),
      isTrashedPath: isTrashedFolderPath(dir),
      mimeType: MIME_BY_EXT[ext] ?? (VIDEO_EXTENSIONS.has(ext) ? 'video/mp4' : 'image/jpeg'),
    });
  }

  return items;
}

/**
 * Fallback date parser from common camera/WhatsApp/Pixel filenames if JSON has no timestamp.
 */
export function parseDateFromFilename(fileName: string): string | undefined {
  // IMG_20230815_143022.jpg / VID_20230815_143022.mp4 / PXL_20230815_143022123.jpg
  const full = /(?:^|[^0-9])(19\d{2}|20\d{2})[-_]?(\d{2})[-_]?(\d{2})[-_T](\d{2})(\d{2})(\d{2})(?:[^0-9]|$)/.exec(
    fileName,
  );
  if (full) {
    const [, y, m, d, hh, mm, ss] = full;
    const dt = new Date(`${y}-${m}-${d}T${hh}:${mm}:${ss}.000Z`);
    if (!Number.isNaN(dt.getTime())) return dt.toISOString();
  }

  // IMG-20230815-WA0001.jpg / VID-20230815-WA0002.mp4
  const dateOnly = /(?:^|[^0-9])(19\d{2}|20\d{2})[-_]?(\d{2})[-_]?(\d{2})(?:[^0-9]|$)/.exec(fileName);
  if (dateOnly) {
    const [, y, m, d] = dateOnly;
    const month = Number(m);
    const day = Number(d);
    if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
      const dt = new Date(`${y}-${m}-${d}T12:00:00.000Z`);
      if (!Number.isNaN(dt.getTime())) return dt.toISOString();
    }
  }

  return undefined;
}

export async function parseTakeoutJson(jsonEntry: ZipEntry): Promise<TakeoutJsonMetadata> {
  const raw = await extractZipEntryText(jsonEntry);
  const data = JSON.parse(raw) as Record<string, unknown>;
  const result: TakeoutJsonMetadata = {};

  const photoTaken = data.photoTakenTime as { timestamp?: string | number } | undefined;
  const creationTime = data.creationTime as { timestamp?: string | number } | undefined;
  const rawTs = photoTaken?.timestamp ?? creationTime?.timestamp;
  if (rawTs !== undefined && rawTs !== null && String(rawTs).trim() !== '') {
    const seconds = Number(rawTs);
    if (Number.isFinite(seconds) && seconds > 0) {
      result.dateTimeOriginal = new Date(seconds * 1000).toISOString();
    }
  }

  const geoExif = data.geoDataExif as { latitude?: number; longitude?: number } | undefined;
  const geo = data.geoData as { latitude?: number; longitude?: number } | undefined;
  const pickGeo = (g?: { latitude?: number; longitude?: number }) =>
    g &&
    typeof g.latitude === 'number' &&
    typeof g.longitude === 'number' &&
    (g.latitude !== 0 || g.longitude !== 0)
      ? g
      : undefined;

  const validGeo = pickGeo(geoExif) ?? pickGeo(geo);
  if (validGeo) {
    result.latitude = validGeo.latitude;
    result.longitude = validGeo.longitude;
  }

  if (typeof data.description === 'string' && data.description.trim().length > 0) {
    result.description = data.description.trim();
  }

  if (data.favorited === true) result.isFavorite = true;
  if (data.archived === true) result.isArchived = true;
  if (data.trashed === true) result.isTrashed = true;

  return result;
}
