<script lang="ts">
  import UserPageLayout from '#lib/components/layouts/UserPageLayout.svelte';
  import { onMount } from 'svelte';

  interface SecretFolder {
    id: string;
    name: string;
    assetCount: number;
    createdAt: string;
    updatedAt: string;
  }

  interface SecretAsset {
    id: string;
    type: string;
    originalFileName: string;
    localDateTime: string;
    duration: string | null;
  }

  let folders = $state<SecretFolder[]>([]);
  let loading = $state(true);
  let error = $state<string | null>(null);

  // Crear carpeta
  let showCreateForm = $state(false);
  let newName = $state('');
  let newPin = $state('');
  let creating = $state(false);

  // Carpeta seleccionada / desbloqueada
  let selectedFolder = $state<SecretFolder | null>(null);
  let unlockPin = $state('');
  let unlockError = $state<string | null>(null);
  let folderToken = $state<string | null>(null);
  let folderAssets = $state<SecretAsset[]>([]);
  let loadingAssets = $state(false);

  // Selector para agregar fotos/videos desde la galería normal
  let showAddPicker = $state(false);
  let pickerAssets = $state<SecretAsset[]>([]);
  let selectedAssetIds = $state<Set<string>>(new Set());
  let loadingPicker = $state(false);

  // Visor rápido
  let viewingIndex = $state<number | null>(null);
  let videoLoop = $state(true);

  const viewingAsset = $derived(
    viewingIndex !== null && viewingIndex >= 0 && viewingIndex < folderAssets.length
      ? folderAssets[viewingIndex]
      : null,
  );

  function secretThumbUrl(assetId: string, size: 'thumbnail' | 'preview' = 'thumbnail'): string {
    if (!selectedFolder || !folderToken) return '';
    return `/api/secret-folders/${selectedFolder.id}/assets/${assetId}/thumbnail?size=${size}&token=${encodeURIComponent(folderToken)}`;
  }

  function secretVideoUrl(assetId: string): string {
    if (!selectedFolder || !folderToken) return '';
    return `/api/secret-folders/${selectedFolder.id}/assets/${assetId}/playback?token=${encodeURIComponent(folderToken)}`;
  }

  function formatDateHeader(iso: string): string {
    if (!iso) return 'Sin fecha';
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return 'Sin fecha';
    return new Intl.DateTimeFormat('es-MX', {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      year: 'numeric',
    }).format(d);
  }

  function formatDuration(raw: string | null): string {
    if (!raw) return '';
    const trimmed = raw.trim();
    if (!trimmed || trimmed === '0:00:00.00000' || trimmed === '0') return '';
    if (trimmed.includes(':')) {
      const parts = trimmed.split(':').map((p) => Math.floor(Number(p) || 0));
      if (parts.length === 3) {
        const [h, m, s] = parts;
        return h > 0
          ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
          : `${m}:${String(s).padStart(2, '0')}`;
      }
    }
    const secs = Math.floor(Number(trimmed));
    if (!Number.isNaN(secs) && secs > 0) {
      const m = Math.floor(secs / 60);
      const s = secs % 60;
      return `${m}:${String(s).padStart(2, '0')}`;
    }
    return '';
  }

  const groupedAssets = $derived.by(() => {
    const groups: { key: string; label: string; items: { asset: SecretAsset; index: number }[] }[] = [];
    const byKey = new Map<string, { key: string; label: string; items: { asset: SecretAsset; index: number }[] }>();
    folderAssets.forEach((asset, index) => {
      const d = asset.localDateTime ? new Date(asset.localDateTime) : null;
      const key =
        d && !Number.isNaN(d.getTime())
          ? `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
          : 'no-date';
      let group = byKey.get(key);
      if (!group) {
        group = { key, label: formatDateHeader(asset.localDateTime), items: [] };
        byKey.set(key, group);
        groups.push(group);
      }
      group.items.push({ asset, index });
    });
    return groups;
  });

  function handleKeydown(e: KeyboardEvent) {
    if (viewingIndex === null) return;
    if (e.key === 'Escape') {
      viewingIndex = null;
    } else if (e.key === 'ArrowRight' && viewingIndex < folderAssets.length - 1) {
      viewingIndex += 1;
    } else if (e.key === 'ArrowLeft' && viewingIndex > 0) {
      viewingIndex -= 1;
    }
  }

  async function apiFetch<T>(url: string, init: RequestInit = {}): Promise<T> {
    const res = await fetch(url, {
      credentials: 'include',
      ...init,
      headers: {
        'Content-Type': 'application/json',
        ...(init.headers || {}),
      },
    });
    if (!res.ok) {
      let msg = `Error ${res.status}`;
      try {
        const body = await res.json();
        if (body?.message) msg = Array.isArray(body.message) ? body.message.join(', ') : body.message;
      } catch {
        // ignore
      }
      throw new Error(msg);
    }
    if (res.status === 204) return undefined as T;
    return res.json();
  }

  async function loadFolders() {
    loading = true;
    error = null;
    try {
      folders = await apiFetch<SecretFolder[]>('/api/secret-folders');
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudieron cargar las carpetas secretas.';
    } finally {
      loading = false;
    }
  }

  async function createFolder(e: SubmitEvent) {
    e.preventDefault();
    if (!newName.trim() || newPin.length < 4) {
      error = 'Ingresa un nombre y un PIN de al menos 4 caracteres.';
      return;
    }
    creating = true;
    error = null;
    try {
      await apiFetch<SecretFolder>('/api/secret-folders', {
        method: 'POST',
        body: JSON.stringify({ name: newName.trim(), pin: newPin }),
      });
      newName = '';
      newPin = '';
      showCreateForm = false;
      await loadFolders();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Error al crear la carpeta secreta.';
    } finally {
      creating = false;
    }
  }

  function openUnlockPrompt(folder: SecretFolder) {
    selectedFolder = folder;
    folderToken = null;
    folderAssets = [];
    unlockPin = '';
    unlockError = null;
    showAddPicker = false;
  }

  async function unlockFolder(e: SubmitEvent) {
    e.preventDefault();
    if (!selectedFolder) return;
    unlockError = null;
    try {
      const result = await apiFetch<{ token: string; folder: SecretFolder }>(
        `/api/secret-folders/${selectedFolder.id}/unlock`,
        {
          method: 'POST',
          body: JSON.stringify({ pin: unlockPin }),
        },
      );
      folderToken = result.token;
      selectedFolder = result.folder;
      unlockPin = '';
      await loadFolderAssets();
    } catch (e) {
      unlockError = e instanceof Error ? e.message : 'PIN incorrecto.';
    }
  }

  async function loadFolderAssets() {
    if (!selectedFolder || !folderToken) return;
    loadingAssets = true;
    try {
      folderAssets = await apiFetch<SecretAsset[]>(`/api/secret-folders/${selectedFolder.id}/assets`, {
        headers: { 'x-secret-folder-token': folderToken },
      });
    } catch (e) {
      unlockError = e instanceof Error ? e.message : 'Error al cargar elementos.';
    } finally {
      loadingAssets = false;
    }
  }

  function lockCurrentFolder() {
    selectedFolder = null;
    folderToken = null;
    folderAssets = [];
    showAddPicker = false;
    viewingIndex = null;
  }

  async function openAddPicker() {
    showAddPicker = true;
    selectedAssetIds = new Set();
    loadingPicker = true;
    try {
      const res = await apiFetch<{ assets?: { items?: SecretAsset[] } }>('/api/search/metadata', {
        method: 'POST',
        body: JSON.stringify({ page: 1, size: 60, order: 'desc' }),
      });
      pickerAssets = res.assets?.items ?? [];
    } catch (e) {
      error = e instanceof Error ? e.message : 'Error al cargar fotos recientes.';
    } finally {
      loadingPicker = false;
    }
  }

  function togglePickerSelection(id: string) {
    const next = new Set(selectedAssetIds);
    if (next.has(id)) next.delete(id);
    else next.add(id);
    selectedAssetIds = next;
  }

  async function moveSelectedToFolder() {
    if (!selectedFolder || !folderToken || selectedAssetIds.size === 0) return;
    try {
      await apiFetch(`/api/secret-folders/${selectedFolder.id}/assets`, {
        method: 'POST',
        headers: { 'x-secret-folder-token': folderToken },
        body: JSON.stringify({ assetIds: Array.from(selectedAssetIds) }),
      });
      showAddPicker = false;
      selectedAssetIds = new Set();
      await loadFolderAssets();
      await loadFolders();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Error al mover elementos.';
    }
  }

  async function removeAssetFromFolder(assetId: string) {
    if (!selectedFolder || !folderToken) return;
    try {
      await apiFetch(`/api/secret-folders/${selectedFolder.id}/assets`, {
        method: 'DELETE',
        headers: { 'x-secret-folder-token': folderToken },
        body: JSON.stringify({ assetIds: [assetId] }),
      });
      await loadFolderAssets();
      await loadFolders();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Error al sacar elemento.';
    }
  }

  async function deleteCurrentFolder() {
    if (!selectedFolder || !folderToken) return;
    if (!confirm(`¿Eliminar la carpeta "${selectedFolder.name}"? Tus fotos y videos volverán a la galería normal.`)) {
      return;
    }
    try {
      await apiFetch(`/api/secret-folders/${selectedFolder.id}`, {
        method: 'DELETE',
        headers: { 'x-secret-folder-token': folderToken },
      });
      lockCurrentFolder();
      await loadFolders();
    } catch (e) {
      error = e instanceof Error ? e.message : 'Error al eliminar la carpeta.';
    }
  }

  onMount(() => {
    void loadFolders();
  });
</script>

<UserPageLayout title="Carpetas secretas">
  <div class="mx-auto max-w-6xl p-4 sm:p-6">
    {#if error}
      <div class="mb-4 rounded-lg border border-red-500/40 bg-red-500/10 px-4 py-3 text-sm text-red-400">
        {error}
      </div>
    {/if}

    {#if !selectedFolder}
      <div class="mb-6 flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 class="text-2xl font-bold">Múltiples Carpetas Secretas</h1>
          <p class="text-sm opacity-75">
            Cada carpeta tiene su propio PIN independiente y oculta sus fotos y videos del timeline principal.
          </p>
        </div>
        <button
          type="button"
          class="rounded-lg bg-immich-primary px-4 py-2 text-sm font-semibold text-white hover:opacity-90"
          onclick={() => (showCreateForm = !showCreateForm)}
        >
          {showCreateForm ? 'Cancelar' : '+ Nueva carpeta secreta'}
        </button>
      </div>

      {#if showCreateForm}
        <form
          class="mb-6 grid max-w-xl gap-3 rounded-xl border border-gray-500/30 bg-gray-500/10 p-4"
          onsubmit={createFolder}
        >
          <label class="grid gap-1 text-sm">
            <span>Nombre de la carpeta</span>
            <input
              type="text"
              required
              bind:value={newName}
              placeholder="Ej. Documentos, Personal, Viaje..."
              class="rounded-lg border border-gray-500/40 bg-transparent px-3 py-2"
            />
          </label>
          <label class="grid gap-1 text-sm">
            <span>PIN (mínimo 4 caracteres)</span>
            <input
              type="password"
              required
              minlength="4"
              bind:value={newPin}
              placeholder="••••"
              class="rounded-lg border border-gray-500/40 bg-transparent px-3 py-2"
            />
          </label>
          <div>
            <button
              type="submit"
              disabled={creating}
              class="rounded-lg bg-immich-primary px-4 py-2 text-sm font-semibold text-white disabled:opacity-50"
            >
              {creating ? 'Creando...' : 'Crear carpeta'}
            </button>
          </div>
        </form>
      {/if}

      {#if loading}
        <p class="py-12 text-center opacity-70">Cargando carpetas secretas...</p>
      {:else if folders.length === 0}
        <div class="rounded-xl border border-dashed border-gray-500/40 p-10 text-center">
          <p class="text-lg font-medium">Aún no tienes carpetas secretas</p>
          <p class="mt-1 text-sm opacity-70">Crea tu primera carpeta con un PIN independiente para ocultar fotos y videos.</p>
        </div>
      {:else}
        <div class="grid grid-cols-1 gap-4 sm:grid-cols-2 md:grid-cols-3">
          {#each folders as folder (folder.id)}
            <button
              type="button"
              class="flex flex-col items-start rounded-xl border border-gray-500/30 bg-gray-500/10 p-5 text-left transition hover:border-immich-primary"
              onclick={() => openUnlockPrompt(folder)}
            >
              <span class="text-lg font-semibold">🔒 {folder.name}</span>
              <span class="mt-1 text-sm opacity-75">{folder.assetCount} elementos ocultos</span>
              <span class="mt-3 text-xs text-immich-primary">Clic para desbloquear con PIN →</span>
            </button>
          {/each}
        </div>
      {/if}
    {:else if !folderToken}
      <div class="mx-auto mt-10 max-w-md rounded-xl border border-gray-500/30 bg-gray-500/10 p-6">
        <h2 class="text-xl font-bold">Desbloquear "{selectedFolder.name}"</h2>
        <p class="mt-1 text-sm opacity-75">Ingresa el PIN de esta carpeta secreta.</p>

        <form class="mt-4 grid gap-3" onsubmit={unlockFolder}>
          <input
            type="password"
            required
            bind:value={unlockPin}
            placeholder="Ingresa el PIN"
            class="rounded-lg border border-gray-500/40 bg-transparent px-3 py-2"
          />
          {#if unlockError}
            <p class="text-sm text-red-400">{unlockError}</p>
          {/if}
          <div class="flex gap-2">
            <button
              type="submit"
              class="rounded-lg bg-immich-primary px-4 py-2 text-sm font-semibold text-white"
            >
              Desbloquear
            </button>
            <button
              type="button"
              class="rounded-lg border border-gray-500/40 px-4 py-2 text-sm"
              onclick={lockCurrentFolder}
            >
              Cancelar
            </button>
          </div>
        </form>
      </div>
    {:else}
      <div class="mb-5 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 class="text-2xl font-bold">🔓 {selectedFolder.name}</h2>
          <p class="text-sm opacity-75">{folderAssets.length} elementos en esta carpeta</p>
        </div>
        <div class="flex flex-wrap gap-2">
          <button
            type="button"
            class="rounded-lg bg-immich-primary px-3 py-2 text-sm font-semibold text-white"
            onclick={openAddPicker}
          >
            + Agregar fotos/videos
          </button>
          <button
            type="button"
            class="rounded-lg border border-gray-500/40 px-3 py-2 text-sm"
            onclick={lockCurrentFolder}
          >
            Bloquear y volver
          </button>
          <button
            type="button"
            class="rounded-lg border border-red-500/40 px-3 py-2 text-sm text-red-400"
            onclick={deleteCurrentFolder}
          >
            Eliminar carpeta
          </button>
        </div>
      </div>

      {#if showAddPicker}
        <div class="mb-6 rounded-xl border border-gray-500/30 bg-gray-500/10 p-4">
          <div class="mb-3 flex items-center justify-between">
            <h3 class="font-semibold">Selecciona fotos o videos recientes para ocultar aquí</h3>
            <div class="flex gap-2">
              <button
                type="button"
                disabled={selectedAssetIds.size === 0}
                class="rounded-lg bg-immich-primary px-3 py-1.5 text-sm font-semibold text-white disabled:opacity-40"
                onclick={moveSelectedToFolder}
              >
                Mover ({selectedAssetIds.size})
              </button>
              <button
                type="button"
                class="rounded-lg border border-gray-500/40 px-3 py-1.5 text-sm"
                onclick={() => (showAddPicker = false)}
              >
                Cerrar
              </button>
            </div>
          </div>

          {#if loadingPicker}
            <p class="py-6 text-center text-sm opacity-70">Cargando galería...</p>
          {:else}
            <div class="grid max-h-80 grid-cols-3 gap-2 overflow-y-auto sm:grid-cols-5 md:grid-cols-6">
              {#each pickerAssets as item (item.id)}
                <button
                  type="button"
                  class="relative aspect-square overflow-hidden rounded-lg border-2 {selectedAssetIds.has(item.id)
                    ? 'border-immich-primary'
                    : 'border-transparent'}"
                  onclick={() => togglePickerSelection(item.id)}
                >
                  <img
                    src={`/api/assets/${item.id}/thumbnail?size=thumbnail`}
                    alt={item.originalFileName}
                    class="h-full w-full object-cover"
                    loading="lazy"
                  />
                  {#if item.type === 'VIDEO'}
                    <span class="absolute right-1 bottom-1 rounded bg-black/70 px-1.5 py-0.5 text-[10px] text-white">
                      VIDEO
                    </span>
                  {/if}
                </button>
              {/each}
            </div>
          {/if}
        </div>
      {/if}

      {#if loadingAssets}
        <p class="py-12 text-center opacity-70">Cargando elementos...</p>
      {:else if folderAssets.length === 0}
        <div class="rounded-xl border border-dashed border-gray-500/40 p-10 text-center">
          <p class="opacity-75">Esta carpeta secreta está vacía. Usa "+ Agregar fotos/videos" para mover elementos aquí.</p>
        </div>
      {:else}
        <div class="flex flex-col gap-6">
          {#each groupedAssets as group (group.key)}
            <section>
              <h3 class="mb-2 text-sm font-semibold capitalize opacity-80">{group.label}</h3>
              <div class="grid grid-cols-3 gap-1 sm:grid-cols-4 md:grid-cols-5 lg:grid-cols-6">
                {#each group.items as { asset, index } (asset.id)}
                  <button
                    type="button"
                    class="group relative aspect-square w-full overflow-hidden bg-black/20 focus:outline-none"
                    onclick={() => (viewingIndex = index)}
                  >
                    <img
                      src={secretThumbUrl(asset.id, 'thumbnail')}
                      alt={asset.originalFileName}
                      class="h-full w-full object-cover transition duration-200 group-hover:scale-105"
                      loading="lazy"
                    />
                    {#if asset.type === 'VIDEO'}
                      <span class="absolute right-1.5 bottom-1.5 flex items-center gap-1 rounded bg-black/70 px-1.5 py-0.5 text-[11px] font-medium text-white">
                        {formatDuration(asset.duration) || 'VIDEO'} ▶
                      </span>
                    {/if}
                  </button>
                {/each}
              </div>
            </section>
          {/each}
        </div>
      {/if}
    {/if}

    {#if viewingAsset && viewingIndex !== null}
      <div class="fixed inset-0 z-50 flex flex-col bg-black/95">
        <div class="flex items-center justify-between gap-3 border-b border-white/10 px-4 py-3 text-white">
          <div class="min-w-0">
            <div class="truncate text-sm font-medium">{viewingAsset.originalFileName}</div>
            <div class="text-xs capitalize text-white/60">{formatDateHeader(viewingAsset.localDateTime)}</div>
          </div>
          <div class="flex shrink-0 items-center gap-2">
            {#if viewingAsset.type === 'VIDEO'}
              <label class="flex cursor-pointer items-center gap-1.5 text-xs">
                <input type="checkbox" bind:checked={videoLoop} />
                Loop
              </label>
            {/if}
            <button
              type="button"
              class="rounded-lg bg-white/10 px-3 py-1.5 text-xs font-medium hover:bg-white/20"
              onclick={async () => {
                const id = viewingAsset.id;
                viewingIndex = null;
                await removeAssetFromFolder(id);
              }}
            >
              Sacar a galería
            </button>
            <button
              type="button"
              class="rounded-lg bg-white/15 px-3 py-1.5 text-sm font-medium hover:bg-white/25"
              onclick={() => (viewingIndex = null)}
            >
              ✕
            </button>
          </div>
        </div>

        <div class="relative flex flex-1 items-center justify-center overflow-hidden p-2 sm:p-4">
          {#if viewingIndex > 0}
            <button
              type="button"
              aria-label="Anterior"
              class="absolute left-3 z-10 rounded-full bg-black/60 px-3.5 py-2 text-xl text-white hover:bg-black/80"
              onclick={() => (viewingIndex = (viewingIndex ?? 1) - 1)}
            >
              ‹
            </button>
          {/if}

          {#if viewingAsset.type === 'VIDEO'}
            <!-- svelte-ignore a11y_media_has_caption -->
            <video
              src={secretVideoUrl(viewingAsset.id)}
              controls
              autoplay
              loop={videoLoop}
              class="max-h-[86vh] max-w-[94vw] rounded-lg"
            ></video>
          {:else}
            <img
              src={secretThumbUrl(viewingAsset.id, 'preview')}
              alt={viewingAsset.originalFileName}
              class="max-h-[86vh] max-w-[94vw] rounded-lg object-contain"
            />
          {/if}

          {#if viewingIndex < folderAssets.length - 1}
            <button
              type="button"
              aria-label="Siguiente"
              class="absolute right-3 z-10 rounded-full bg-black/60 px-3.5 py-2 text-xl text-white hover:bg-black/80"
              onclick={() => (viewingIndex = (viewingIndex ?? 0) + 1)}
            >
              ›
            </button>
          {/if}
        </div>
      </div>
    {/if}
  </div>
</UserPageLayout>

<svelte:window onkeydown={handleKeydown} />
