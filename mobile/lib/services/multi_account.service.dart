import 'dart:convert';
import 'dart:math';

import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:http/http.dart' as http;
import 'package:immich_mobile/domain/models/settings_key.dart';
import 'package:immich_mobile/domain/models/store.model.dart';
import 'package:immich_mobile/entities/store.entity.dart';
import 'package:immich_mobile/infrastructure/repositories/network.repository.dart';
import 'package:immich_mobile/infrastructure/repositories/settings.repository.dart';
import 'package:immich_mobile/infrastructure/utils/user.converter.dart';
import 'package:immich_mobile/providers/api.provider.dart';
import 'package:immich_mobile/providers/infrastructure/settings.provider.dart';
import 'package:immich_mobile/services/api.service.dart';
import 'package:immich_mobile/services/auth.service.dart';
import 'package:immich_mobile/services/background_upload.service.dart';
import 'package:immich_mobile/services/foreground_upload.service.dart';
import 'package:immich_mobile/services/secure_storage.service.dart';
import 'package:logging/logging.dart';
import 'package:openapi/api.dart';

const String _kSavedAccountsKey = 'immich_custom_multi_accounts_v1';
const String _kPrimaryBackupWasEnabledKey = 'immich_custom_primary_backup_enabled_v1';

class SavedAccount {
  const SavedAccount({
    required this.id,
    required this.userId,
    required this.displayName,
    required this.email,
    required this.serverUrl,
    required this.serverEndpoint,
    required this.accessToken,
    required this.isBackupAccount,
    this.isHidden = false,
    this.pinHash,
    this.pinSalt,
    this.password,
  });

  final String id;
  final String userId;
  final String displayName;
  final String email;
  final String serverUrl;
  final String serverEndpoint;
  final String accessToken;
  final bool isBackupAccount;
  final bool isHidden;
  final String? pinHash;
  final String? pinSalt;
  final String? password;

  bool get hasPin => (pinHash?.isNotEmpty ?? false) && (pinSalt?.isNotEmpty ?? false);

  SavedAccount copyWith({
    String? displayName,
    String? email,
    String? serverUrl,
    String? serverEndpoint,
    String? accessToken,
    bool? isBackupAccount,
    bool? isHidden,
    String? pinHash,
    String? pinSalt,
    String? password,
    bool clearPin = false,
  }) {
    return SavedAccount(
      id: id,
      userId: userId,
      displayName: displayName ?? this.displayName,
      email: email ?? this.email,
      serverUrl: serverUrl ?? this.serverUrl,
      serverEndpoint: serverEndpoint ?? this.serverEndpoint,
      accessToken: accessToken ?? this.accessToken,
      isBackupAccount: isBackupAccount ?? this.isBackupAccount,
      isHidden: isHidden ?? this.isHidden,
      pinHash: clearPin ? null : (pinHash ?? this.pinHash),
      pinSalt: clearPin ? null : (pinSalt ?? this.pinSalt),
      password: password ?? this.password,
    );
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'userId': userId,
        'displayName': displayName,
        'email': email,
        'serverUrl': serverUrl,
        'serverEndpoint': serverEndpoint,
        'accessToken': accessToken,
        'isBackupAccount': isBackupAccount,
        'isHidden': isHidden,
        'pinHash': pinHash,
        'pinSalt': pinSalt,
        'password': password,
      };

  factory SavedAccount.fromJson(Map<String, dynamic> json) {
    final rawUrl = (json['serverUrl'] as String?) ?? '';
    final rawEndpoint = (json['serverEndpoint'] as String?) ?? '';
    final fixedEndpoint = rawEndpoint.isNotEmpty
        ? _toApiEndpoint(rawEndpoint)
        : (rawUrl.isNotEmpty ? _toApiEndpoint(rawUrl) : '');
    return SavedAccount(
      id: (json['id'] as String?) ?? '',
      userId: (json['userId'] as String?) ?? '',
      displayName: (json['displayName'] as String?) ?? '',
      email: (json['email'] as String?) ?? '',
      serverUrl: rawUrl,
      serverEndpoint: fixedEndpoint,
      accessToken: (json['accessToken'] as String?) ?? '',
      isBackupAccount: (json['isBackupAccount'] as bool?) ?? false,
      isHidden: (json['isHidden'] as bool?) ?? false,
      pinHash: json['pinHash'] as String?,
      pinSalt: json['pinSalt'] as String?,
      password: json['password'] as String?,
    );
  }
}

