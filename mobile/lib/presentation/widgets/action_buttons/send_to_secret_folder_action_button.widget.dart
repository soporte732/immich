import 'dart:async';
import 'dart:convert';

import 'package:drift/drift.dart' as drift;
import 'package:flutter/material.dart';
import 'package:fluttertoast/fluttertoast.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:http/http.dart' as http;
import 'package:immich_mobile/constants/enums.dart';
import 'package:immich_mobile/domain/models/asset/base_asset.model.dart';
import 'package:immich_mobile/domain/models/events.model.dart';
import 'package:immich_mobile/domain/models/store.model.dart';
import 'package:immich_mobile/domain/utils/event_stream.dart';
import 'package:immich_mobile/entities/store.entity.dart';
import 'package:immich_mobile/infrastructure/entities/remote_asset.entity.drift.dart';
import 'package:immich_mobile/presentation/widgets/action_buttons/base_action_button.widget.dart';
import 'package:immich_mobile/providers/asset_viewer/asset_viewer.provider.dart';
import 'package:immich_mobile/providers/background_sync.provider.dart';
import 'package:immich_mobile/providers/infrastructure/db.provider.dart';
import 'package:immich_mobile/providers/timeline/multiselect.provider.dart';
import 'package:immich_mobile/providers/user.provider.dart';
import 'package:immich_mobile/widgets/common/immich_toast.dart';

class _PickerSecretFolder {
  const _PickerSecretFolder({
    required this.id,
    required this.name,
    required this.assetCount,
  });

  final String id;
  final String name;
  final int assetCount;

  factory _PickerSecretFolder.fromJson(Map<String, dynamic> json) {
    return _PickerSecretFolder(
      id: (json['id'] as String?) ?? '',
      name: (json['name'] as String?) ?? '',
      assetCount: (json['assetCount'] as num?)?.toInt() ?? 0,
    );
  }
}

List<String> _resolveOwnedRemoteIds(WidgetRef ref, ActionSource source) {
  final userId = ref.read(currentUserProvider)?.id;
  if (source == ActionSource.viewer) {
    final current = ref.read(assetViewerProvider).currentAsset;
    if (current is RemoteAsset && (userId == null || current.ownerId == userId)) {
      return [current.id];
    }
    return const [];
  }

  final selected = ref.read(multiSelectProvider).selectedAssets;
  return selected
      .whereType<RemoteAsset>()
      .where((a) => userId == null || a.ownerId == userId)
      .map((a) => a.id)
      .toList(growable: false);
}

