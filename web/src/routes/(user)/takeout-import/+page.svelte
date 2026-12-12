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
    getAllAlbums,
    getBaseUrl,
    updateAsset,
    type UpdateAssetDto,
  } from '@immich/sdk';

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
          // DUPLICATE FOUND: apply JSON metadata to existing asset if enabled!
          const updateDto = updateDuplicates ? buildUpdateDto(meta) : null;
          if (updateDto) {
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
      }
    }

    currentFileLabel = '';
    running = false;
    addLog(
      cancelled
        ? 'Importación cancelada por el usuario.'
        : `Finalizado: ${stats.uploaded} subidos, ${stats.duplicatesUpdated} duplicados actualizados con JSON, ${stats.duplicatesSkipped} omitidos, ${stats.errors} errores.`,
    );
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

    <!-- Selector de archivos ZIP -->
    <div class="mb-6 rounded-2xl border-2 border-dashed border-gray-500/40 bg-gray-500/5 p-6 text-center">
      <input
        id="takeout-zip-input"
        type="file"
        accept=".zip,application/zip"
        multiple
        disabled={running || scanning}
        class="hidden"
        onchange={(e) => handleFilesSelected((e.currentTarget as HTMLInputElement).files)}
      />
      <label
        for="takeout-zip-input"
        class="inline-flex cursor-pointer items-center gap-2 rounded-xl bg-immich-primary px-5 py-2.5 text-sm font-semibold text-white hover:opacity-90 {running ||
        scanning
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
          {#if !running}
            <button
              type="button"
              class="rounded-xl bg-immich-primary px-5 py-2 text-sm font-semibold text-white hover:opacity-90"
              onclick={startImport}
            >
              Iniciar importación ({effectiveCount})
            </button>
          {:else}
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
          {/if}
        </div>
      </div>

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