class MultiAccountState {
  const MultiAccountState({
    this.accounts = const [],
    this.loaded = false,
  });

  final List<SavedAccount> accounts;
  final bool loaded;

  SavedAccount? get backupAccount {
    for (final acc in accounts) {
      if (acc.isBackupAccount) return acc;
    }
    return accounts.isNotEmpty ? accounts.first : null;
  }

  SavedAccount? activeAccount({String? userId, String? serverEndpoint}) {
    if (userId == null || userId.isEmpty) return null;
    final cleanEndpoint = _normalizeEndpoint(serverEndpoint ?? '');
    for (final acc in accounts) {
      if (acc.userId == userId &&
          (cleanEndpoint.isEmpty || _normalizeEndpoint(acc.serverEndpoint) == cleanEndpoint)) {
        return acc;
      }
    }
    for (final acc in accounts) {
      if (acc.userId == userId) return acc;
    }
    return null;
  }

  bool isBackupAllowedFor({String? userId, String? serverEndpoint}) {
    if (!loaded || accounts.isEmpty) return true;
    final active = activeAccount(userId: userId, serverEndpoint: serverEndpoint);
    if (active == null) return true;
    return active.isBackupAccount;
  }

  List<String> get knownServerUrls {
    final seen = <String>{};
    final result = <String>[];
    for (final acc in accounts) {
      final clean = acc.serverUrl.trim().replaceAll(RegExp(r'/+$'), '');
      if (clean.isNotEmpty && seen.add(clean)) {
        result.add(clean);
      }
    }
    return result;
  }
}

String _normalizeEndpoint(String raw) => raw.trim().replaceAll(RegExp(r'/+$'), '');

String _normalizeServerUrl(String raw) {
  var trimmed = raw.trim().replaceAll(RegExp(r'/+$'), '');
  if (!trimmed.startsWith('http://') && !trimmed.startsWith('https://')) {
    trimmed = 'http://$trimmed';
  }
  return trimmed;
}

String _toApiEndpoint(String serverUrl) {
  final clean = _normalizeServerUrl(serverUrl);
  return clean.endsWith('/api') ? clean : '$clean/api';
}

String _generateSalt() {
  final rng = Random.secure();
  final bytes = List<int>.generate(12, (_) => rng.nextInt(256));
  return bytes.map((b) => b.toRadixString(16).padLeft(2, '0')).join();
}

String _hashPin(String pin, String salt) {
  // Pure Dart deterministic salted FNV-1a stretched hash (zero extra pub deps)
  var hash = 0xcbf29ce484222325;
  final input = utf8.encode('$salt::$pin::immich-mobile');
  for (var round = 0; round < 2048; round++) {
    for (final b in input) {
      hash ^= (b ^ (round & 0xff));
      hash = (hash * 0x100000001b3) & 0x7fffffffffffffff;
    }
  }
  return hash.toRadixString(16).padLeft(16, '0');
}

final multiAccountProvider = StateNotifierProvider<MultiAccountNotifier, MultiAccountState>((ref) {
  final notifier = MultiAccountNotifier(ref, ref.watch(secureStorageServiceProvider));
  notifier.loadAndSyncCurrentSession();
  return notifier;
});

class MultiAccountNotifier extends StateNotifier<MultiAccountState> {
  MultiAccountNotifier(this._ref, this._secureStorage) : super(const MultiAccountState());

  final Ref _ref;
  final SecureStorageService _secureStorage;
  final _log = Logger('MultiAccount');