Future<void> performSendToSecretFolderAction(
  BuildContext context,
  WidgetRef ref, {
  required ActionSource source,
}) async {
  if (!context.mounted) return;

  final assetIds = _resolveOwnedRemoteIds(ref, source);
  if (assetIds.isEmpty) {
    ImmichToast.show(
      context: context,
      msg: 'Solo se pueden enviar elementos respaldados en el servidor.',
      gravity: ToastGravity.BOTTOM,
      toastType: ToastType.info,
    );
    return;
  }

  final endpoint = (Store.tryGet(StoreKey.serverEndpoint) ?? '').replaceAll(RegExp(r'/+$'), '');
  final token = Store.tryGet(StoreKey.accessToken) ?? '';
  if (endpoint.isEmpty || token.isEmpty) {
    ImmichToast.show(
      context: context,
      msg: 'No hay sesión activa con el servidor.',
      gravity: ToastGravity.BOTTOM,
      toastType: ToastType.error,
    );
    return;
  }

  final headers = <String, String>{
    'Content-Type': 'application/json',
    'Accept': 'application/json',
    'Authorization': 'Bearer $token',
  };

  List<_PickerSecretFolder> folders;
  try {
    final res = await http.get(Uri.parse('$endpoint/secret-folders'), headers: headers).timeout(const Duration(seconds: 12));
    if (res.statusCode != 200) {
      throw Exception('Error ${res.statusCode}');
    }
    final rawList = jsonDecode(res.body) as List<dynamic>;
    folders = rawList.map((e) => _PickerSecretFolder.fromJson(e as Map<String, dynamic>)).toList();
  } catch (e) {
    if (context.mounted) {
      ImmichToast.show(
        context: context,
        msg: 'No se pudieron cargar las carpetas secretas.',
        gravity: ToastGravity.BOTTOM,
        toastType: ToastType.error,
      );
    }
    return;
  }

  if (!context.mounted) return;

  final chosenFolder = await showDialog<_PickerSecretFolder>(
    context: context,
    builder: (dialogCtx) {
      var creating = folders.isEmpty;
      var submitting = false;
      String? errorText;
      final nameCtrl = TextEditingController();
      final pinCtrl = TextEditingController();

      return StatefulBuilder(
        builder: (ctx, setDialogState) => AlertDialog(
          title: const Text('Enviar a carpeta secreta'),
          content: SizedBox(
            width: double.maxFinite,
            child: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'Se moverán ${assetIds.length} ${assetIds.length == 1 ? 'elemento' : 'elementos'} y se ocultarán del feed, álbumes y TV.',
                    style: const TextStyle(fontSize: 13),
                  ),
                  const SizedBox(height: 12),
                  if (errorText != null) ...[
                    Text(errorText!, style: const TextStyle(color: Colors.red, fontSize: 12)),
                    const SizedBox(height: 8),
                  ],
                  if (creating) ...[
                    TextField(
                      controller: nameCtrl,
                      decoration: const InputDecoration(labelText: 'Nombre de la carpeta'),
                    ),
                    const SizedBox(height: 8),
                    TextField(
                      controller: pinCtrl,
                      obscureText: true,
                      keyboardType: TextInputType.number,
                      decoration: const InputDecoration(labelText: 'PIN (mínimo 4 dígitos)'),
                    ),
                  ] else ...[
                    for (final folder in folders)
                      ListTile(
                        contentPadding: EdgeInsets.zero,
                        leading: const Icon(Icons.folder_special_outlined),
                        title: Text(folder.name),
                        subtitle: Text('${folder.assetCount} elementos'),
                        onTap: submitting ? null : () => Navigator.of(ctx).pop(folder),
                      ),
                  ],
                ],
              ),
            ),
          ),
          actions: [
            if (!creating)
              TextButton(
                onPressed: submitting ? null : () => setDialogState(() => creating = true),
                child: const Text('+ Nueva carpeta'),
              )
            else if (folders.isNotEmpty)
              TextButton(
                onPressed: submitting ? null : () => setDialogState(() => creating = false),
                child: const Text('Volver'),
              ),
            TextButton(
              onPressed: submitting ? null : () => Navigator.of(ctx).pop(),
              child: const Text('Cancelar'),
            ),
            if (creating)
              FilledButton(
                onPressed: submitting
                    ? null
                    : () async {
                        final name = nameCtrl.text.trim();
                        final pin = pinCtrl.text.trim();
                        if (name.isEmpty || pin.length < 4) {
                          setDialogState(() => errorText = 'Ingresa un nombre y un PIN de al menos 4 dígitos.');
                          return;
                        }
                        setDialogState(() {
                          submitting = true;
                          errorText = null;
                        });
                        try {
                          final createRes = await http
                              .post(
                                Uri.parse('$endpoint/secret-folders'),
                                headers: headers,
                                body: jsonEncode({'name': name, 'pin': pin}),
                              )
                              .timeout(const Duration(seconds: 12));
                          if (createRes.statusCode < 200 || createRes.statusCode >= 300) {
                            throw Exception('Error ${createRes.statusCode}');
                          }
                          final created = _PickerSecretFolder.fromJson(
                            jsonDecode(createRes.body) as Map<String, dynamic>,
                          );
                          if (ctx.mounted) {
                            Navigator.of(ctx).pop(created);
                          }
                        } catch (e) {
                          setDialogState(() {
                            submitting = false;
                            errorText = 'No se pudo crear la carpeta secreta.';
                          });
                        }
                      },
                child: Text(submitting ? 'Creando...' : 'Crear y enviar'),
              ),
          ],
        ),
      );
    },
  );

  if (chosenFolder == null || !context.mounted) return;

  try {
    final res = await http
        .post(
          Uri.parse('$endpoint/secret-folders/${chosenFolder.id}/assets'),
          headers: headers,
          body: jsonEncode({'assetIds': assetIds}),
        )
        .timeout(const Duration(seconds: 15));

    if (res.statusCode < 200 || res.statusCode >= 300) {
      throw Exception('HTTP ${res.statusCode}');
    }

    // Update local Drift DB immediately so the assets vanish from feed & albums at once
    final db = ref.read(driftProvider);
    await (db.remoteAssetEntity.update()..where((r) => r.id.isIn(assetIds))).write(
      const RemoteAssetEntityCompanion(visibility: drift.Value(AssetVisibility.locked)),
    );
    await db.remoteAlbumAssetEntity.deleteWhere((r) => r.assetId.isIn(assetIds));

    if (source == ActionSource.viewer) {
      EventStream.shared.emit(const ViewerReloadAssetEvent());
    }
    ref.read(multiSelectProvider.notifier).reset();
    unawaited(ref.read(backgroundSyncProvider).syncRemote());

    if (context.mounted) {
      ImmichToast.show(
        context: context,
        msg: 'Enviados a "${chosenFolder.name}" (${assetIds.length})',
        gravity: ToastGravity.BOTTOM,
        toastType: ToastType.success,
      );
    }
  } catch (e) {
    if (context.mounted) {
      ImmichToast.show(
        context: context,
        msg: 'No se pudieron enviar a la carpeta secreta.',
        gravity: ToastGravity.BOTTOM,
        toastType: ToastType.error,
      );
    }
  }
}

class SendToSecretFolderActionButton extends ConsumerWidget {
  final ActionSource source;
  final bool iconOnly;
  final bool menuItem;

  const SendToSecretFolderActionButton({
    super.key,
    required this.source,
    this.iconOnly = false,
    this.menuItem = false,
  });

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return BaseActionButton(
      maxWidth: 115.0,
      iconData: Icons.folder_special_outlined,
      label: 'Carpeta secreta',
      iconOnly: iconOnly,
      menuItem: menuItem,
      onPressed: () => performSendToSecretFolderAction(context, ref, source: source),
    );
  }
}
