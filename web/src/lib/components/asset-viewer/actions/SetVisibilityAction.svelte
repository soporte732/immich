<script lang="ts">
  import MenuOption from '#lib/components/shared-components/context-menu/MenuOption.svelte';
  import { AssetAction } from '#lib/constants.ts';
  import type { TimelineAsset } from '#lib/managers/timeline-manager/types.ts';
  import SecretFolderPickerModal from '#lib/modals/SecretFolderPickerModal.svelte';
  import { handleError } from '#lib/utils/handle-error.ts';
  import { AssetVisibility, updateAssets } from '@immich/sdk';
  import { modalManager } from '@immich/ui';
  import { mdiFolderLockOutline, mdiLockOpenVariantOutline, mdiLockOutline } from '@mdi/js';
  import { t } from 'svelte-i18n';
  import type { OnAction, PreAction } from './action';

  interface Props {
    asset: TimelineAsset;
    onAction: OnAction;
    preAction: PreAction;
  }

  let { asset, onAction, preAction }: Props = $props();
  const isLocked = asset.visibility === AssetVisibility.Locked;

  const toggleLockedVisibility = async () => {
    const isConfirmed = await modalManager.showDialog({
      title: isLocked ? $t('remove_from_locked_folder') : $t('move_to_locked_folder'),
      prompt: isLocked ? $t('remove_from_locked_folder_confirmation') : $t('move_to_locked_folder_confirmation'),
      confirmText: $t('move'),
      confirmColor: isLocked ? 'danger' : 'primary',
      icon: isLocked ? mdiLockOpenVariantOutline : mdiLockOutline,
    });

    if (!isConfirmed) {
      return;
    }

    try {
      preAction({
        type: isLocked ? AssetAction.SET_VISIBILITY_TIMELINE : AssetAction.SET_VISIBILITY_LOCKED,
        asset,
      });

      await updateAssets({
        assetBulkUpdateDto: {
          ids: [asset.id],
          visibility: isLocked ? AssetVisibility.Timeline : AssetVisibility.Locked,
        },
      });

      onAction({
        type: isLocked ? AssetAction.SET_VISIBILITY_TIMELINE : AssetAction.SET_VISIBILITY_LOCKED,
        asset,
      });
    } catch (error) {
      handleError(error, $t('errors.unable_to_save_settings'));
    }
  };
  const sendToSecretFolder = async () => {
    const moved = await modalManager.show(SecretFolderPickerModal, { assetIds: [asset.id] });
    if (moved) {
      preAction({ type: AssetAction.SET_VISIBILITY_LOCKED, asset });
      onAction({ type: AssetAction.SET_VISIBILITY_LOCKED, asset });
    }
  };
</script>

<MenuOption
  onClick={() => toggleLockedVisibility()}
  text={isLocked ? $t('move_off_locked_folder') : $t('move_to_locked_folder')}
  icon={isLocked ? mdiLockOpenVariantOutline : mdiLockOutline}
/>
{#if !isLocked}
  <MenuOption onClick={() => sendToSecretFolder()} text="Enviar a carpeta secreta" icon={mdiFolderLockOutline} />
{/if}
