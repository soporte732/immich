<script lang="ts">
  import ActionMenuItem from '#lib/components/ActionMenuItem.svelte';
  import UserPageLayout from '#lib/components/layouts/UserPageLayout.svelte';
  import MemoryCard from '#lib/components/memories/MemoryCard.svelte';
  import EmptyPlaceholder from '#lib/components/shared-components/EmptyPlaceholder.svelte';
  import ButtonContextMenu from '#lib/components/shared-components/context-menu/ButtonContextMenu.svelte';
  import AssetSelectControlBar from '#lib/components/timeline/AssetSelectControlBar.svelte';
  import Timeline from '#lib/components/timeline/Timeline.svelte';
  import ChangeDate from '#lib/components/timeline/actions/ChangeDateAction.svelte';
  import ChangeDescription from '#lib/components/timeline/actions/ChangeDescriptionAction.svelte';
  import ChangeLocation from '#lib/components/timeline/actions/ChangeLocationAction.svelte';
  import DeleteAssets from '#lib/components/timeline/actions/DeleteAssetsAction.svelte';
  import DownloadAction from '#lib/components/timeline/actions/DownloadAction.svelte';
  import FavoriteAction from '#lib/components/timeline/actions/FavoriteAction.svelte';
  import LinkLivePhotoAction from '#lib/components/timeline/actions/LinkLivePhotoAction.svelte';
  import SelectAllAssets from '#lib/components/timeline/actions/SelectAllAction.svelte';
  import SetVisibilityAction from '#lib/components/timeline/actions/SetVisibilityAction.svelte';
  import { AssetAction } from '#lib/constants.ts';
  import { assetMultiSelectManager } from '#lib/managers/asset-multi-select-manager.svelte.ts';
  import { assetViewerManager } from '#lib/managers/asset-viewer-manager.svelte.ts';
  import { authManager } from '#lib/managers/auth-manager.svelte.ts';
  import { memoryManager } from '#lib/managers/memory-manager.svelte.ts';
  import { TimelineManager } from '#lib/managers/timeline-manager/timeline-manager.svelte.ts';
  import { Route } from '#lib/route.ts';
  import { getAssetBulkActions } from '#lib/services/asset.service.ts';
  import { getStackBulkActions } from '#lib/services/stack.service.ts';
  import { getAssetMediaUrl, getPeopleThumbnailUrl, memoryLaneTitle } from '#lib/utils.ts';
  import { type OnLink, type OnUnlink } from '#lib/utils/actions.ts';
  import { openFileUploadDialog } from '#lib/utils/file-uploader.ts';
  import { getAltText } from '#lib/utils/thumbnail-util.ts';
  import { toTimelineAsset } from '#lib/utils/timeline-util.ts';
  import { AssetVisibility, getAllPeople, type PersonResponseDto } from '@immich/sdk';
  import { ActionButton, CommandPaletteDefaultProvider, Icon, ImageCarousel } from '@immich/ui';
  import {
    mdiAccountGroupOutline,
    mdiArrowLeft,
    mdiCalendarMonthOutline,
    mdiDotsVertical,
    mdiHeart,
  } from '@mdi/js';
  import { DateTime } from 'luxon';
  import { onMount } from 'svelte';
  import { t } from 'svelte-i18n';

  const FEED_GROUP_STORAGE_KEY = 'immich_feed_group_mode_v1';

  let timelineManager = $state<TimelineManager>() as TimelineManager;
  let groupMode = $state<'date' | 'person'>('date');
  let people = $state<PersonResponseDto[]>([]);
  let peopleLoading = $state(false);
  let peopleLoaded = $state(false);
  let peoplePage = $state(1);
  let peopleHasNextPage = $state(false);
  let peopleError = $state<string | null>(null);
  let peopleSearch = $state('');
  let onlyNamedPeople = $state(false);
  let selectedPerson = $state<PersonResponseDto | null>(null);

  const options = $derived(
    groupMode === 'person' && selectedPerson
      ? {
          visibility: AssetVisibility.Timeline,
          withStacked: true,
          withPartners: true,
          personId: selectedPerson.id,
        }
      : { visibility: AssetVisibility.Timeline, withStacked: true, withPartners: true },
  );

  const filteredPeople = $derived.by(() => {
    const q = peopleSearch.trim().toLowerCase();
    return people.filter((p) => {
      if (onlyNamedPeople && !p.name?.trim()) return false;
      if (!q) return true;
      return (p.name || '').toLowerCase().includes(q);
    });
  });

  async function loadPeople(reset = false) {
    if (peopleLoading) return;
    peopleLoading = true;
    peopleError = null;
    const targetPage = reset ? 1 : peoplePage;
    try {
      const res = await getAllPeople({ page: targetPage, size: 100, withHidden: false });
      people = reset ? res.people : [...people, ...res.people];
      peopleHasNextPage = res.hasNextPage;
      peoplePage = targetPage + 1;
      peopleLoaded = true;
    } catch (error) {
      peopleError = error instanceof Error ? error.message : 'No se pudieron cargar las personas.';
    } finally {
      peopleLoading = false;
    }
  }

  function setGroupMode(mode: 'date' | 'person') {
    if (groupMode === mode) return;
    assetMultiSelectManager.clear();
    groupMode = mode;
    if (mode === 'date') {
      selectedPerson = null;
    } else if (!peopleLoaded) {
      void loadPeople(true);
    }
    try {
      localStorage.setItem(FEED_GROUP_STORAGE_KEY, mode);
    } catch {
      // ignore storage errors
    }
  }

  function selectPerson(person: PersonResponseDto | null) {
    assetMultiSelectManager.clear();
    selectedPerson = person;
  }

  onMount(() => {
    try {
      const saved = localStorage.getItem(FEED_GROUP_STORAGE_KEY);
      if (saved === 'person') {
        groupMode = 'person';
        void loadPeople(true);
      }
    } catch {
      // ignore storage errors
    }
  });

  let selectedAssets = $derived(assetMultiSelectManager.assets);
  let isLinkActionAvailable = $derived.by(() => {
    const isLivePhoto = selectedAssets.length === 1 && !!selectedAssets[0].livePhotoVideoId;
    const isLivePhotoCandidate =
      selectedAssets.length === 2 &&
      selectedAssets.some((asset) => asset.isImage) &&
      selectedAssets.some((asset) => asset.isVideo);

    return assetMultiSelectManager.isAllUserOwned && (isLivePhoto || isLivePhotoCandidate);
  });

  const handleEscape = () => {
    if (assetViewerManager.isViewing) {
      return;
    }
    if (assetMultiSelectManager.selectionActive) {
      assetMultiSelectManager.clear();
      return;
    }
    if (groupMode === 'person' && selectedPerson) {
      selectedPerson = null;
      return;
    }
  };

  const handleLink: OnLink = ({ still, motion }) => {
    timelineManager.removeAssets([motion.id]);
    timelineManager.upsertAssets([still]);
  };

  const handleUnlink: OnUnlink = ({ still, motion }) => {
    timelineManager.upsertAssets([motion]);
    timelineManager.upsertAssets([still]);
  };

  const handleSetVisibility = (assetIds: string[]) => {
    timelineManager.removeAssets(assetIds);
    assetMultiSelectManager.clear();
  };

  const items = $derived(
    memoryManager.memories.map((memory) => ({
      id: memory.id,
      title: $memoryLaneTitle(memory),
      href: Route.viewMemory({ id: memory.id, assetId: memory.assets[0].id }),
      alt: $t('memory_lane_title', { values: { title: $getAltText(toTimelineAsset(memory.assets[0])) } }),
      src: getAssetMediaUrl({ id: memory.assets[0].id }),
      type: memory.type,
    })),
  );

  memoryManager.setFilters({ $for: DateTime.now().toISODate() });