  Future<void> loadAndSyncCurrentSession() async {
    final raw = await _secureStorage.read(_kSavedAccountsKey);
    var list = <SavedAccount>[];
    if (raw != null && raw.isNotEmpty) {
      try {
        final decoded = jsonDecode(raw) as List<dynamic>;
        list = decoded
            .map((e) => SavedAccount.fromJson(e as Map<String, dynamic>))
            .where((a) => a.id.isNotEmpty && a.accessToken.isNotEmpty)
            .toList();
      } catch (_) {
        list = [];
      }
    }

    // Auto-register the currently logged-in session if not yet saved
    final currentUser = Store.tryGet(StoreKey.currentUser);
    final accessToken = Store.tryGet(StoreKey.accessToken) ?? '';
    final serverEndpoint = Store.tryGet(StoreKey.serverEndpoint) ?? '';
    final serverUrl = Store.tryGet(StoreKey.serverUrl) ?? serverEndpoint.replaceAll(RegExp(r'/api/?$'), '');

    if (currentUser != null && accessToken.isNotEmpty && serverEndpoint.isNotEmpty) {
      final cleanEndpoint = _normalizeEndpoint(serverEndpoint);
      final idx = list.indexWhere(
        (a) => a.userId == currentUser.id && _normalizeEndpoint(a.serverEndpoint) == cleanEndpoint,
      );
      if (idx == -1) {
        final hasBackup = list.any((a) => a.isBackupAccount);
        final acc = SavedAccount(
          id: '${currentUser.id}@$cleanEndpoint',
          userId: currentUser.id,
          displayName: currentUser.name.isNotEmpty ? currentUser.name : currentUser.email.split('@').first,
          email: currentUser.email,
          serverUrl: serverUrl.isNotEmpty ? serverUrl : cleanEndpoint,
          serverEndpoint: cleanEndpoint,
          accessToken: accessToken,
          isBackupAccount: !hasBackup,
        );
        list = [...list, acc];
        await _persist(list);
      } else {
        // Keep token fresh ONLY if it doesn't belong to another saved account
        final existing = list[idx];
        final tokenBelongsToOther = list.any((a) => a.id != existing.id && a.accessToken == accessToken);
        if (existing.accessToken != accessToken && !tokenBelongsToOther) {
          list = [
            for (var i = 0; i < list.length; i++)
              if (i == idx) existing.copyWith(accessToken: accessToken) else list[i],
          ];
          await _persist(list);
        }
      }
    }

    state = MultiAccountState(accounts: list, loaded: true);
  }

  Future<void> _persist(List<SavedAccount> list) async {
    await _secureStorage.write(
      _kSavedAccountsKey,
      jsonEncode(list.map((a) => a.toJson()).toList()),
    );
  }

  Future<SavedAccount> addAccount({
    required String serverUrl,
    required String email,
    required String password,
    String? customLabel,
    String? pin,
    bool isHidden = false,
  }) async {
    final normalizedUrl = _normalizeServerUrl(serverUrl);
    final endpoint = _toApiEndpoint(normalizedUrl);

    final res = await http
        .post(
          Uri.parse('$endpoint/auth/login'),
          headers: {'Content-Type': 'application/json', 'Accept': 'application/json'},
          body: jsonEncode({'email': email.trim(), 'password': password}),
        )
        .timeout(const Duration(seconds: 15));

    if (res.statusCode < 200 || res.statusCode >= 300) {
      throw Exception('Error de autenticación (${res.statusCode}). Verifica URL, correo y contraseña.');
    }

    final data = jsonDecode(res.body) as Map<String, dynamic>;
    final token = (data['accessToken'] as String?) ?? '';
    final userId = (data['userId'] as String?) ?? '';
    final userEmail = (data['userEmail'] as String?) ?? email.trim();
    final name = (data['name'] as String?) ?? '';
    if (token.isEmpty || userId.isEmpty) {
      throw Exception('Respuesta inesperada del servidor Immich.');
    }

    String? salt;
    String? pinHash;
    final cleanPin = pin?.trim() ?? '';
    if (cleanPin.isNotEmpty) {
      if (cleanPin.length != 4 || int.tryParse(cleanPin) == null) {
        throw Exception('El PIN debe tener exactamente 4 dígitos numéricos.');
      }
      salt = _generateSalt();
      pinHash = _hashPin(cleanPin, salt);
    }

    final id = '$userId@$endpoint';
    final hasBackup = state.accounts.any((a) => a.isBackupAccount);
    final newAcc = SavedAccount(
      id: id,
      userId: userId,
      displayName: (customLabel != null && customLabel.trim().isNotEmpty)
          ? customLabel.trim()
          : (name.isNotEmpty ? name : userEmail.split('@').first),
      email: userEmail,
      serverUrl: normalizedUrl,
      serverEndpoint: endpoint,
      accessToken: token,
      isBackupAccount: !hasBackup,
      isHidden: isHidden,
      pinHash: pinHash,
      pinSalt: salt,
      password: password,
    );

    final updated = [...state.accounts.where((a) => a.id != id), newAcc];
    await _persist(updated);
    state = MultiAccountState(accounts: updated, loaded: true);
    return newAcc;
  }

