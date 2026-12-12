<script lang="ts">
  import UserPageLayout from '#lib/components/layouts/UserPageLayout.svelte';
  import { getAssetMediaUrl } from '#lib/utils.ts';
  import {
    AssetMediaSize,
    AssetTypeEnum,
    deleteAssets,
    getBaseUrl,
    restoreAssets,
    searchRandom,
    type AssetResponseDto,
  } from '@immich/sdk';
  import { Icon } from '@immich/ui';
  import {
    mdiCheck,
    mdiRefresh,
    mdiTrashCanOutline,
    mdiUndoVariant,
  } from '@mdi/js';
  import { onMount } from 'svelte';

  interface HistoryEntry {
    asset: AssetResponseDto;
    action: 'keep' | 'trash';
  }

  let queue = $state<AssetResponseDto[]>([]);
  let loading = $state(false);
  let error = $state<string | null>(null);
  let includeVideos = $state(false);
  let busyAction = $state(false);

  let keptCount = $state(0);
  let trashedCount = $state(0);
  let history = $state<HistoryEntry[]>([]);

  // Swipe / drag state
  let dragging = $state(false);
  let dragStartX = 0;
  let dragOffsetX = $state(0);
  let flyOutDirection = $state<'left' | 'right' | null>(null);

  const seenIds = new Set<string>();
  const SWIPE_THRESHOLD = 95;

  const currentAsset = $derived(queue[0] ?? null);
  const nextAsset = $derived(queue[1] ?? null);
  const swipeRatio = $derived(Math.max(-1, Math.min(1, dragOffsetX / SWIPE_THRESHOLD)));

  function getPreviewUrl(asset: AssetResponseDto): string {
    return getAssetMediaUrl({ id: asset.id, size: AssetMediaSize.Preview });
  }

  function getVideoPlaybackUrl(asset: AssetResponseDto): string {
    return `${getBaseUrl()}/assets/${asset.id}/video/playback`;
  }

  async function fetchBatch(reset = false) {
    if (loading) return;
    loading = true;
    error = null;
    if (reset) {
      queue = [];
      seenIds.clear();
    }
    try {
      const results = await searchRandom({
        randomSearchDto: {
          size: 30,
          type: includeVideos ? undefined : AssetTypeEnum.Image,
        },
      });
      const fresh = results.filter((a) => !a.isTrashed && !seenIds.has(a.id));
      for (const a of fresh) {
        seenIds.add(a.id);
      }
      queue = [...queue, ...fresh];
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudieron cargar fotos al azar.';
    } finally {
      loading = false;
    }
  }

  // Preload next image for instant transitions
  $effect(() => {
    if (nextAsset && nextAsset.type === AssetTypeEnum.Image) {
      const img = new Image();
      img.src = getPreviewUrl(nextAsset);
    }
  });

  async function decide(action: 'keep' | 'trash') {
    const asset = currentAsset;
    if (!asset || busyAction) return;
    busyAction = true;
    flyOutDirection = action === 'trash' ? 'left' : 'right';

    await new Promise((r) => setTimeout(r, 170));

    queue = queue.slice(1);
    dragOffsetX = 0;
    flyOutDirection = null;

    if (action === 'trash') {
      try {
        await deleteAssets({ assetBulkDeleteDto: { ids: [asset.id], force: false } });
        trashedCount++;
        history = [{ asset, action: 'trash' }, ...history.slice(0, 29)];
      } catch (e) {
        // Put asset back on failure
        queue = [asset, ...queue];
        error = e instanceof Error ? e.message : 'No se pudo enviar a la papelera.';
      }
    } else {
      keptCount++;
      history = [{ asset, action: 'keep' }, ...history.slice(0, 29)];
    }

    busyAction = false;

    if (queue.length < 8 && !loading) {
      void fetchBatch(false);
    }
  }

  async function undoLast() {
    if (busyAction || history.length === 0) return;
    const [last, ...rest] = history;
    busyAction = true;
    error = null;
    try {
      if (last.action === 'trash') {
        await restoreAssets({ bulkIdsDto: { ids: [last.asset.id] } });
        trashedCount = Math.max(0, trashedCount - 1);
      } else {
        keptCount = Math.max(0, keptCount - 1);
      }
      history = rest;
      queue = [last.asset, ...queue];
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudo deshacer la última acción.';
    } finally {
      busyAction = false;
    }
  }

  function handlePointerDown(event: PointerEvent) {
    if (busyAction || !currentAsset) return;
    if ((event.target as HTMLElement)?.closest('button, video')) return;
    dragging = true;
    dragStartX = event.clientX;
    dragOffsetX = 0;
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
  }

  function handlePointerMove(event: PointerEvent) {
    if (!dragging) return;
    dragOffsetX = event.clientX - dragStartX;
  }

  function handlePointerUp() {
    if (!dragging) return;
    dragging = false;
    if (dragOffsetX <= -SWIPE_THRESHOLD) {
      void decide('trash');
    } else if (dragOffsetX >= SWIPE_THRESHOLD) {
      void decide('keep');
    } else {
      dragOffsetX = 0;
    }
  }

  function handleKeydown(event: KeyboardEvent) {
    if (event.target instanceof HTMLInputElement || event.target instanceof HTMLTextAreaElement) return;
    if (event.key === 'ArrowLeft' || event.key === 'a' || event.key === 'A') {
      event.preventDefault();
      void decide('trash');
    } else if (event.key === 'ArrowRight' || event.key === 'd' || event.key === 'D') {
      event.preventDefault();
      void decide('keep');
    } else if (event.key === 'z' || event.key === 'Z' || event.key === 'Backspace') {
      event.preventDefault();
      void undoLast();
    }
  }

  function formatAssetDate(asset: AssetResponseDto): string {
    const raw = asset.exifInfo?.dateTimeOriginal ?? asset.fileCreatedAt;
    if (!raw) return '';
    try {
      return new Date(raw).toLocaleString();
    } catch {
      return raw;
    }
  }

  onMount(() => {
    void fetchBatch(true);
  });