</script>

<UserPageLayout
  hideNavbar={assetMultiSelectManager.selectionActive}
  scrollbar={groupMode === 'person' && !selectedPerson}
>
  {#if groupMode === 'person' && !selectedPerson}
    <div class="mx-auto max-w-7xl px-4 pb-10 pt-3 sm:px-6">
      <div class="mb-5 flex flex-wrap items-center justify-between gap-3">
        <div class="inline-flex rounded-xl border border-gray-500/30 bg-gray-500/10 p-1 text-xs font-semibold">
          <button
            type="button"
            class="inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 transition hover:bg-gray-500/15"
            onclick={() => setGroupMode('date')}
          >
            <Icon path={mdiCalendarMonthOutline} size="16" />
            <span>Por fecha</span>
          </button>
          <button
            type="button"
            class="inline-flex items-center gap-1.5 rounded-lg bg-immich-primary px-3 py-1.5 text-white shadow-sm"
            onclick={() => setGroupMode('person')}
          >
            <Icon path={mdiAccountGroupOutline} size="16" />
            <span>Por persona</span>
          </button>
        </div>

        <div class="flex flex-wrap items-center gap-3">
          <input
            type="search"
            bind:value={peopleSearch}
            placeholder="Buscar persona..."
            class="w-48 rounded-xl border border-gray-500/30 bg-gray-500/10 px-3 py-1.5 text-sm outline-none focus:border-immich-primary sm:w-60"
          />
          <label class="flex cursor-pointer items-center gap-2 text-xs opacity-85">
            <input type="checkbox" bind:checked={onlyNamedPeople} />
            <span>Solo con nombre</span>
          </label>
        </div>
      </div>

      {#if peopleError}
        <div class="mb-4 rounded-xl border border-red-500/40 bg-red-500/10 px-4 py-3 text-sm text-red-400">
          {peopleError}
        </div>
      {/if}

      {#if peopleLoading && people.length === 0}
        <div class="py-16 text-center text-sm opacity-70">Cargando personas...</div>
      {:else if filteredPeople.length === 0}
        <div class="py-16 text-center text-sm opacity-70">
          {people.length === 0
            ? 'No se han detectado personas todavía en tu biblioteca.'
            : 'No hay personas que coincidan con el filtro.'}
        </div>
      {:else}
        <div class="grid grid-cols-2 gap-4 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-6 xl:grid-cols-7">
          {#each filteredPeople as person (person.id)}
            <button
              type="button"
              onclick={() => selectPerson(person)}
              class="group flex flex-col items-center rounded-2xl border border-gray-500/20 bg-gray-500/5 p-3 text-center transition hover:border-immich-primary/60 hover:bg-gray-500/10"
            >
              <div class="relative aspect-square w-full overflow-hidden rounded-xl bg-gray-500/20">
                <img
                  src={getPeopleThumbnailUrl(person)}
                  alt={person.name || 'Sin nombre'}
                  loading="lazy"
                  class="h-full w-full object-cover transition duration-200 group-hover:scale-105"
                />
                {#if person.isFavorite}
                  <span
                    class="absolute right-1.5 top-1.5 rounded-full bg-black/55 p-1 text-red-400"
                    title="Favorito"
                  >
                    <Icon path={mdiHeart} size="14" />
                  </span>
                {/if}
              </div>
              <span class="mt-2 w-full truncate text-sm font-medium">
                {person.name?.trim() || 'Sin nombre'}
              </span>
            </button>
          {/each}
        </div>

        {#if peopleHasNextPage}
          <div class="mt-6 text-center">
            <button
              type="button"
              disabled={peopleLoading}
              onclick={() => loadPeople(false)}
              class="rounded-xl border border-gray-500/35 bg-gray-500/10 px-5 py-2 text-sm font-semibold hover:bg-gray-500/20 disabled:opacity-50"
            >
              {peopleLoading ? 'Cargando...' : 'Cargar más personas'}
            </button>
          </div>
        {/if}
      {/if}
    </div>
  {:else}
    {#key selectedPerson?.id ?? 'all'}
      <Timeline
        enableRouting={groupMode === 'date'}
        bind:timelineManager
        {options}
        person={selectedPerson ?? undefined}
        assetInteraction={assetMultiSelectManager}
        removeAction={AssetAction.ARCHIVE}
        onEscape={handleEscape}
        withStacked
      >
        <div class="mb-3 flex flex-wrap items-center justify-between gap-2 px-2 pt-2">
          <div class="inline-flex rounded-xl border border-gray-500/30 bg-gray-500/10 p-1 text-xs font-semibold">
            <button
              type="button"
              class="inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 transition {groupMode === 'date'
                ? 'bg-immich-primary text-white shadow-sm'
                : 'hover:bg-gray-500/15'}"
              onclick={() => setGroupMode('date')}
            >
              <Icon path={mdiCalendarMonthOutline} size="16" />
              <span>Por fecha</span>
            </button>
            <button
              type="button"
              class="inline-flex items-center gap-1.5 rounded-lg px-3 py-1.5 transition {groupMode === 'person'
                ? 'bg-immich-primary text-white shadow-sm'
                : 'hover:bg-gray-500/15'}"
              onclick={() => setGroupMode('person')}
            >
              <Icon path={mdiAccountGroupOutline} size="16" />
              <span>Por persona</span>
            </button>
          </div>

          {#if groupMode === 'person' && selectedPerson}
            <div class="flex flex-wrap items-center gap-2">
              <button
                type="button"
                onclick={() => selectPerson(null)}
                class="inline-flex items-center gap-1.5 rounded-xl border border-gray-500/30 bg-gray-500/10 px-3 py-1.5 text-xs font-semibold hover:bg-gray-500/20"
              >
                <Icon path={mdiArrowLeft} size="16" />
                <span>Todas las personas</span>
              </button>
              <div class="inline-flex items-center gap-2 rounded-xl border border-immich-primary/40 bg-immich-primary/10 px-3 py-1">
                <img
                  src={getPeopleThumbnailUrl(selectedPerson)}
                  alt={selectedPerson.name || 'Sin nombre'}
                  class="h-6 w-6 rounded-full object-cover"
                />
                <span class="text-xs font-semibold">{selectedPerson.name?.trim() || 'Sin nombre'}</span>
              </div>
            </div>
          {/if}
        </div>

        {#if groupMode === 'person' && selectedPerson && people.length > 1}
          <div class="mb-3 flex gap-2 overflow-x-auto px-2 pb-1">
            {#each people.slice(0, 30) as p (p.id)}
              <button
                type="button"
                onclick={() => selectPerson(p)}
                class="inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs transition {selectedPerson?.id ===
                p.id
                  ? 'border-immich-primary bg-immich-primary/20 font-semibold'
                  : 'border-gray-500/25 bg-gray-500/10 hover:bg-gray-500/20'}"
              >
                <img
                  src={getPeopleThumbnailUrl(p)}
                  alt={p.name || 'Sin nombre'}
                  class="h-5 w-5 rounded-full object-cover"
                />
                <span class="max-w-28 truncate">{p.name?.trim() || 'Sin nombre'}</span>
              </button>
            {/each}
          </div>
        {/if}

        {#if groupMode === 'date' && authManager.preferences.memories.enabled}
          <ImageCarousel {items}>
            {#snippet child(item)}
              <MemoryCard {item} />
            {/snippet}
          </ImageCarousel>
        {/if}
        {#snippet empty()}
          <EmptyPlaceholder text={$t('no_assets_message')} onClick={() => openFileUploadDialog()} class="mx-auto mt-10" />
        {/snippet}
      </Timeline>
    {/key}
  {/if}
</UserPageLayout>

{#if assetMultiSelectManager.selectionActive}
  <AssetSelectControlBar>
    {const Actions = $derived(getAssetBulkActions($t))}
    {const StackActions = $derived(getStackBulkActions($t))}
    <CommandPaletteDefaultProvider name={$t('assets')} actions={Object.values(Actions)} />

    <ActionButton action={Actions.CreateSharedLink} />
    <SelectAllAssets {timelineManager} assetInteraction={assetMultiSelectManager} />
    <ActionButton action={Actions.AddToAlbum} />

    {#if assetMultiSelectManager.isAllUserOwned}
      <FavoriteAction
        removeFavorite={assetMultiSelectManager.isAllFavorite}
        onFavorite={(ids, isFavorite) => timelineManager.update(ids, (asset) => (asset.isFavorite = isFavorite))}
      />

      <ButtonContextMenu icon={mdiDotsVertical} title={$t('menu')}>
        <DownloadAction menuItem />
        <ActionMenuItem action={StackActions.Stack} />
        <ActionMenuItem action={StackActions.Unstack} />
        {#if isLinkActionAvailable}
          <LinkLivePhotoAction
            menuItem
            unlink={assetMultiSelectManager.assets.length === 1}
            onLink={handleLink}
            onUnlink={handleUnlink}
          />
        {/if}
        <ChangeDate menuItem />
        <ChangeDescription menuItem />
        <ChangeLocation menuItem />
        <ActionMenuItem action={Actions.Archive} />
        <ActionMenuItem action={Actions.Unarchive} />
        <ActionMenuItem action={Actions.Tag} />
        <DeleteAssets
          menuItem
          onAssetDelete={(assetIds) => timelineManager.removeAssets(assetIds)}
          onUndoDelete={(assets) => timelineManager.upsertAssets(assets)}
        />
        <SetVisibilityAction menuItem onVisibilitySet={handleSetVisibility} />
        <hr />
        <ActionMenuItem action={Actions.RegenerateThumbnailJob} />
        <ActionMenuItem action={Actions.RefreshMetadataJob} />
        <ActionMenuItem action={Actions.TranscodeVideoJob} />
      </ButtonContextMenu>
    {:else}
      <DownloadAction />
    {/if}
  </AssetSelectControlBar>
{/if}
