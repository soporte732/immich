/**
 * Streaming ZIP & ZIP64 reader over browser File objects using File.slice()
 * and native DecompressionStream('deflate-raw').
 * Handles multi-GB Google Takeout archives without loading them into RAM.
 */

export interface ZipEntry {
  file: File;
  zipName: string;
  path: string;
  compressionMethod: number;
  compressedSize: number;
  uncompressedSize: number;
  localHeaderOffset: number;
  lastModified: Date;
  isDirectory: boolean;
}

const EOCD_SIG = 0x06054b50;
const ZIP64_EOCD_LOCATOR_SIG = 0x07064b50;
const ZIP64_EOCD_SIG = 0x06064b50;
const CENTRAL_DIR_SIG = 0x02014b50;
const LOCAL_HEADER_SIG = 0x04034b50;

const textDecoder = new TextDecoder('utf-8');

function dosDateTimeToDate(dosDate: number, dosTime: number): Date {
  const year = ((dosDate >> 9) & 0x7f) + 1980;
  const month = ((dosDate >> 5) & 0x0f) - 1;
  const day = dosDate & 0x1f;
  const hour = (dosTime >> 11) & 0x1f;
  const minute = (dosTime >> 5) & 0x3f;
  const second = (dosTime & 0x1f) * 2;
  const d = new Date(year, Math.max(0, month), Math.max(1, day), hour, minute, second);
  return Number.isNaN(d.getTime()) ? new Date() : d;
}

async function readSlice(file: File, start: number, length: number): Promise<DataView> {
  const end = Math.min(file.size, start + length);
  const buf = await file.slice(start, end).arrayBuffer();
  return new DataView(buf);
}

function readUint64(view: DataView, offset: number): number {
  const lo = view.getUint32(offset, true);
  const hi = view.getUint32(offset + 4, true);
  return hi * 0x100000000 + lo;
}