  Future<SavedAccount?> _reloginWithStoredPassword(SavedAccount target, String targetEndpoint) async {
    final pwd = target.password;
    if (pwd == null || pwd.isEmpty || target.email.isEmpty) return null;
    _log.info('Re-authenticating ${target.email} at $targetEndpoint using stored credentials');
    final loginRes = await http
        .post(
          Uri.parse('$targetEndpoint/auth/login'),
          headers: {'Content-Type': 'application/json', 'Accept': 'application/json'},
          body: jsonEncode({'email': target.email.trim(), 'password': pwd}),
        )
        .timeout(const Duration(seconds: 15));
    if (loginRes.statusCode < 200 || loginRes.statusCode >= 300) {
      return null;
    }
    final data = jsonDecode(loginRes.body) as Map<String, dynamic>;
    final freshToken = (data['accessToken'] as String?) ?? '';
    final returnedUserId = (data['userId'] as String?) ?? '';
    if (freshToken.isEmpty || (returnedUserId.isNotEmpty && returnedUserId != target.userId)) {
      return null;
    }
    final refreshed = target.copyWith(accessToken: freshToken);
    final updated = [
      for (final acc in state.accounts)
        if (acc.id == target.id) refreshed else acc,
    ];
    await _persist(updated);
    state = MultiAccountState(accounts: updated, loaded: true);
    return refreshed;
  }

