<script lang="ts">
  import UserPageLayout from '$lib/components/layouts/UserPageLayout.svelte';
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
  let viewingAsset = $state<SecretAsset | null>(null);
  let videoLoop = $state(true);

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
    viewingAsset = null;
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
        <div class="grid grid-cols-2 gap-3 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5">
          {#each folderAssets as asset (asset.id)}
            <div class="group relative overflow-hidden rounded-xl border border-gray-500/30 bg-black/20">
              <button
                type="button"
                class="block aspect-square w-full overflow-hidden"
                onclick={() => (viewingAsset = asset)}
              >
                <img
                  src={`/api/assets/${asset.id}/thumbnail?size=thumbnail`}
                  alt={asset.originalFileName}
                  class="h-full w-full object-cover"
                  loading="lazy"
                />
              </button>
              {#if asset.type === 'VIDEO'}
                <span class="absolute top-2 left-2 rounded bg-black/75 px-1.5 py-0.5 text-[10px] font-semibold text-white">
                  VIDEO
                </span>
              {/if}
              <button
                type="button"
                class="w-full border-t border-gray-500/20 px-2 py-1.5 text-xs opacity-80 hover:bg-gray-500/20"
                onclick={() => removeAssetFromFolder(asset.id)}
              >
                Sacar a galería
              </button>
            </div>
          {/each}
        </div>
      {/if}
    {/if}

    {#if viewingAsset}
      <div class="fixed inset-0 z-50 flex flex-col items-center justify-center bg-black/90 p-4">
        <div class="mb-3 flex w-full max-w-5xl items-center justify-between text-white">
          <span class="truncate text-sm font-medium">{viewingAsset.originalFileName}</span>
          <div class="flex items-center gap-3">
            {#if viewingAsset.type === 'VIDEO'}
              <label class="flex cursor-pointer items-center gap-1.5 text-xs">
                <input type="checkbox" bind:checked={videoLoop} />
                Loop infinito
              </label>
            {/if}
            <button
              type="button"
              class="rounded-lg bg-white/15 px-3 py-1 text-sm hover:bg-white/25"
              onclick={() => (viewingAsset = null)}
            >
              Cerrar
            </button>
          </div>
        </div>

        {#if viewingAsset.type === 'VIDEO'}
          <!-- svelte-ignore a11y_media_has_caption -->
          <video
            src={`/api/assets/${viewingAsset.id}/video/playback`}
            controls
            autoplay
            loop={videoLoop}
            class="max-h-[82vh] max-w-full rounded-lg"
          ></video>
        {:else}
          <img
            src={`/api/assets/${viewingAsset.id}/thumbnail?size=preview`}
            alt={viewingAsset.originalFileName}
            class="max-h-[82vh] max-w-full rounded-lg object-contain"
          />
        {/if}
      </div>
    {/if}
  </div>
</UserPageLayout>