export async function readZipEntries(file: File): Promise<ZipEntry[]> {
  if (file.size < 22) {
    throw new Error(`El archivo "${file.name}" es demasiado pequeño para ser un ZIP válido.`);
  }

  // Search last 65 KiB for End of Central Directory (EOCD)
  const tailLen = Math.min(file.size, 65557);
  const tailStart = file.size - tailLen;
  const tailView = await readSlice(file, tailStart, tailLen);

  let eocdPos = -1;
  for (let i = tailLen - 22; i >= 0; i--) {
    if (tailView.getUint32(i, true) === EOCD_SIG) {
      eocdPos = i;
      break;
    }
  }
  if (eocdPos === -1) {
    throw new Error(`No se encontró el directorio central ZIP en "${file.name}".`);
  }

  let totalEntries = tailView.getUint16(eocdPos + 10, true);
  let cdSize = tailView.getUint32(eocdPos + 12, true);
  let cdOffset = tailView.getUint32(eocdPos + 16, true);

  // Check for ZIP64 End of Central Directory Locator (20 bytes before EOCD)
  if (eocdPos >= 20 && tailView.getUint32(eocdPos - 20, true) === ZIP64_EOCD_LOCATOR_SIG) {
    const zip64EocdOffset = readUint64(tailView, eocdPos - 12);
    const z64View = await readSlice(file, zip64EocdOffset, 56);
    if (z64View.byteLength >= 56 && z64View.getUint32(0, true) === ZIP64_EOCD_SIG) {
      totalEntries = readUint64(z64View, 32);
      cdSize = readUint64(z64View, 40);
      cdOffset = readUint64(z64View, 48);
    }
  }

  const cdView = await readSlice(file, cdOffset, cdSize);
  const cdBytes = new Uint8Array(cdView.buffer, cdView.byteOffset, cdView.byteLength);
  const entries: ZipEntry[] = [];

  let offset = 0;
  while (offset + 46 <= cdView.byteLength && entries.length < totalEntries) {
    if (cdView.getUint32(offset, true) !== CENTRAL_DIR_SIG) {
      break;
    }

    const compressionMethod = cdView.getUint16(offset + 10, true);
    const dosTime = cdView.getUint16(offset + 12, true);
    const dosDate = cdView.getUint16(offset + 14, true);
    let compressedSize = cdView.getUint32(offset + 20, true);
    let uncompressedSize = cdView.getUint32(offset + 24, true);
    const fileNameLength = cdView.getUint16(offset + 28, true);
    const extraLength = cdView.getUint16(offset + 30, true);
    const commentLength = cdView.getUint16(offset + 32, true);
    let localHeaderOffset = cdView.getUint32(offset + 42, true);

    const nameStart = offset + 46;
    const rawPath = textDecoder.decode(cdBytes.subarray(nameStart, nameStart + fileNameLength));

    // Parse ZIP64 extra field if any size/offset is 0xFFFFFFFF
    if (
      compressedSize === 0xffffffff ||
      uncompressedSize === 0xffffffff ||
      localHeaderOffset === 0xffffffff
    ) {
      let extraPos = nameStart + fileNameLength;
      const extraEnd = extraPos + extraLength;
      while (extraPos + 4 <= extraEnd) {
        const headerId = cdView.getUint16(extraPos, true);
        const dataSize = cdView.getUint16(extraPos + 2, true);
        extraPos += 4;
        if (headerId === 0x0001) {
          let p = extraPos;
          if (uncompressedSize === 0xffffffff && p + 8 <= extraPos + dataSize) {
            uncompressedSize = readUint64(cdView, p);
            p += 8;
          }
          if (compressedSize === 0xffffffff && p + 8 <= extraPos + dataSize) {
            compressedSize = readUint64(cdView, p);
            p += 8;
          }
          if (localHeaderOffset === 0xffffffff && p + 8 <= extraPos + dataSize) {
            localHeaderOffset = readUint64(cdView, p);
          }
          break;
        }
        extraPos += dataSize;
      }
    }

    const normalizedPath = rawPath.replaceAll('\\', '/');
    entries.push({
      file,
      zipName: file.name,
      path: normalizedPath,
      compressionMethod,
      compressedSize,
      uncompressedSize,
      localHeaderOffset,
      lastModified: dosDateTimeToDate(dosDate, dosTime),
      isDirectory: normalizedPath.endsWith('/'),
    });

    offset = nameStart + fileNameLength + extraLength + commentLength;
  }

  return entries;
}

export async function extractZipEntryBlob(entry: ZipEntry, mimeType = ''): Promise<Blob> {
  const localHeader = await readSlice(entry.file, entry.localHeaderOffset, 30);
  if (localHeader.byteLength < 30 || localHeader.getUint32(0, true) !== LOCAL_HEADER_SIG) {
    throw new Error(`Encabezado ZIP inválido para "${entry.path}".`);
  }

  const fileNameLen = localHeader.getUint16(26, true);
  const extraLen = localHeader.getUint16(28, true);
  const dataOffset = entry.localHeaderOffset + 30 + fileNameLen + extraLen;
  const compressedSlice = entry.file.slice(dataOffset, dataOffset + entry.compressedSize);

  if (entry.compressionMethod === 0) {
    return mimeType ? new Blob([compressedSlice], { type: mimeType }) : compressedSlice;
  }

  if (entry.compressionMethod === 8) {
    if (typeof DecompressionStream === 'undefined') {
      throw new Error('Tu navegador no soporta DecompressionStream para descomprimir ZIPs.');
    }
    const ds = new DecompressionStream('deflate-raw');
    const decompressedStream = compressedSlice.stream().pipeThrough(ds);
    const blob = await new Response(decompressedStream).blob();
    return mimeType ? new Blob([blob], { type: mimeType }) : blob;
  }

  throw new Error(`Método de compresión ZIP no soportado (${entry.compressionMethod}) en "${entry.path}".`);
}

export async function extractZipEntryText(entry: ZipEntry): Promise<string> {
  const blob = await extractZipEntryBlob(entry);
  return blob.text();
}