  Future<void> switchToAccount(SavedAccount target) async {
    final targetEndpoint = _toApiEndpoint(
      target.serverEndpoint.isNotEmpty ? target.serverEndpoint : target.serverUrl,
    );
    _log.info('Switching to ${target.displayName} (${target.email}, id=${target.userId}) at $targetEndpoint');

    var effectiveTarget = target;

    // 1. Pre-flight check BEFORE clearing local data: verify target server & token are valid
    var checkRes = await http
        .get(
          Uri.parse('$targetEndpoint/users/me'),
          headers: {
            'Authorization': 'Bearer ${effectiveTarget.accessToken}',
            'Accept': 'application/json',
          },
        )
        .timeout(const Duration(seconds: 12));

    _log.info('Pre-flight GET /users/me status=${checkRes.statusCode}');

    UserAdminResponseDto? adminDto;
    if (checkRes.statusCode >= 200 && checkRes.statusCode < 300) {
      adminDto = UserAdminResponseDto.fromJson(jsonDecode(checkRes.body));
    }

    // Detect expired token OR token belonging to a different user (stale/mismatched session)
    final isUnauthorized = checkRes.statusCode == 401 || checkRes.statusCode == 403;
    final isWrongUser = adminDto != null && effectiveTarget.userId.isNotEmpty && adminDto.id != effectiveTarget.userId;

    if (isUnauthorized || isWrongUser) {
      if (isWrongUser) {
        _log.warning(
          'Token mismatch for ${effectiveTarget.email}: expected id=${effectiveTarget.userId}, '
          'got ${adminDto.email} (id=${adminDto.id}). Attempting re-login.',
        );
      }
      final refreshed = await _reloginWithStoredPassword(effectiveTarget, targetEndpoint);
      if (refreshed == null) {
        throw Exception(
          isWrongUser
              ? 'El token guardado de "${effectiveTarget.displayName}" corresponde a otra cuenta (${adminDto.email}). Elimina esta cuenta de la lista y vuelve a agregarla.'
              : 'La sesión de "${effectiveTarget.displayName}" expiró. Elimínala y vuelve a agregarla.',
        );
      }
      effectiveTarget = refreshed;
      checkRes = await http
          .get(
            Uri.parse('$targetEndpoint/users/me'),
            headers: {
              'Authorization': 'Bearer ${effectiveTarget.accessToken}',
              'Accept': 'application/json',
            },
          )
          .timeout(const Duration(seconds: 12));
      _log.info('Post-relogin GET /users/me status=${checkRes.statusCode}');
      if (checkRes.statusCode < 200 || checkRes.statusCode >= 300) {
        throw Exception('No se pudo validar la sesión renovada de "${effectiveTarget.displayName}".');
      }
      adminDto = UserAdminResponseDto.fromJson(jsonDecode(checkRes.body));
    } else if (checkRes.statusCode < 200 || checkRes.statusCode >= 300) {
      throw Exception('No se pudo conectar con ${effectiveTarget.serverUrl} (HTTP ${checkRes.statusCode}).');
    }

    if (adminDto == null) {
      throw Exception('Respuesta inválida del perfil en ${effectiveTarget.serverUrl}.');
    }
    if (effectiveTarget.userId.isNotEmpty && adminDto.id != effectiveTarget.userId) {
      throw Exception(
        'La cuenta verificada (${adminDto.email}) no coincide con "${effectiveTarget.displayName}". '
        'Elimínala y vuelve a agregarla.',
      );
    }
    final newUserDto = UserConverter.fromAdminDto(adminDto);
    _log.info('Pre-flight verified user: ${newUserDto.email} (id=${newUserDto.id})');

    final currentUser = Store.tryGet(StoreKey.currentUser);
    final currentEndpoint = Store.tryGet(StoreKey.serverEndpoint);
    final currentAcc = state.activeAccount(userId: currentUser?.id, serverEndpoint: currentEndpoint);

    // 2. If leaving the backup account, remember whether backup was enabled
    if (currentAcc != null && currentAcc.isBackupAccount) {
      final wasEnabled = _ref.read(appConfigProvider).backup.enabled;
      await _secureStorage.write(_kPrimaryBackupWasEnabledKey, wasEnabled ? '1' : '0');
    }

    // 3. Always pause/cancel active uploads before switching
    await _ref.read(backgroundUploadServiceProvider).cancel();
    _ref.read(foregroundUploadServiceProvider).cancel();
    await SettingsRepository.instance.write(SettingsKey.backupEnabled, false);

    // 4. Clear previous account's local sync database & auth cache
    final authService = _ref.read(authServiceProvider);
    await authService.clearLocalData();

    // 4b. Reset server-side sync checkpoints for target session so syncRemote() sends all assets & albums
    try {
      final ackRes = await http
          .delete(
            Uri.parse('$targetEndpoint/sync/ack'),
            headers: {
              'Authorization': 'Bearer ${effectiveTarget.accessToken}',
              'Content-Type': 'application/json',
              'Accept': 'application/json',
            },
            body: jsonEncode(<String, dynamic>{}),
          )
          .timeout(const Duration(seconds: 10));
      _log.info('Reset server sync checkpoints status=${ackRes.statusCode}');
    } catch (e) {
      _log.warning('Failed resetting server sync checkpoints: $e');
    }

    // 5. Point API client & native OkHttp headers to target /api endpoint + token,
    //    and write StoreKey.currentUser immediately so CurrentUserProvider & Timeline never see null/stale user!
    await Store.put(StoreKey.serverUrl, targetEndpoint);
    await Store.put(StoreKey.serverEndpoint, targetEndpoint);
    await Store.put(StoreKey.accessToken, effectiveTarget.accessToken);
    await Store.put(StoreKey.currentUser, newUserDto);
    await NetworkRepository.setHeaders(
      ApiService.getRequestHeaders(),
      [targetEndpoint],
      token: effectiveTarget.accessToken,
    );
    await authService.validateServerUrl(targetEndpoint);
    await _ref.read(apiServiceProvider).updateHeaders();

    // 5b. Sanity check that native OkHttpClient is now authenticated as target user
    try {
      final nativeCheck = await NetworkRepository.client
          .get(Uri.parse('$targetEndpoint/users/me'))
          .timeout(const Duration(seconds: 8));
      final nativeJson = nativeCheck.statusCode == 200
          ? (jsonDecode(nativeCheck.body) as Map<String, dynamic>)
          : null;
      _log.info(
        'Native OkHttp /users/me status=${nativeCheck.statusCode}, email=${nativeJson?['email']}, '
        'storeUser=${Store.tryGet(StoreKey.currentUser)?.email}',
      );
    } catch (e) {
      _log.warning('Native OkHttp sanity check error: $e');
    }

    // 6. Restore backup ONLY if switching back to the designated backup account
    if (effectiveTarget.isBackupAccount) {
      final prev = await _secureStorage.read(_kPrimaryBackupWasEnabledKey);
      if (prev == '1') {
        await SettingsRepository.instance.write(SettingsKey.backupEnabled, true);
      }
    } else {
      await SettingsRepository.instance.write(SettingsKey.backupEnabled, false);
    }
  }

