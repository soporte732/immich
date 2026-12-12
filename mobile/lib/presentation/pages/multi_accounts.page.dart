import 'dart:async';

import 'package:auto_route/auto_route.dart';
import 'package:flutter/material.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:immich_mobile/domain/models/store.model.dart';
import 'package:immich_mobile/entities/store.entity.dart';
import 'package:immich_mobile/infrastructure/repositories/settings.repository.dart';
import 'package:immich_mobile/providers/api.provider.dart';
import 'package:immich_mobile/providers/auth.provider.dart';
import 'package:immich_mobile/providers/background_sync.provider.dart';
import 'package:immich_mobile/providers/backup/backup_album.provider.dart';
import 'package:immich_mobile/providers/backup/drift_backup.provider.dart';
import 'package:immich_mobile/providers/infrastructure/timeline.provider.dart';
import 'package:immich_mobile/providers/infrastructure/user.provider.dart';
import 'package:immich_mobile/providers/server_info.provider.dart';
import 'package:immich_mobile/providers/user.provider.dart';
import 'package:immich_mobile/providers/websocket.provider.dart';
import 'package:immich_mobile/routing/router.dart';
import 'package:immich_mobile/services/multi_account.service.dart';
import 'package:immich_mobile/utils/provider_utils.dart';
import 'package:logging/logging.dart';

class MultiAccountsPage extends ConsumerStatefulWidget {
  const MultiAccountsPage({super.key});

  @override
  ConsumerState<MultiAccountsPage> createState() => _MultiAccountsPageState();
}

class _MultiAccountsPageState extends ConsumerState<MultiAccountsPage> {
  bool _showingHidden = false;
  bool _switching = false;

  @override
  void initState() {
    super.initState();
    Future.microtask(() => ref.read(multiAccountProvider.notifier).loadAndSyncCurrentSession());
  }

