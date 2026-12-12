<script lang="ts">
  import UserPageLayout from '#lib/components/layouts/UserPageLayout.svelte';
  import { onMount } from 'svelte';

  interface ForkUpdateStatus {
    repo: string;
    currentVersion: string;
    latestVersion: string | null;
    updateAvailable: boolean;
    releaseName: string | null;
    releaseNotes: string | null;
    releaseUrl: string | null;
    publishedAt: string | null;
    downloadUrl: string | null;
    autoUpdateConfigured: boolean;
    lastLog: string | null;
    error?: string;
  }

  let status = $state<ForkUpdateStatus | null>(null);
  let loading = $state(true);
  let error = $state<string | null>(null);
  let updating = $state(false);
  let updatePhase = $state('');

  async function loadStatus() {
    loading = true;
    error = null;
    try {
      const res = await fetch('/api/fork-updater/status', { credentials: 'include' });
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
      status = (await res.json()) as ForkUpdateStatus;
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudo consultar el estado de actualizaciones.';
    } finally {
      loading = false;
    }
  }

  async function waitForServerRestart(previousVersion: string) {
    updatePhase = 'Descargando e instalando nueva versión en el servidor...';
    await new Promise((r) => setTimeout(r, 4000));

    for (let attempt = 1; attempt <= 45; attempt++) {
      updatePhase = `Esperando a que Immich reinicie (${attempt * 2}s)...`;
      try {
        const ping = await fetch('/api/server/ping', { cache: 'no-store' });
        if (ping.ok) {
          const stRes = await fetch('/api/fork-updater/status', { credentials: 'include', cache: 'no-store' });
          if (stRes.ok) {
            const nextStatus = (await stRes.json()) as ForkUpdateStatus;
            status = nextStatus;
            if (nextStatus.currentVersion !== previousVersion || attempt >= 10) {
              updatePhase = '¡Actualización completada! Recargando...';
              setTimeout(() => window.location.reload(), 1200);
              return;
            }
          }
        }
      } catch {
        // Expected while immich-web.service restarts
      }
      await new Promise((r) => setTimeout(r, 2000));
    }

    updating = false;
    updatePhase = '';
    await loadStatus();
  }

  async function runUpdate() {
    if (!status || updating) return;
    const target = status.latestVersion ?? '';
    if (
      !confirm(
        `¿Actualizar este servidor de ${status.currentVersion} a ${target}?\n\nImmich se reiniciará por unos 15 segundos. Si algo falla, volverá automáticamente a la versión anterior.`,
      )
    ) {
      return;
    }

    updating = true;
    error = null;
    updatePhase = 'Iniciando servicio de actualización...';
    const previousVersion = status.currentVersion;

    try {
      const res = await fetch('/api/fork-updater/apply', {
        method: 'POST',
        credentials: 'include',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ tag: target || undefined }),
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

      await waitForServerRestart(previousVersion);
    } catch (e) {
      error = e instanceof Error ? e.message : 'No se pudo iniciar la actualización.';
      updating = false;
      updatePhase = '';
    }
  }

  onMount(() => {
    void loadStatus();
  });
</script>