  Future<void> removeAccount(SavedAccount target) async {
    // Best-effort server logout for non-active account
    try {
      await http
          .post(
            Uri.parse('${target.serverEndpoint}/auth/logout'),
            headers: {'Authorization': 'Bearer ${target.accessToken}'},
          )
          .timeout(const Duration(seconds: 5));
    } catch (_) {}

    final updated = state.accounts.where((a) => a.id != target.id).toList();
    if (target.isBackupAccount && updated.isNotEmpty && !updated.any((a) => a.isBackupAccount)) {
      updated[0] = updated[0].copyWith(isBackupAccount: true);
    }
    await _persist(updated);
    state = MultiAccountState(accounts: updated, loaded: true);
  }

  Future<void> setBackupAccount(SavedAccount target, {bool enableBackupIfActive = false}) async {
    final updated = [
      for (final acc in state.accounts) acc.copyWith(isBackupAccount: acc.id == target.id),
    ];
    await _persist(updated);
    state = MultiAccountState(accounts: updated, loaded: true);

    // Stop any running uploads from the previously designated account
    await _ref.read(backgroundUploadServiceProvider).cancel();
    _ref.read(foregroundUploadServiceProvider).cancel();

    final currentUser = Store.tryGet(StoreKey.currentUser);
    final currentEndpoint = Store.tryGet(StoreKey.serverEndpoint);
    final active = state.activeAccount(userId: currentUser?.id, serverEndpoint: currentEndpoint);
    final isTargetActive = active?.id == target.id;

    if (isTargetActive && enableBackupIfActive) {
      await _secureStorage.write(_kPrimaryBackupWasEnabledKey, '1');
      await SettingsRepository.instance.write(SettingsKey.backupEnabled, true);
    } else {
      await _secureStorage.write(_kPrimaryBackupWasEnabledKey, '0');
      await SettingsRepository.instance.write(SettingsKey.backupEnabled, false);
    }
  }

  Future<void> setAccountHidden(SavedAccount target, bool hidden) async {
    final updated = [
      for (final acc in state.accounts)
        if (acc.id == target.id) acc.copyWith(isHidden: hidden) else acc,
    ];
    await _persist(updated);
    state = MultiAccountState(accounts: updated, loaded: true);
  }

  Future<void> setAccountPin(SavedAccount target, String? pin) async {
    final clean = pin?.trim() ?? '';
    final updated = [
      for (final acc in state.accounts)
        if (acc.id == target.id)
          clean.isEmpty
              ? acc.copyWith(clearPin: true)
              : () {
                  final salt = _generateSalt();
                  return acc.copyWith(pinSalt: salt, pinHash: _hashPin(clean, salt));
                }()
        else
          acc,
    ];
    await _persist(updated);
    state = MultiAccountState(accounts: updated, loaded: true);
  }

  bool verifyPin(SavedAccount account, String pin) {
    if (!account.hasPin) return true;
    return _hashPin(pin, account.pinSalt!) == account.pinHash;
  }
}
