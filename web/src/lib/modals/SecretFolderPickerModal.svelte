<script lang="ts">
  import { Button, LoadingSpinner, Modal, ModalBody, ModalFooter } from '@immich/ui';
  import { mdiFolderLockOutline } from '@mdi/js';
  import { onMount } from 'svelte';

  interface SecretFolder {
    id: string;
    name: string;
    assetCount: number;
  }

  type Props = {
    assetIds: string[];
    onClose: (moved?: boolean) => void;
  };

  let { assetIds, onClose }: Props = $props();

  let folders = $state<SecretFolder[]>([]);
  let loading = $state(true);
  let submitting = $state(false);
  let error = $state<string | null>(null);

  // Quick create if user has no folders yet
  let creating = $state(false);
  let newName = $state('');
  let newPin = $state('');

  const loadFolders = async () => {
    loading = true;
    error = null;
    try {
      const res = await fetch('/api/secret-folders', { credentials: 'include' });
      if (!res.ok) throw new Error(`Error ${res.status}`);
      folders = (await res.json()) as SecretFolder[];
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudieron cargar las carpetas secretas.';
    } finally {
      loading = false;
    }
  };

  const sendToFolder = async (folder: SecretFolder) => {
    if (submitting) return;
    submitting = true;
    error = null;
    try {
      const res = await fetch(`/api/secret-folders/${folder.id}/assets`, {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ assetIds }),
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
      onClose(true);
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudieron mover los elementos.';
      submitting = false;
    }
  };

  const createAndSend = async () => {
    if (!newName.trim() || newPin.trim().length < 4) {
      error = 'Ingresa un nombre y un PIN de al menos 4 dígitos.';
      return;
    }
    submitting = true;
    error = null;
    try {
      const res = await fetch('/api/secret-folders', {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ name: newName.trim(), pin: newPin.trim() }),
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
      const created = (await res.json()) as SecretFolder;
      submitting = false;
      await sendToFolder(created);
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudo crear la carpeta secreta.';
      submitting = false;
    }
  };

  onMount(loadFolders);
</script>

<Modal icon={mdiFolderLockOutline} title="Enviar a carpeta secreta" size="small" onClose={() => onClose(false)}>
  <ModalBody>
    <p class="mb-3 text-sm text-gray-600 dark:text-gray-300">
      Selecciona la carpeta destino para {assetIds.length}
      {assetIds.length === 1 ? 'elemento' : 'elementos'}. Se ocultarán del feed, álbumes, reproducción aleatoria y TV.
    </p>

    {#if error}
      <div class="mb-3 rounded-lg bg-red-500/10 px-3 py-2 text-sm text-red-600 dark:text-red-400">
        {error}
      </div>
    {/if}

    {#if loading}
      <div class="flex justify-center py-6">
        <LoadingSpinner />
      </div>
    {:else if creating || folders.length === 0}
      <div class="flex flex-col gap-3">
        {#if folders.length === 0}
          <p class="text-xs text-gray-500 dark:text-gray-400">
            Aún no tienes carpetas secretas. Crea una ahora:
          </p>
        {/if}
        <input
          type="text"
          placeholder="Nombre de la carpeta"
          bind:value={newName}
          class="w-full rounded-lg border border-gray-300 bg-transparent px-3 py-2 text-sm dark:border-gray-700"
        />
        <input
          type="password"
          inputmode="numeric"
          placeholder="PIN (mínimo 4 dígitos)"
          bind:value={newPin}
          class="w-full rounded-lg border border-gray-300 bg-transparent px-3 py-2 text-sm dark:border-gray-700"
        />
        <div class="flex justify-end gap-2">
          {#if folders.length > 0}
            <Button size="small" color="secondary" variant="ghost" onclick={() => (creating = false)}>
              Volver
            </Button>
          {/if}
          <Button size="small" color="primary" disabled={submitting} onclick={createAndSend}>
            {submitting ? 'Guardando...' : 'Crear y enviar'}
          </Button>
        </div>
      </div>
    {:else}
      <div class="flex max-h-64 flex-col gap-2 overflow-y-auto">
        {#each folders as folder (folder.id)}
          <button
            type="button"
            disabled={submitting}
            onclick={() => sendToFolder(folder)}
            class="flex items-center justify-between rounded-xl border border-gray-200 px-3.5 py-2.5 text-left transition hover:border-indigo-500 hover:bg-indigo-500/10 disabled:opacity-50 dark:border-gray-700"
          >
            <span class="font-medium text-sm">{folder.name}</span>
            <span class="text-xs text-gray-500 dark:text-gray-400">{folder.assetCount} elementos</span>
          </button>
        {/each}
      </div>
    {/if}
  </ModalBody>

  <ModalFooter>
    <div class="flex w-full items-center justify-between">
      {#if !loading && folders.length > 0 && !creating}
        <Button size="small" color="secondary" variant="ghost" onclick={() => (creating = true)}>
          + Nueva carpeta
        </Button>
      {:else}
        <div></div>
      {/if}
      <Button size="small" color="secondary" onclick={() => onClose(false)}>Cancelar</Button>
    </div>
  </ModalFooter>
</Modal>