  Future<bool> _verifyPinIfNeeded(SavedAccount account, {String? customTitle}) async {
    if (!account.hasPin) return true;
    final ctrl = TextEditingController();
    String? error;
    final verified = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDialogState) => AlertDialog(
          title: Text(customTitle ?? 'PIN de ${account.displayName}'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: ctrl,
                obscureText: true,
                autofocus: true,
                keyboardType: TextInputType.number,
                maxLength: 4,
                decoration: const InputDecoration(labelText: 'PIN de 4 dígitos'),
              ),
              if (error != null)
                Text(error!, style: const TextStyle(color: Colors.red, fontSize: 13)),
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Cancelar')),
            FilledButton(
              onPressed: () {
                if (ref.read(multiAccountProvider.notifier).verifyPin(account, ctrl.text.trim())) {
                  Navigator.pop(ctx, true);
                } else {
                  setDialogState(() => error = 'PIN incorrecto.');
                }
              },
              child: const Text('Confirmar'),
            ),
          ],
        ),
      ),
    );
    return verified == true;
  }

  Future<void> _handleSwitch(SavedAccount target) async {
    if (_switching) return;
    final okPin = await _verifyPinIfNeeded(target);
    if (!okPin || !mounted) return;

    setState(() => _switching = true);
    try {
      ref.read(websocketProvider.notifier).disconnect();
      await ref.read(multiAccountProvider.notifier).switchToAccount(target);

      // Invalidate ALL API, user, auth, backup & timeline providers so every widget binds to the new account
      ref.invalidate(apiServiceProvider);
      invalidateAllApiRepositoryProviders(ref);
      ref.invalidate(userServiceProvider);
      ref.invalidate(currentUserProvider);
      ref.invalidate(timelineUsersProvider);
      ref.invalidate(timelineServiceProvider);
      ref.invalidate(authProvider);
      ref.invalidate(serverInfoProvider);
      ref.invalidate(backgroundSyncProvider);
      ref.invalidate(driftBackupProvider);
      ref.invalidate(backupAlbumProvider);

      // Await saveAuthInfo right here (just like LoginForm) using the active (possibly refreshed) token
      final activeToken = Store.tryGet(StoreKey.accessToken) ?? target.accessToken;
      final saved = await ref.read(authProvider.notifier).saveAuthInfo(accessToken: activeToken);
      final authState = ref.read(authProvider);
      Logger('MultiAccount').info(
        'Post-switch saveAuthInfo=$saved, authState=${authState.name} (${authState.userEmail}, id=${authState.userId})',
      );

      ref.read(websocketProvider.notifier).connect();
      unawaited(ref.read(serverInfoProvider.notifier).getServerInfo());
      final backgroundManager = ref.read(backgroundSyncProvider);
      final backupNotifier = ref.read(driftBackupProvider.notifier);
      unawaited(
        Future.wait([
          backgroundManager.syncLocal(full: true),
          backgroundManager.syncRemote(),
        ]).then((_) async {
          await backgroundManager.hashAssets();
          final currentUser = Store.tryGet(StoreKey.currentUser);
          if (currentUser != null && SettingsRepository.instance.appConfig.backup.enabled) {
            unawaited(backupNotifier.startForegroundBackup(currentUser.id));
          }
        }),
      );

      if (mounted) {
        await context.router.root.replaceAll([const TabShellRoute()]);
      }
    } catch (e) {
      if (mounted) {
        await showDialog<void>(
          context: context,
          builder: (ctx) => AlertDialog(
            title: const Text('No se pudo cambiar de cuenta'),
            content: Text(e.toString().replaceFirst('Exception: ', '')),
            actions: [
              FilledButton(onPressed: () => Navigator.pop(ctx), child: const Text('Entendido')),
            ],
          ),
        );
      }
    } finally {
      if (mounted) setState(() => _switching = false);
    }
  }

  Future<void> _confirmSetBackupAccount(SavedAccount acc) async {
    if (acc.isBackupAccount) return;
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Cuenta de copia de seguridad'),
        content: Text(
          '¿Asignar "${acc.displayName}" (${acc.email}) como la cuenta encargada de la copia de seguridad?\n\n'
          'Solo esta cuenta podrá subir fotos y videos del dispositivo.',
        ),
        actions: [
          TextButton(onPressed: () => Navigator.of(ctx).pop(false), child: const Text('Cancelar')),
          FilledButton(onPressed: () => Navigator.of(ctx).pop(true), child: const Text('Asignar')),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    await ref.read(multiAccountProvider.notifier).setBackupAccount(acc);
    ref.invalidate(driftBackupProvider);
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Copia de seguridad asignada a "${acc.displayName}".')),
      );
    }
  }

  Future<void> _showConfigurePinDialog(SavedAccount account) async {
    if (account.hasPin) {
      final verified = await _verifyPinIfNeeded(account, customTitle: 'PIN actual de ${account.displayName}');
      if (!verified || !mounted) return;
    }
    final pinCtrl = TextEditingController();
    String? error;

    await showDialog<void>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDialogState) => AlertDialog(
          title: Text('PIN para ${account.displayName}'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: pinCtrl,
                obscureText: true,
                keyboardType: TextInputType.number,
                maxLength: 4,
                decoration: const InputDecoration(labelText: 'Nuevo PIN (4 dígitos)'),
              ),
              if (error != null)
                Text(error!, style: const TextStyle(color: Colors.red, fontSize: 13)),
            ],
          ),
          actions: [
            if (account.hasPin)
              TextButton(
                onPressed: () async {
                  await ref.read(multiAccountProvider.notifier).setAccountPin(account, null);
                  if (ctx.mounted) Navigator.pop(ctx);
                },
                child: const Text('Quitar PIN'),
              ),
            TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancelar')),
            FilledButton(
              onPressed: () async {
                final val = pinCtrl.text.trim();
                if (val.length != 4 || int.tryParse(val) == null) {
                  setDialogState(() => error = 'Debe ser de 4 dígitos numéricos.');
                  return;
                }
                await ref.read(multiAccountProvider.notifier).setAccountPin(account, val);
                if (ctx.mounted) Navigator.pop(ctx);
              },
              child: const Text('Guardar'),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _showAddAccountDialog(List<String> knownServers) async {
    final serverCtrl = TextEditingController(text: knownServers.isNotEmpty ? knownServers.first : 'http://');
    final labelCtrl = TextEditingController();
    final emailCtrl = TextEditingController();
    final passCtrl = TextEditingController();
    final pinCtrl = TextEditingController();
    var isHidden = false;
    var submitting = false;
    String? error;

    await showDialog<void>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDialogState) => AlertDialog(
          title: const Text('Agregar cuenta'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (knownServers.isNotEmpty) ...[
                  const Text('Servidores guardados:', style: TextStyle(fontSize: 12)),
                  const SizedBox(height: 6),
                  Wrap(
                    spacing: 6,
                    runSpacing: 6,
                    children: [
                      for (final url in knownServers)
                        ActionChip(
                          label: Text(url, style: const TextStyle(fontSize: 11)),
                          onPressed: () => serverCtrl.text = url,
                        ),
                    ],
                  ),
                  const SizedBox(height: 10),
                ],
                TextField(
                  controller: serverCtrl,
                  keyboardType: TextInputType.url,
                  decoration: const InputDecoration(
                    labelText: 'URL del servidor',
                    hintText: 'http://192.168.0.150:2283',
                  ),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: labelCtrl,
                  decoration: const InputDecoration(labelText: 'Nombre del perfil (opcional)'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: emailCtrl,
                  keyboardType: TextInputType.emailAddress,
                  decoration: const InputDecoration(labelText: 'Correo electrónico'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: passCtrl,
                  obscureText: true,
                  decoration: const InputDecoration(labelText: 'Contraseña'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: pinCtrl,
                  obscureText: true,
                  keyboardType: TextInputType.number,
                  maxLength: 4,
                  decoration: const InputDecoration(labelText: 'PIN del perfil (opcional, 4 dígitos)'),
                ),
                SwitchListTile(
                  contentPadding: EdgeInsets.zero,
                  title: const Text('No mostrar en inicio', style: TextStyle(fontSize: 14)),
                  value: isHidden,
                  onChanged: (v) => setDialogState(() => isHidden = v),
                ),
                if (error != null) ...[
                  const SizedBox(height: 6),
                  Text(error!, style: const TextStyle(color: Colors.red, fontSize: 13)),
                ],
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: submitting ? null : () => Navigator.pop(ctx),
              child: const Text('Cancelar'),
            ),
            FilledButton(
              onPressed: submitting
                  ? null
                  : () async {
                      setDialogState(() {
                        submitting = true;
                        error = null;
                      });
                      try {
                        await ref.read(multiAccountProvider.notifier).addAccount(
                              serverUrl: serverCtrl.text,
                              email: emailCtrl.text,
                              password: passCtrl.text,
                              customLabel: labelCtrl.text,
                              pin: pinCtrl.text,
                              isHidden: isHidden,
                            );
                        if (ctx.mounted) Navigator.pop(ctx);
                      } catch (e) {
                        setDialogState(() {
                          submitting = false;
                          error = e.toString().replaceFirst('Exception: ', '');
                        });
                      }
                    },
              child: Text(submitting ? 'Conectando...' : 'Guardar'),
            ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(multiAccountProvider);
    final currentUser = Store.tryGet(StoreKey.currentUser);
    final currentEndpoint = Store.tryGet(StoreKey.serverEndpoint);
    final activeAcc = state.activeAccount(userId: currentUser?.id, serverEndpoint: currentEndpoint);

    final displayed = _showingHidden
        ? state.accounts.where((a) => a.isHidden).toList()
        : state.accounts.where((a) => !a.isHidden).toList();

    return Scaffold(
      appBar: AppBar(
        title: Text(_showingHidden ? 'Perfiles' : 'Cuentas y servidores'),
        actions: [
          IconButton(
            tooltip: _showingHidden ? 'Volver' : 'Información',
            icon: Icon(_showingHidden ? Icons.arrow_back : Icons.info_outline),
            onPressed: () => setState(() => _showingHidden = !_showingHidden),
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _switching ? null : () => _showAddAccountDialog(state.knownServerUrls),
        icon: const Icon(Icons.person_add_alt_1_outlined),
        label: const Text('Agregar cuenta'),
      ),
      body: Stack(
        children: [
          if (!state.loaded)
            const Center(child: CircularProgressIndicator())
          else if (displayed.isEmpty)
            Center(
              child: Padding(
                padding: const EdgeInsets.all(24),
                child: Text(
                  _showingHidden
                      ? 'Sin perfiles adicionales.'
                      : 'Toca "Agregar cuenta" para conectar otro usuario o servidor.',
                  textAlign: TextAlign.center,
                ),
              ),
            )
          else
            ListView.separated(
              padding: const EdgeInsets.fromLTRB(16, 16, 16, 90),
              itemCount: displayed.length,
              separatorBuilder: (_, __) => const SizedBox(height: 10),
              itemBuilder: (_, index) {
                final acc = displayed[index];
                final isActive = activeAcc?.id == acc.id;
                return Card(
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(14),
                    side: isActive
                        ? BorderSide(color: Theme.of(context).colorScheme.primary, width: 1.8)
                        : BorderSide.none,
                  ),
                  child: ListTile(
                    contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
                    leading: CircleAvatar(
                      child: Text(acc.displayName.isNotEmpty ? acc.displayName[0].toUpperCase() : '?'),
                    ),
                    title: Row(
                      children: [
                        if (acc.hasPin) ...[
                          const Icon(Icons.lock_outline, size: 15),
                          const SizedBox(width: 4),
                        ],
                        Expanded(
                          child: Text(
                            acc.displayName,
                            style: const TextStyle(fontWeight: FontWeight.w600),
                            overflow: TextOverflow.ellipsis,
                          ),
                        ),
                      ],
                    ),
                    subtitle: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(acc.email, style: const TextStyle(fontSize: 12), overflow: TextOverflow.ellipsis),
                        Text(acc.serverUrl, style: const TextStyle(fontSize: 11), overflow: TextOverflow.ellipsis),
                        if (acc.isBackupAccount)
                          const Padding(
                            padding: EdgeInsets.only(top: 4),
                            child: Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                Icon(Icons.cloud_done_outlined, size: 14, color: Colors.green),
                                SizedBox(width: 4),
                                Text('Respaldo principal', style: TextStyle(fontSize: 11, color: Colors.green)),
                              ],
                            ),
                          ),
                      ],
                    ),
                    trailing: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        if (isActive)
                          Icon(Icons.check_circle, color: Theme.of(context).colorScheme.primary, size: 20),
                        IconButton(
                          tooltip: acc.isBackupAccount
                              ? 'Cuenta de respaldo principal'
                              : 'Asignar copia de seguridad a esta cuenta',
                          icon: Icon(
                            acc.isBackupAccount ? Icons.cloud_done : Icons.cloud_outlined,
                            color: acc.isBackupAccount ? Colors.green : null,
                            size: 20,
                          ),
                          onPressed: _switching || acc.isBackupAccount ? null : () => _confirmSetBackupAccount(acc),
                        ),
                        IconButton(
                          tooltip: 'PIN',
                          icon: Icon(acc.hasPin ? Icons.lock : Icons.lock_open, size: 19),
                          onPressed: _switching ? null : () => _showConfigurePinDialog(acc),
                        ),
                        IconButton(
                          tooltip: acc.isHidden ? 'Mostrar al inicio' : 'Quitar del inicio',
                          icon: Icon(acc.isHidden ? Icons.visibility : Icons.visibility_off, size: 19),
                          onPressed: _switching
                              ? null
                              : () => ref.read(multiAccountProvider.notifier).setAccountHidden(acc, !acc.isHidden),
                        ),
                        if (!isActive)
                          IconButton(
                            tooltip: 'Eliminar',
                            icon: const Icon(Icons.delete_outline, size: 19),
                            onPressed: _switching
                                ? null
                                : () => ref.read(multiAccountProvider.notifier).removeAccount(acc),
                          ),
                      ],
                    ),
                    onTap: _switching ? null : () => _handleSwitch(acc),
                  ),
                );
              },
            ),
          if (_switching)
            Container(
              color: Colors.black54,
              child: const Center(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    CircularProgressIndicator(),
                    SizedBox(height: 14),
                    Text('Cambiando de cuenta...', style: TextStyle(color: Colors.white)),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}
