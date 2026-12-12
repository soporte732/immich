<script lang="ts">
  import UserPageLayout from '#lib/components/layouts/UserPageLayout.svelte';
  import {
    buildTakeoutPlan,
    parseDateFromFilename,
    parseTakeoutJson,
    type TakeoutJsonMetadata,
    type TakeoutMediaItem,
  } from '#lib/utils/takeout-parser.ts';
  import { extractZipEntryBlob, readZipEntries, type ZipEntry } from '#lib/utils/takeout-zip.ts';
  import {
    AssetUploadAction,
    AssetVisibility,
    addAssetsToAlbum,
    checkBulkUpload,
    createAlbum,
    deleteAlbum,
    deleteAssets,
    getAllAlbums,
    getAssetInfo,
    getBaseUrl,
    removeAssetFromAlbum,
    updateAsset,
    type UpdateAssetDto,
  } from '@immich/sdk';
  import { onMount } from 'svelte';

  const LAST_IMPORT_STORAGE_KEY = 'immich_takeout_last_import_v1';

  interface DuplicateSnapshot {
    id: string;
    prev: UpdateAssetDto;
  }

  interface LastImportRecord {
    timestamp: string;
    zipNames: string[];
    uploadedAssetIds: string[];
    updatedDuplicates: DuplicateSnapshot[];
    createdAlbumIds: string[];
    addedToAlbums: { albumId: string; assetIds: string[] }[];
  }

  interface ImportStats {
    total: number;
    processed: number;
    uploaded: number;
    duplicatesUpdated: number;
    duplicatesSkipped: number;
    trashedSkipped: number;
    videosSkipped: number;
    errors: number;
  }

  let selectedZips = $state<File[]>([]);
  let scanning = $state(false);
  let scanError = $state<string | null>(null);
  let items = $state<TakeoutMediaItem[]>([]);

  // Opciones de importación
  let applyJsonDates = $state(true);
  let updateDuplicates = $state(true);
  let applyExtraMetadata = $state(true);
  let createAlbumsFromFolders = $state(true);
  let skipTrashed = $state(true);
  let skipVideos = $state(false);

  // Estado de ejecución
  let running = $state(false);
  let paused = $state(false);
  let cancelled = $state(false);
  let currentFileLabel = $state('');
  let stats = $state<ImportStats>({
    total: 0,
    processed: 0,
    uploaded: 0,
    duplicatesUpdated: 0,
    duplicatesSkipped: 0,
    trashedSkipped: 0,
    videosSkipped: 0,
    errors: 0,
  });
  let logs = $state<string[]>([]);
  let lastImport = $state<LastImportRecord | null>(null);
  let reverting = $state(false);
  let revertStatus = $state('');
  let revertByZipProgress = $state({ scanned: 0, total: 0, matched: 0, deleted: 0 });

  function loadLastImportRecord() {
    try {
      const raw = localStorage.getItem(LAST_IMPORT_STORAGE_KEY);
      if (raw) {
        lastImport = JSON.parse(raw) as LastImportRecord;
      }
    } catch {
      lastImport = null;
    }
  }

  function saveLastImportRecord(record: LastImportRecord | null) {
    lastImport = record;
    try {
      if (record) {
        localStorage.setItem(LAST_IMPORT_STORAGE_KEY, JSON.stringify(record));
      } else {
        localStorage.removeItem(LAST_IMPORT_STORAGE_KEY);
      }
    } catch {
      // ignore quota errors
    }
  }

  onMount(() => {
    loadLastImportRecord();
  });

  const imageCount = $derived(items.filter((i) => !i.isVideo).length);
  const videoCount = $derived(items.filter((i) => i.isVideo).length);
  const withJsonCount = $derived(items.filter((i) => Boolean(i.jsonEntry)).length);
  const trashedCount = $derived(items.filter((i) => i.isTrashedPath).length);
  const detectedAlbums = $derived.by(() => {
    const set = new Set<string>();
    for (const item of items) {
      if (item.albumName && !item.isTrashedPath) set.add(item.albumName);
    }
    return Array.from(set).sort((a, b) => a.localeCompare(b));
  });
  const effectiveCount = $derived(
    items.filter((i) => (!skipVideos || !i.isVideo) && (!skipTrashed || !i.isTrashedPath)).length,
  );
  const progressPercent = $derived(stats.total > 0 ? Math.round((stats.processed / stats.total) * 100) : 0);

  function hashBlobWithWorker(file: File): Promise<string> {
    return new Promise<string>((resolve, reject) => {
      const worker = new Worker(new URL('../../../lib/workers/hash-file.ts', import.meta.url), { type: 'module' });
      worker.addEventListener('message', ({ data }: MessageEvent<{ result?: string; error?: string }>) => {
        worker.terminate();
        if (data.error) reject(new Error(data.error));
        else resolve(data.result!);
      });
      worker.addEventListener('error', (event) => {
        worker.terminate();
        reject(new Error(event.message || 'Error calculando SHA-1'));
      });
      worker.postMessage(file);
    });
  }

  function addLog(message: string) {
    const ts = new Date().toLocaleTimeString();
    logs = [`[${ts}] ${message}`, ...logs.slice(0, 299)];
  }

  async function handleFilesSelected(fileList: FileList | null) {
    if (!fileList || fileList.length === 0) return;
    const zips = Array.from(fileList).filter((f) => f.name.toLowerCase().endsWith('.zip'));
    if (zips.length === 0) {
      scanError = 'Selecciona uno o más archivos .zip exportados desde Google Takeout.';
      return;
    }

    selectedZips = zips;
    scanning = true;
    scanError = null;
    items = [];
    logs = [];

    try {
      const allEntries: ZipEntry[] = [];
      for (const zip of zips) {
        const entries = await readZipEntries(zip);
        allEntries.push(...entries);
      }
      items = buildTakeoutPlan(allEntries);
      stats = {
        total: items.length,
        processed: 0,
        uploaded: 0,
        duplicatesUpdated: 0,
        duplicatesSkipped: 0,
        trashedSkipped: 0,
        videosSkipped: 0,
        errors: 0,
      };
      addLog(
        `Análisis completado: ${zips.length} ZIP(s), ${items.length} medios (${items.filter((i) => i.jsonEntry).length} con JSON).`,
      );
    } catch (e) {
      scanError = e instanceof Error ? e.message : 'No se pudieron leer los archivos ZIP.';
    } finally {
      scanning = false;
    }
  }

  function buildUpdateDto(meta: TakeoutJsonMetadata): UpdateAssetDto | null {
    const dto: UpdateAssetDto = {};
    let hasChanges = false;

    if (applyJsonDates && meta.dateTimeOriginal) {
      dto.dateTimeOriginal = meta.dateTimeOriginal;
      hasChanges = true;
    }
    if (applyExtraMetadata) {
      if (meta.latitude !== undefined && meta.longitude !== undefined) {
        dto.latitude = meta.latitude;
        dto.longitude = meta.longitude;
        hasChanges = true;
      }
      if (meta.description) {
        dto.description = meta.description;
        hasChanges = true;
      }
      if (meta.isFavorite) {
        dto.isFavorite = true;
        hasChanges = true;
      }
      if (meta.isArchived) {
        dto.visibility = AssetVisibility.Archive;
        hasChanges = true;
      }
    }

    return hasChanges ? dto : null;
  }

  async function waitWhilePaused() {
    while (paused && !cancelled) {
      await new Promise((r) => setTimeout(r, 250));
    }
  }

  async function startImport() {
    if (running || items.length === 0) return;

    running = true;
    paused = false;
    cancelled = false;
    logs = [];
    stats = {
      total: items.length,
      processed: 0,
      uploaded: 0,
      duplicatesUpdated: 0,
      duplicatesSkipped: 0,
      trashedSkipped: 0,
      videosSkipped: 0,
      errors: 0,
    };

    // Map existing albums by lowercase name so we never create duplicate albums
    const albumIdByLowerName = new Map<string, string>();
    const pendingAlbumAssets = new Map<string, string[]>();
    const record: LastImportRecord = {
      timestamp: new Date().toISOString(),
      zipNames: selectedZips.map((z) => z.name),
      uploadedAssetIds: [],
      updatedDuplicates: [],
      createdAlbumIds: [],
      addedToAlbums: [],
    };

    if (createAlbumsFromFolders && detectedAlbums.length > 0) {
      try {
        const existingAlbums = await getAllAlbums({});
        for (const album of existingAlbums) {
          albumIdByLowerName.set(album.albumName.trim().toLowerCase(), album.id);
        }
      } catch (e) {
        addLog(`Aviso: no se pudieron listar álbumes existentes (${e instanceof Error ? e.message : String(e)})`);
      }
    }

    async function ensureAlbumId(albumName: string): Promise<string | undefined> {
      const key = albumName.trim().toLowerCase();
      const existing = albumIdByLowerName.get(key);
      if (existing) return existing;
      try {
        const created = await createAlbum({ createAlbumDto: { albumName: albumName.trim() } });
        albumIdByLowerName.set(key, created.id);
        record.createdAlbumIds.push(created.id);
        addLog(`Álbum creado: "${albumName.trim()}"`);
        return created.id;
      } catch (e) {
        addLog(`Error creando álbum "${albumName}": ${e instanceof Error ? e.message : String(e)}`);
        return undefined;
      }
    }

    function queueAlbumAsset(albumName: string | undefined, assetId: string) {
      if (!createAlbumsFromFolders || !albumName) return;
      const list = pendingAlbumAssets.get(albumName) ?? [];
      list.push(assetId);
      pendingAlbumAssets.set(albumName, list);
    }

    const baseUrl = getBaseUrl();

    for (const item of items) {
      if (cancelled) break;
      await waitWhilePaused();
      if (cancelled) break;

      currentFileLabel = item.fileName;

      if (skipVideos && item.isVideo) {
        stats = { ...stats, processed: stats.processed + 1, videosSkipped: stats.videosSkipped + 1 };
        continue;
      }

      try {
        // 1. Parse paired JSON if present
        let meta: TakeoutJsonMetadata = {};
        if (item.jsonEntry) {
          try {
            meta = await parseTakeoutJson(item.jsonEntry);
          } catch {
            // Malformed JSON shouldn't block uploading the media file
          }
        }

        if (skipTrashed && (item.isTrashedPath || meta.isTrashed)) {
          stats = { ...stats, processed: stats.processed + 1, trashedSkipped: stats.trashedSkipped + 1 };
          continue;
        }

        // Fallback date from filename if JSON didn't have a timestamp
        if (!meta.dateTimeOriginal) {
          meta.dateTimeOriginal = parseDateFromFilename(item.fileName);
        }

        // 2. Extract file blob from ZIP & compute SHA-1 checksum
        const blob = await extractZipEntryBlob(item.entry, item.mimeType);
        const createdIso = meta.dateTimeOriginal ?? item.entry.lastModified.toISOString();
        const createdMs = new Date(createdIso).getTime();
        const mediaFile = new File([blob], item.fileName, {
          type: item.mimeType,
          lastModified: Number.isNaN(createdMs) ? Date.now() : createdMs,
        });

        const checksum = await hashBlobWithWorker(mediaFile);

        // 3. Check if asset already exists in Immich (duplicate detection)
        const checkRes = await checkBulkUpload({
          assetBulkUploadCheckDto: {
            assets: [{ id: item.id, checksum }],
          },
        });
        const checkItem = checkRes.results[0];

        if (checkItem?.action === AssetUploadAction.Reject && checkItem.assetId) {
          // DUPLICATE FOUND: snapshot previous metadata first so we can revert if needed!
          const updateDto = updateDuplicates ? buildUpdateDto(meta) : null;
          if (updateDto) {
            try {
              const existing = await getAssetInfo({ id: checkItem.assetId });
              const prev: UpdateAssetDto = {};
              if (updateDto.dateTimeOriginal !== undefined) {
                prev.dateTimeOriginal = existing.exifInfo?.dateTimeOriginal ?? existing.fileCreatedAt;
              }
              if (updateDto.latitude !== undefined && existing.exifInfo?.latitude != null) {
                prev.latitude = existing.exifInfo.latitude;
              }
              if (updateDto.longitude !== undefined && existing.exifInfo?.longitude != null) {
                prev.longitude = existing.exifInfo.longitude;
              }
              if (updateDto.description !== undefined) {
                prev.description = existing.exifInfo?.description ?? '';
              }
              if (updateDto.isFavorite !== undefined) {
                prev.isFavorite = existing.isFavorite;
              }
              if (updateDto.visibility !== undefined) {
                prev.visibility = existing.visibility;
              }
              record.updatedDuplicates.push({ id: checkItem.assetId, prev });
            } catch {
              // If snapshot fails, still apply update
            }
            await updateAsset({ id: checkItem.assetId, updateAssetDto: updateDto });
            queueAlbumAsset(item.albumName, checkItem.assetId);
            stats = {
              ...stats,
              processed: stats.processed + 1,
              duplicatesUpdated: stats.duplicatesUpdated + 1,
            };
          } else {
            queueAlbumAsset(item.albumName, checkItem.assetId);
            stats = {
              ...stats,
              processed: stats.processed + 1,
              duplicatesSkipped: stats.duplicatesSkipped + 1,
            };
          }
          continue;
        }

        // 4. Upload new media file to Immich
        const formData = new FormData();
        formData.append('deviceAssetId', `takeout-${item.fileName}-${mediaFile.size}-${createdMs}`);
        formData.append('deviceId', 'WEB-TAKEOUT');
        formData.append('fileCreatedAt', createdIso);
        formData.append('fileModifiedAt', createdIso);
        formData.append('isFavorite', meta.isFavorite && applyExtraMetadata ? 'true' : 'false');
        if (meta.isArchived && applyExtraMetadata) {
          formData.append('visibility', AssetVisibility.Archive);
        }
        formData.append('assetData', mediaFile, item.fileName);

        const uploadRes = await fetch(`${baseUrl}/assets`, {
          method: 'POST',
          credentials: 'include',
          headers: { 'x-immich-checksum': checksum },
          body: formData,
        });

        if (!uploadRes.ok) {
          const errText = await uploadRes.text().catch(() => '');
          throw new Error(`HTTP ${uploadRes.status} ${errText.slice(0, 120)}`);
        }

        const uploaded = (await uploadRes.json()) as { id: string; status?: string };
        const assetId = uploaded.id;

        // 5. Reinforce exact JSON metadata (dateTimeOriginal, GPS, description, favorite)
        const updateDto = buildUpdateDto(meta);
        if (assetId && updateDto) {
          await updateAsset({ id: assetId, updateAssetDto: updateDto });
        }

        if (assetId) {
          queueAlbumAsset(item.albumName, assetId);
        }

        if (uploaded.status === 'duplicate') {
          stats = {
            ...stats,
            processed: stats.processed + 1,
            duplicatesUpdated: updateDto ? stats.duplicatesUpdated + 1 : stats.duplicatesUpdated,
            duplicatesSkipped: updateDto ? stats.duplicatesSkipped : stats.duplicatesSkipped + 1,
          };
        } else {
          if (assetId) record.uploadedAssetIds.push(assetId);
          stats = { ...stats, processed: stats.processed + 1, uploaded: stats.uploaded + 1 };
        }
      } catch (e) {
        stats = { ...stats, processed: stats.processed + 1, errors: stats.errors + 1 };
        addLog(`Error en "${item.fileName}": ${e instanceof Error ? e.message : String(e)}`);
      }
    }

    // 6. Assign assets to albums in batches
    if (createAlbumsFromFolders && pendingAlbumAssets.size > 0 && !cancelled) {
      currentFileLabel = 'Organizando álbumes...';
      for (const [albumName, assetIds] of pendingAlbumAssets.entries()) {
        const albumId = await ensureAlbumId(albumName);
        if (!albumId) continue;
        for (let i = 0; i < assetIds.length; i += 200) {
          const chunk = assetIds.slice(i, i + 200);
          try {
            await addAssetsToAlbum({ id: albumId, bulkIdsDto: { ids: chunk } });
          } catch (e) {
            addLog(`Error agregando fotos al álbum "${albumName}": ${e instanceof Error ? e.message : String(e)}`);
          }
        }
        record.addedToAlbums.push({ albumId, assetIds });
      }
    }

    if (
      record.uploadedAssetIds.length > 0 ||
      record.updatedDuplicates.length > 0 ||
      record.createdAlbumIds.length > 0 ||
      record.addedToAlbums.length > 0
    ) {
      saveLastImportRecord(record);
    }

    currentFileLabel = '';
    running = false;
    addLog(
      cancelled
        ? 'Importación cancelada por el usuario.'
        : `Finalizado: ${stats.uploaded} subidos, ${stats.duplicatesUpdated} duplicados actualizados con JSON, ${stats.duplicatesSkipped} omitidos, ${stats.errors} errores.`,
    );
  }

  async function revertLastImport() {
    if (!lastImport || reverting || running) return;
    const rec = lastImport;
    const summary = [
      rec.uploadedAssetIds.length > 0 ? `• Enviar a papelera ${rec.uploadedAssetIds.length} archivo(s) subidos` : '',
      rec.updatedDuplicates.length > 0
        ? `• Restaurar fecha y metadatos previos en ${rec.updatedDuplicates.length} duplicado(s)`
        : '',
      rec.createdAlbumIds.length > 0 ? `• Eliminar ${rec.createdAlbumIds.length} álbum(es) creados` : '',
      rec.addedToAlbums.length > 0 ? `• Quitar asignaciones en ${rec.addedToAlbums.length} álbum(es)` : '',
    ]
      .filter(Boolean)
      .join('\n');

    if (!confirm(`¿Revertir los cambios de la última subida en ZIP?\n\n${summary}`)) {
      return;
    }

    reverting = true;
    revertStatus = 'Iniciando reversión...';
    let revertedUploaded = 0;
    let revertedDuplicates = 0;
    let revertedAlbums = 0;
    let revertErrors = 0;

    try {
      // 1. Restore previous metadata on updated duplicates
      for (let i = 0; i < rec.updatedDuplicates.length; i++) {
        const dup = rec.updatedDuplicates[i];
        revertStatus = `Restaurando metadatos de duplicados (${i + 1}/${rec.updatedDuplicates.length})...`;
        try {
          if (Object.keys(dup.prev).length > 0) {
            await updateAsset({ id: dup.id, updateAssetDto: dup.prev });
          }
          revertedDuplicates++;
        } catch (e) {
          revertErrors++;
          addLog(`Error restaurando duplicado ${dup.id}: ${e instanceof Error ? e.message : String(e)}`);
        }
      }

      // 2. Remove assets from albums & delete newly created albums
      const createdSet = new Set(rec.createdAlbumIds);
      for (const entry of rec.addedToAlbums) {
        if (createdSet.has(entry.albumId)) continue;
        revertStatus = 'Quitando archivos de álbumes existentes...';
        for (let i = 0; i < entry.assetIds.length; i += 200) {
          try {
            await removeAssetFromAlbum({
              id: entry.albumId,
              bulkIdsDto: { ids: entry.assetIds.slice(i, i + 200) },
            });
          } catch (e) {
            revertErrors++;
            addLog(`Error quitando fotos del álbum ${entry.albumId}: ${e instanceof Error ? e.message : String(e)}`);
          }
        }
      }

      for (const albumId of rec.createdAlbumIds) {
        revertStatus = 'Eliminando álbumes creados...';
        try {
          await deleteAlbum({ id: albumId });
          revertedAlbums++;
        } catch (e) {
          revertErrors++;
          addLog(`Error eliminando álbum ${albumId}: ${e instanceof Error ? e.message : String(e)}`);
        }
      }

      // 3. Move newly uploaded assets to trash
      for (let i = 0; i < rec.uploadedAssetIds.length; i += 200) {
        const chunk = rec.uploadedAssetIds.slice(i, i + 200);
        revertStatus = `Enviando archivos subidos a papelera (${Math.min(i + chunk.length, rec.uploadedAssetIds.length)}/${rec.uploadedAssetIds.length})...`;
        try {
          await deleteAssets({ assetBulkDeleteDto: { ids: chunk, force: false } });
          revertedUploaded += chunk.length;
        } catch (e) {
          revertErrors++;
          addLog(`Error enviando lote a papelera: ${e instanceof Error ? e.message : String(e)}`);
        }
      }

      saveLastImportRecord(null);
      addLog(
        `Reversión completada: ${revertedUploaded} enviados a papelera, ${revertedDuplicates} duplicados restaurados, ${revertedAlbums} álbumes eliminados, ${revertErrors} errores.`,
      );
    } finally {
      reverting = false;
      revertStatus = '';
    }
  }

  async function revertBySelectedZips() {
    if (reverting || running || items.length === 0) return;

    const targetItems = items.filter((i) => (!skipVideos || !i.isVideo) && (!skipTrashed || !i.isTrashedPath));
    if (targetItems.length === 0) {
      addLog('No hay archivos seleccionados en el ZIP para buscar y borrar.');
      return;
    }

    if (
      !confirm(
        `Se buscarán en Immich los ${targetItems.length} archivo(s) del ZIP seleccionado (por huella SHA-1) para enviarlos a la papelera.\n\nAntes de borrar se te mostrará cuántos se encontraron para confirmar.\n\n¿Iniciar búsqueda?`,
      )
    ) {
      return;
    }

    reverting = true;
    cancelled = false;
    revertByZipProgress = { scanned: 0, total: targetItems.length, matched: 0, deleted: 0 };
    revertStatus = `Buscando archivos del ZIP en Immich (0/${targetItems.length})...`;
    addLog(`Iniciando búsqueda en Immich de ${targetItems.length} archivo(s) desde ${selectedZips.length} ZIP(s)...`);

    const matchedAssetIds = new Set<string>();
    const pendingBatch: { id: string; checksum: string; fileName: string }[] = [];
    let scanErrors = 0;

    async function flushCheckBatch() {
      if (pendingBatch.length === 0) return;
      const batch = pendingBatch.splice(0, pendingBatch.length);
      try {
        const res = await checkBulkUpload({
          assetBulkUploadCheckDto: {
            assets: batch.map((b) => ({ id: b.id, checksum: b.checksum })),
          },
        });
        for (const r of res.results) {
          if (r.action === AssetUploadAction.Reject && r.assetId) {
            matchedAssetIds.add(r.assetId);
          }
        }
      } catch (e) {
        scanErrors += batch.length;
        addLog(`Error verificando lote en Immich: ${e instanceof Error ? e.message : String(e)}`);
      }
      revertByZipProgress = { ...revertByZipProgress, matched: matchedAssetIds.size };
    }

    try {
      for (let i = 0; i < targetItems.length; i++) {
        if (cancelled) break;
        const item = targetItems[i];
        currentFileLabel = item.fileName;
        try {
          const blob = await extractZipEntryBlob(item.entry, item.mimeType);
          const mediaFile = new File([blob], item.fileName, { type: item.mimeType });
          const checksum = await hashBlobWithWorker(mediaFile);
          pendingBatch.push({ id: item.id, checksum, fileName: item.fileName });
          if (pendingBatch.length >= 25) {
            await flushCheckBatch();
          }
        } catch (e) {
          scanErrors++;
          addLog(`Error leyendo "${item.fileName}" del ZIP: ${e instanceof Error ? e.message : String(e)}`);
        }
        revertByZipProgress = {
          ...revertByZipProgress,
          scanned: i + 1,
          matched: matchedAssetIds.size,
        };
        revertStatus = `Buscando archivos del ZIP en Immich (${i + 1}/${targetItems.length}) · encontrados: ${matchedAssetIds.size}`;
      }

      if (!cancelled) {
        await flushCheckBatch();
      }

      if (cancelled) {
        addLog('Búsqueda para revertir por ZIP cancelada por el usuario.');
        return;
      }

      const idsToDelete = Array.from(matchedAssetIds);
      if (idsToDelete.length === 0) {
        addLog(
          `Búsqueda finalizada: no se encontró ninguno de los ${targetItems.length} archivo(s) del ZIP en tu biblioteca de Immich${scanErrors > 0 ? ` (${scanErrors} errores)` : ''}.`,
        );
        return;
      }

      if (
        !confirm(
          `Se encontraron ${idsToDelete.length} archivo(s) del ZIP en tu biblioteca de Immich (de ${targetItems.length} revisados).\n\n¿Enviar estos ${idsToDelete.length} archivo(s) a la papelera de Immich?`,
        )
      ) {
        addLog(`Eliminación cancelada por el usuario (${idsToDelete.length} coincidencia(s) sin borrar).`);
        return;
      }

      let deletedCount = 0;
      let deleteErrors = 0;
      for (let i = 0; i < idsToDelete.length; i += 200) {
        const chunk = idsToDelete.slice(i, i + 200);
        revertStatus = `Enviando a papelera (${Math.min(i + chunk.length, idsToDelete.length)}/${idsToDelete.length})...`;
        try {
          await deleteAssets({ assetBulkDeleteDto: { ids: chunk, force: false } });
          deletedCount += chunk.length;
          revertByZipProgress = { ...revertByZipProgress, deleted: deletedCount };
        } catch (e) {
          deleteErrors++;
          addLog(`Error enviando lote a papelera: ${e instanceof Error ? e.message : String(e)}`);
        }
      }

      addLog(
        `Reversión por ZIP completada: ${deletedCount} de ${idsToDelete.length} archivo(s) enviados a papelera (${scanErrors + deleteErrors} errores).`,
      );
    } finally {
      currentFileLabel = '';
      reverting = false;
      revertStatus = '';
    }
  }

  function downloadLog() {
    const blob = new Blob([logs.slice().reverse().join('\n')], { type: 'text/plain;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `immich-takeout-log-${new Date().toISOString().slice(0, 10)}.txt`;
    a.click();
    URL.revokeObjectURL(url);
  }

  function formatBytes(bytes: number): string {
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
    return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
  }
</script>

<UserPageLayout title="Importar Google Takeout">
  <div class="mx-auto max-w-4xl p-4 sm:p-6">
    <div class="mb-6">
      <h1 class="text-2xl font-bold">Importar Google Takeout (.zip)</h1>
      <p class="mt-1 text-sm opacity-75">
        Carga uno o varios archivos ZIP de Google Takeout directamente desde tu navegador (sin ocupar espacio temporal en el servidor).
        Empareja automáticamente cada foto o video con su archivo JSON para conservar la fecha real, ubicación GPS, descripción y álbumes.
      </p>
    </div>

    {#if scanError}
      <div class="mb-4 rounded-xl border border-red-500/40 bg-red-500/10 px-4 py-3 text-sm text-red-400">
        {scanError}
      </div>
    {/if}

    {#if lastImport}
      <div class="mb-6 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-500/35 bg-amber-500/10 p-4">
        <div class="text-sm">
          <div class="font-semibold">Última importación en ZIP ({new Date(lastImport.timestamp).toLocaleString()})</div>
          <div class="mt-0.5 text-xs opacity-80">
            {lastImport.uploadedAssetIds.length} subidos · {lastImport.updatedDuplicates.length} duplicados actualizados ·
            {lastImport.createdAlbumIds.length} álbumes creados
          </div>
          {#if reverting && revertStatus}
            <div class="mt-1 text-xs font-medium text-amber-300">{revertStatus}</div>
          {/if}
        </div>
        <button
          type="button"
          disabled={reverting || running}
          onclick={revertLastImport}
          class="rounded-xl border border-red-500/50 bg-red-500/15 px-4 py-2 text-xs font-semibold text-red-300 hover:bg-red-500/25 disabled:opacity-50"
        >
          {reverting ? 'Revirtiendo...' : 'Revertir última subida'}
        </button>
      </div>
    {/if}

    <!-- Selector de archivos ZIP -->
    <div class="mb-6 rounded-2xl border-2 border-dashed border-gray-500/40 bg-gray-500/5 p-6 text-center">
      <input
        id="takeout-zip-input"
        type="file"
        accept=".zip,application/zip"
        multiple
        disabled={running || scanning || reverting}
        class="hidden"
        onchange={(e) => handleFilesSelected((e.currentTarget as HTMLInputElement).files)}
      />
      <label
        for="takeout-zip-input"
        class="inline-flex cursor-pointer items-center gap-2 rounded-xl bg-immich-primary px-5 py-2.5 text-sm font-semibold text-white hover:opacity-90 {running ||
        scanning ||
        reverting
          ? 'pointer-events-none opacity-50'
          : ''}"
      >
        {scanning ? 'Analizando ZIPs...' : 'Seleccionar archivos .zip de Google Takeout'}
      </label>
      <p class="mt-2 text-xs opacity-70">
        Puedes seleccionar todos los archivos <code>takeout-*.zip</code> al mismo tiempo para emparejar JSONs repartidos entre varios ZIPs.
      </p>

      {#if selectedZips.length > 0}
        <div class="mt-4 flex flex-wrap justify-center gap-2">
          {#each selectedZips as zip (zip.name)}
            <span class="rounded-lg border border-gray-500/30 bg-gray-500/10 px-2.5 py-1 text-xs">
              {zip.name} ({formatBytes(zip.size)})
            </span>
          {/each}
        </div>
      {/if}
    </div>

    {#if items.length > 0}
      <!-- Resumen del análisis -->
      <div class="mb-6 grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div class="rounded-xl border border-gray-500/25 bg-gray-500/10 p-3.5">
          <div class="text-xs opacity-70">Fotos</div>
          <div class="mt-1 text-xl font-bold">{imageCount}</div>
        </div>
        <div class="rounded-xl border border-gray-500/25 bg-gray-500/10 p-3.5">
          <div class="text-xs opacity-70">Videos</div>
          <div class="mt-1 text-xl font-bold">{videoCount}</div>
        </div>
        <div class="rounded-xl border border-gray-500/25 bg-gray-500/10 p-3.5">
          <div class="text-xs opacity-70">Con JSON emparejado</div>
          <div class="mt-1 text-xl font-bold text-green-500">{withJsonCount}</div>
        </div>
        <div class="rounded-xl border border-gray-500/25 bg-gray-500/10 p-3.5">
          <div class="text-xs opacity-70">Álbumes detectados</div>
          <div class="mt-1 text-xl font-bold">{detectedAlbums.length}</div>
        </div>
      </div>

      <!-- Opciones -->
      <div class="mb-6 rounded-xl border border-gray-500/25 bg-gray-500/5 p-4">
        <h2 class="mb-3 text-sm font-semibold">Opciones de importación</h2>
        <div class="grid gap-2.5 text-sm">
          <label class="flex cursor-pointer items-center gap-2.5">
            <input type="checkbox" bind:checked={applyJsonDates} disabled={running} />
            <span>Aplicar fechas reales del JSON (<code>photoTakenTime</code> / <code>creationTime</code>)</span>
          </label>
          <label class="flex cursor-pointer items-center gap-2.5">
            <input type="checkbox" bind:checked={updateDuplicates} disabled={running} />
            <span>
              <strong>Si encuentra duplicados</strong>, aplicarles la fecha y metadatos del JSON que se está cargando
            </span>
          </label>
          <label class="flex cursor-pointer items-center gap-2.5">
            <input type="checkbox" bind:checked={applyExtraMetadata} disabled={running} />
            <span>Aplicar ubicación GPS, descripción, favoritos y archivados del JSON</span>
          </label>
          <label class="flex cursor-pointer items-center gap-2.5">
            <input type="checkbox" bind:checked={createAlbumsFromFolders} disabled={running} />
            <span>Crear álbumes automáticamente según carpetas personalizadas ({detectedAlbums.length})</span>
          </label>
          <label class="flex cursor-pointer items-center gap-2.5">
            <input type="checkbox" bind:checked={skipTrashed} disabled={running} />
            <span>Omitir elementos en Papelera ({trashedCount})</span>
          </label>
          <label class="flex cursor-pointer items-center gap-2.5">
            <input type="checkbox" bind:checked={skipVideos} disabled={running} />
            <span>Ignorar videos y subir solo imágenes ({videoCount} videos)</span>
          </label>
        </div>

        <div class="mt-4 flex flex-wrap gap-2">
          {#if !running && !reverting}
            <button
              type="button"
              class="rounded-xl bg-immich-primary px-5 py-2 text-sm font-semibold text-white hover:opacity-90"
              onclick={startImport}
            >
              Iniciar importación ({effectiveCount})
            </button>
            <button
              type="button"
              class="rounded-xl border border-red-500/50 bg-red-500/15 px-4 py-2 text-sm font-semibold text-red-300 hover:bg-red-500/25"
              onclick={revertBySelectedZips}
            >
              Buscar y borrar archivos de este ZIP ({effectiveCount})
            </button>
          {:else if running}
            <button
              type="button"
              class="rounded-xl border border-gray-500/40 px-4 py-2 text-sm font-medium"
              onclick={() => (paused = !paused)}
            >
              {paused ? 'Reanudar' : 'Pausar'}
            </button>
            <button
              type="button"
              class="rounded-xl border border-red-500/40 px-4 py-2 text-sm font-medium text-red-400"
              onclick={() => (cancelled = true)}
            >
              Cancelar
            </button>
          {:else if reverting}
            <button
              type="button"
              class="rounded-xl border border-red-500/40 px-4 py-2 text-sm font-medium text-red-400"
              onclick={() => (cancelled = true)}
            >
              Cancelar búsqueda
            </button>
          {/if}
        </div>
      </div>

      <!-- Progreso de reversión por ZIP -->
      {#if reverting && revertByZipProgress.total > 0}
        <div class="mb-6 rounded-xl border border-red-500/35 bg-red-500/10 p-4">
          <div class="mb-2 flex items-center justify-between text-sm">
            <span class="truncate font-medium">{revertStatus || `Revisando: ${currentFileLabel}`}</span>
            <span class="shrink-0 font-semibold">
              {revertByZipProgress.scanned} / {revertByZipProgress.total} ({Math.round(
                (revertByZipProgress.scanned / revertByZipProgress.total) * 100,
              )}%)
            </span>
          </div>
          <div class="h-2.5 w-full overflow-hidden rounded-full bg-gray-500/25">
            <div
              class="h-full bg-red-500 transition-all duration-200"
              style={`width: ${Math.round((revertByZipProgress.scanned / revertByZipProgress.total) * 100)}%`}
            ></div>
          </div>
          <div class="mt-2 flex flex-wrap gap-4 text-xs">
            <div>Encontrados en Immich: <strong class="text-red-300">{revertByZipProgress.matched}</strong></div>
            <div>Enviados a papelera: <strong>{revertByZipProgress.deleted}</strong></div>
          </div>
        </div>
      {/if}

      <!-- Progreso -->
      {#if running || stats.processed > 0}
        <div class="mb-6 rounded-xl border border-gray-500/25 bg-gray-500/10 p-4">
          <div class="mb-2 flex items-center justify-between text-sm">
            <span class="truncate font-medium">
              {#if running}
                {paused ? 'En pausa' : `Procesando: ${currentFileLabel}`}
              {:else}
                Progreso final
              {/if}
            </span>
            <span class="shrink-0 font-semibold">{stats.processed} / {stats.total} ({progressPercent}%)</span>
          </div>

          <div class="h-2.5 w-full overflow-hidden rounded-full bg-gray-500/25">
            <div
              class="h-full bg-immich-primary transition-all duration-200"
              style={`width: ${progressPercent}%`}
            ></div>
          </div>

          <div class="mt-3 grid grid-cols-2 gap-2 text-xs sm:grid-cols-6">
            <div>Subidos: <strong class="text-green-500">{stats.uploaded}</strong></div>
            <div>Duplicados actualizados: <strong class="text-blue-400">{stats.duplicatesUpdated}</strong></div>
            <div>Duplicados omitidos: <strong>{stats.duplicatesSkipped}</strong></div>
            <div>Videos omitidos: <strong>{stats.videosSkipped}</strong></div>
            <div>Papelera omitida: <strong>{stats.trashedSkipped}</strong></div>
            <div>Errores: <strong class={stats.errors > 0 ? 'text-red-400' : ''}>{stats.errors}</strong></div>
          </div>
        </div>
      {/if}
    {/if}

    {#if logs.length > 0}
      <div class="rounded-xl border border-gray-500/25 bg-black/20 p-4">
        <div class="mb-2 flex items-center justify-between">
          <h3 class="text-xs font-semibold uppercase tracking-wide opacity-70">Registro de actividad</h3>
          <button
            type="button"
            class="rounded-lg border border-gray-500/30 px-2.5 py-1 text-xs hover:bg-gray-500/20"
            onclick={downloadLog}
          >
            Descargar log (.txt)
          </button>
        </div>
        <div class="max-h-56 overflow-y-auto font-mono text-xs leading-5 opacity-85">
          {#each logs as line, idx (idx)}
            <div>{line}</div>
          {/each}
        </div>
      </div>
    {/if}
  </div>
</UserPageLayout>