</script>

<svelte:window onkeydown={handleKeydown} />

<UserPageLayout title="Aprobar fotos">
  <div class="mx-auto flex h-full max-w-3xl flex-col px-4 py-4 sm:px-6">
    <!-- Cabecera y estadísticas -->
    <div class="mb-4 flex flex-wrap items-center justify-between gap-3">
      <div>
        <h1 class="text-xl font-bold sm:text-2xl">Aprobación de fotos al azar</h1>
        <p class="text-xs opacity-75">
          Desliza o presiona <strong>← Izquierda</strong> para papelera · <strong>Derecha →</strong> para conservar
        </p>
      </div>

      <div class="flex flex-wrap items-center gap-3 text-xs">
        <label class="flex cursor-pointer items-center gap-1.5 rounded-lg border border-gray-500/30 bg-gray-500/10 px-2.5 py-1.5">
          <input
            type="checkbox"
            bind:checked={includeVideos}
            onchange={() => fetchBatch(true)}
          />
          <span>Incluir videos</span>
        </label>
        <span class="rounded-lg bg-green-500/15 px-2.5 py-1.5 font-semibold text-green-400">
          Conservadas: {keptCount}
        </span>
        <span class="rounded-lg bg-red-500/15 px-2.5 py-1.5 font-semibold text-red-400">
          Papelera: {trashedCount}
        </span>
      </div>
    </div>

    {#if error}
      <div class="mb-3 rounded-xl border border-red-500/40 bg-red-500/10 px-4 py-2.5 text-sm text-red-400">
        {error}
      </div>
    {/if}

    <!-- Área de tarjeta deslizable -->
    <div class="relative flex flex-1 flex-col items-center justify-center">
      {#if !currentAsset && loading}
        <div class="py-20 text-center text-sm opacity-75">Cargando fotos al azar...</div>
      {:else if !currentAsset}
        <div class="flex flex-col items-center gap-4 py-16 text-center">
          <p class="text-sm opacity-75">No hay más fotos disponibles en este lote.</p>
          <button
            type="button"
            onclick={() => fetchBatch(true)}
            class="inline-flex items-center gap-2 rounded-xl bg-immich-primary px-5 py-2.5 text-sm font-semibold text-white hover:opacity-90"
          >
            <Icon icon={mdiRefresh} size="18" />
            <span>Cargar nuevo lote al azar</span>
          </button>
        </div>
      {:else}
        <div
          role="application"
          aria-label="Tarjeta de revisión de foto"
          onpointerdown={handlePointerDown}
          onpointermove={handlePointerMove}
          onpointerup={handlePointerUp}
          onpointercancel={handlePointerUp}
          class="relative flex w-full max-w-xl touch-none select-none flex-col overflow-hidden rounded-3xl border border-gray-500/30 bg-black/80 shadow-2xl {dragging
            ? 'cursor-grabbing'
            : 'cursor-grab transition-transform duration-200 ease-out'}"
          style={`transform: translateX(${
            flyOutDirection === 'left' ? -520 : flyOutDirection === 'right' ? 520 : dragOffsetX
          }px) rotate(${
            flyOutDirection === 'left' ? -18 : flyOutDirection === 'right' ? 18 : dragOffsetX * 0.04
          }deg);`}
        >
          <!-- Sello visual de dirección -->
          {#if swipeRatio < -0.25 || flyOutDirection === 'left'}
            <div
              class="pointer-events-none absolute left-5 top-5 z-20 rounded-xl border-4 border-red-500 bg-black/60 px-4 py-1.5 text-lg font-extrabold tracking-wider text-red-400"
              style={`opacity: ${flyOutDirection === 'left' ? 1 : Math.min(1, Math.abs(swipeRatio))}`}
            >
              PAPELERA
            </div>
          {/if}
          {#if swipeRatio > 0.25 || flyOutDirection === 'right'}
            <div
              class="pointer-events-none absolute right-5 top-5 z-20 rounded-xl border-4 border-green-500 bg-black/60 px-4 py-1.5 text-lg font-extrabold tracking-wider text-green-400"
              style={`opacity: ${flyOutDirection === 'right' ? 1 : Math.min(1, swipeRatio)}`}
            >
              CONSERVAR
            </div>
          {/if}

          <div class="flex h-[56vh] max-h-[540px] min-h-[300px] w-full items-center justify-center bg-black">
            {#if currentAsset.type === AssetTypeEnum.Video}
              <video
                src={getVideoPlaybackUrl(currentAsset)}
                poster={getPreviewUrl(currentAsset)}
                controls
                autoplay
                muted
                loop
                playsinline
                class="max-h-full max-w-full object-contain"
              ></video>
            {:else}
              <img
                src={getPreviewUrl(currentAsset)}
                alt={currentAsset.originalFileName}
                draggable="false"
                class="pointer-events-none max-h-full max-w-full object-contain"
              />
            {/if}
          </div>

          <div class="flex items-center justify-between gap-2 bg-gray-900/90 px-4 py-3 text-xs text-gray-200">
            <span class="truncate font-medium">{currentAsset.originalFileName}</span>
            <span class="shrink-0 opacity-75">{formatAssetDate(currentAsset)}</span>
          </div>
        </div>

        <!-- Botones de decisión -->
        <div class="mt-5 flex items-center justify-center gap-4">
          <button
            type="button"
            disabled={busyAction}
            onclick={() => decide('trash')}
            title="Enviar a papelera (←)"
            class="inline-flex items-center gap-2 rounded-2xl border border-red-500/50 bg-red-500/15 px-5 py-3 text-sm font-bold text-red-300 transition hover:bg-red-500/25 disabled:opacity-40"
          >
            <Icon icon={mdiTrashCanOutline} size="22" />
            <span>Papelera</span>
          </button>

          <button
            type="button"
            disabled={busyAction || history.length === 0}
            onclick={undoLast}
            title="Deshacer (Z)"
            class="inline-flex items-center gap-1.5 rounded-2xl border border-gray-500/40 bg-gray-500/10 px-4 py-3 text-sm font-semibold transition hover:bg-gray-500/20 disabled:opacity-35"
          >
            <Icon icon={mdiUndoVariant} size="20" />
            <span>Deshacer</span>
          </button>

          <button
            type="button"
            disabled={busyAction}
            onclick={() => decide('keep')}
            title="Conservar foto (→)"
            class="inline-flex items-center gap-2 rounded-2xl border border-green-500/50 bg-green-500/15 px-5 py-3 text-sm font-bold text-green-300 transition hover:bg-green-500/25 disabled:opacity-40"
          >
            <Icon icon={mdiCheck} size="22" />
            <span>Conservar</span>
          </button>
        </div>
      {/if}
    </div>
  </div>
</UserPageLayout>