<UserPageLayout title="Actualizaciones del servidor">
  <div class="mx-auto max-w-3xl p-4 sm:p-6">
    <div class="mb-6 flex flex-wrap items-center justify-between gap-3">
      <div>
        <h1 class="text-2xl font-bold">Actualizaciones del Fork</h1>
        <p class="mt-1 text-sm opacity-75">
          Comprueba cambios publicados en GitHub y actualiza este contenedor CT con un clic (con rollback automático).
        </p>
      </div>
      <button
        type="button"
        disabled={loading || updating}
        onclick={loadStatus}
        class="rounded-xl border border-gray-500/40 px-4 py-2 text-sm font-medium hover:bg-gray-500/15 disabled:opacity-50"
      >
        {loading ? 'Consultando...' : 'Buscar actualizaciones'}
      </button>
    </div>

    {#if error}
      <div class="mb-4 rounded-xl border border-red-500/40 bg-red-500/10 px-4 py-3 text-sm text-red-400">
        {error}
      </div>
    {/if}

    {#if loading && !status}
      <div class="rounded-xl border border-gray-500/25 p-8 text-center text-sm opacity-70">
        Consultando GitHub Releases...
      </div>
    {:else if status}
      <div class="mb-6 rounded-2xl border border-gray-500/25 bg-gray-500/10 p-5">
        <div class="grid gap-4 sm:grid-cols-2">
          <div>
            <div class="text-xs uppercase opacity-65">Versión instalada</div>
            <div class="mt-1 font-mono text-lg font-bold">{status.currentVersion}</div>
          </div>
          <div>
            <div class="text-xs uppercase opacity-65">Última versión en GitHub</div>
            <div class="mt-1 font-mono text-lg font-bold">
              {status.latestVersion ?? 'No disponible'}
            </div>
          </div>
        </div>

        <div class="mt-4 flex flex-wrap items-center gap-3">
          {#if status.updateAvailable}
            <span class="rounded-full bg-amber-500/20 px-3 py-1 text-xs font-semibold text-amber-400">
              Nueva versión disponible
            </span>
          {:else if !status.error}
            <span class="rounded-full bg-green-500/20 px-3 py-1 text-xs font-semibold text-green-400">
              Actualizado al día
            </span>
          {/if}

          {#if status.releaseUrl}
            <a
              href={status.releaseUrl}
              target="_blank"
              rel="noreferrer"
              class="text-xs text-immich-primary underline"
            >
              Ver release en GitHub →
            </a>
          {/if}
        </div>

        {#if status.error}
          <p class="mt-3 text-xs text-amber-400">Aviso GitHub: {status.error}</p>
        {/if}

        <div class="mt-5 flex flex-wrap items-center gap-3">
          <button
            type="button"
            disabled={updating || !status.latestVersion || !status.autoUpdateConfigured}
            onclick={runUpdate}
            class="rounded-xl bg-immich-primary px-5 py-2.5 text-sm font-semibold text-white hover:opacity-90 disabled:opacity-45"
          >
            {#if updating}
              Actualizando...
            {:else if status.updateAvailable}
              Actualizar ahora a {status.latestVersion}
            {:else}
              Reinstalar {status.latestVersion ?? 'última versión'}
            {/if}
          </button>
        </div>

        {#if updating && updatePhase}
          <div class="mt-4 rounded-xl border border-indigo-500/30 bg-indigo-500/10 px-4 py-3 text-sm text-indigo-300">
            {updatePhase}
          </div>
        {/if}
      </div>

      {#if !status.autoUpdateConfigured}
        <div class="mb-6 rounded-xl border border-amber-500/40 bg-amber-500/10 p-4 text-sm">
          <p class="font-semibold text-amber-300">Activación inicial requerida en este CT (una sola vez)</p>
          <p class="mt-1 opacity-85">
            Para habilitar el botón «Actualizar ahora» en este contenedor, ejecuta una sola vez dentro del CT:
          </p>
          <pre class="mt-2 overflow-x-auto rounded-lg bg-black/40 p-3 font-mono text-xs text-white">curl -fsSL https://github.com/{status.repo}/releases/latest/download/setup-auto-updater.sh | bash</pre>
        </div>
      {/if}

      {#if status.lastLog}
        <div class="rounded-xl border border-gray-500/25 bg-black/20 p-4">
          <div class="mb-2 text-xs font-semibold uppercase tracking-wide opacity-70">Último registro de actualización</div>
          <pre class="max-h-60 overflow-auto font-mono text-xs leading-5 opacity-85">{status.lastLog}</pre>
        </div>
      {/if}
    {/if}
  </div>
</UserPageLayout>
