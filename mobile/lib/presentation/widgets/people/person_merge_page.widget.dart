import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:fluttertoast/fluttertoast.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:http/http.dart' as http;
import 'package:immich_mobile/domain/models/person.model.dart';
import 'package:immich_mobile/domain/models/store.model.dart';
import 'package:immich_mobile/entities/store.entity.dart';
import 'package:immich_mobile/extensions/string_extensions.dart';
import 'package:immich_mobile/presentation/widgets/images/remote_image_provider.dart';
import 'package:immich_mobile/providers/background_sync.provider.dart';
import 'package:immich_mobile/providers/infrastructure/people.provider.dart';
import 'package:immich_mobile/utils/image_url_builder.dart';
import 'package:immich_mobile/widgets/common/immich_toast.dart';

class PersonMergePage extends ConsumerStatefulWidget {
  const PersonMergePage({super.key, this.primaryPerson});

  /// If provided, this person is the target to keep and other selected faces merge into it.
  /// If null, the user first picks the primary face, then picks faces to merge into it.
  final DriftPerson? primaryPerson;

  @override
  ConsumerState<PersonMergePage> createState() => _PersonMergePageState();
}

class _PersonMergePageState extends ConsumerState<PersonMergePage> {
  DriftPerson? _primary;
  final Set<String> _selectedIds = {};
  String _query = '';
  bool _merging = false;

  @override
  void initState() {
    super.initState();
    _primary = widget.primaryPerson;
  }

  Future<void> _confirmAndMerge(List<DriftPerson> allPeople) async {
    final primary = _primary;
    if (primary == null || _selectedIds.isEmpty || _merging) return;

    final primaryLabel = primary.name.isNotEmpty ? primary.name : 'Persona sin nombre';
    final count = _selectedIds.length;

    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Integrar rostros'),
        content: Text(
          '¿Unir $count ${count == 1 ? 'rostro seleccionado' : 'rostros seleccionados'} en "$primaryLabel"?\n\n'
          'Todas sus fotos y videos pasarán a esta persona.',
        ),
        actions: [
          TextButton(onPressed: () => Navigator.of(ctx).pop(false), child: const Text('Cancelar')),
          FilledButton(onPressed: () => Navigator.of(ctx).pop(true), child: const Text('Integrar')),
        ],
      ),
    );

    if (confirmed != true || !mounted) return;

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

    setState(() => _merging = true);
    try {
      final res = await http
          .post(
            Uri.parse('$endpoint/people/${primary.id}/merge'),
            headers: {
              'Content-Type': 'application/json',
              'Accept': 'application/json',
              'Authorization': 'Bearer $token',
            },
            body: jsonEncode({'ids': _selectedIds.toList()}),
          )
          .timeout(const Duration(seconds: 20));

      if (res.statusCode < 200 || res.statusCode >= 300) {
        throw Exception('HTTP ${res.statusCode}: ${res.body}');
      }

      await ref.read(backgroundSyncProvider).syncRemote();
      ref.invalidate(driftGetAllPeopleProvider);

      if (mounted) {
        ImmichToast.show(
          context: context,
          msg: 'Rostros integrados correctamente en "$primaryLabel".',
          gravity: ToastGravity.BOTTOM,
          toastType: ToastType.success,
        );
        Navigator.of(context).pop(true);
      }
    } catch (e) {
      if (mounted) {
        ImmichToast.show(
          context: context,
          msg: 'No se pudieron integrar los rostros.',
          gravity: ToastGravity.BOTTOM,
          toastType: ToastType.error,
        );
      }
    } finally {
      if (mounted) setState(() => _merging = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final peopleAsync = ref.watch(driftGetAllPeopleProvider);
    final primary = _primary;
    final primaryLabel = primary == null
        ? 'Selecciona el rostro principal'
        : (primary.name.isNotEmpty ? primary.name : 'Persona sin nombre');

    return Scaffold(
      appBar: AppBar(
        title: const Text('Integrar rostros'),
        actions: [
          if (primary != null && _selectedIds.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: FilledButton(
                onPressed: _merging
                    ? null
                    : () => _confirmAndMerge(peopleAsync.valueOrNull ?? const []),
                child: Text(_merging ? 'Uniendo...' : 'Integrar (${_selectedIds.length})'),
              ),
            ),
        ],
      ),
      body: Column(
        children: [
          Container(
            width: double.infinity,
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
            color: Theme.of(context).colorScheme.surfaceContainerHighest.withAlpha(120),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    if (primary != null) ...[
                      CircleAvatar(
                        radius: 20,
                        backgroundImage: RemoteImageProvider(
                          url: getFaceThumbnailUrl(primary.id),
                        ),
                      ),
                      const SizedBox(width: 12),
                    ],
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            primary == null
                                ? 'Paso 1: Toca el rostro principal que deseas conservar'
                                : 'Rostro principal: $primaryLabel',
                            style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 14),
                          ),
                          const SizedBox(height: 2),
                          Text(
                            primary == null
                                ? 'Luego podrás seleccionar los rostros duplicados para unirlos.'
                                : 'Toca los rostros duplicados de la misma persona para unirlos aquí.',
                            style: const TextStyle(fontSize: 12),
                          ),
                        ],
                      ),
                    ),
                    if (primary != null && widget.primaryPerson == null)
                      TextButton(
                        onPressed: _merging
                            ? null
                            : () => setState(() {
                                  _primary = null;
                                  _selectedIds.clear();
                                }),
                        child: const Text('Cambiar'),
                      ),
                  ],
                ),
                const SizedBox(height: 10),
                TextField(
                  decoration: InputDecoration(
                    isDense: true,
                    prefixIcon: const Icon(Icons.search, size: 20),
                    hintText: 'Filtrar por nombre...',
                    border: OutlineInputBorder(borderRadius: BorderRadius.circular(12)),
                  ),
                  onChanged: (v) => setState(() => _query = v.trim()),
                ),
              ],
            ),
          ),
          Expanded(
            child: peopleAsync.when(
              loading: () => const Center(child: CircularProgressIndicator()),
              error: (err, _) => Center(child: Text('Error al cargar personas: $err')),
              data: (allPeople) {
                var candidates = allPeople.where((p) => primary == null || p.id != primary.id).toList();
                if (_query.isNotEmpty) {
                  final q = _query.toLowerCase().removeDiacritics();
                  candidates = candidates
                      .where((p) => p.name.toLowerCase().removeDiacritics().contains(q))
                      .toList();
                }

                if (candidates.isEmpty) {
                  return const Center(
                    child: Padding(
                      padding: EdgeInsets.all(24),
                      child: Text('No hay otros rostros disponibles para integrar.', textAlign: TextAlign.center),
                    ),
                  );
                }

                return GridView.builder(
                  padding: const EdgeInsets.all(12),
                  gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                    crossAxisCount: 3,
                    crossAxisSpacing: 10,
                    mainAxisSpacing: 14,
                    childAspectRatio: 0.82,
                  ),
                  itemCount: candidates.length,
                  itemBuilder: (_, index) {
                    final person = candidates[index];
                    final isSelected = _selectedIds.contains(person.id);
                    return GestureDetector(
                      onTap: _merging
                          ? null
                          : () {
                              setState(() {
                                if (_primary == null) {
                                  _primary = person;
                                } else if (isSelected) {
                                  _selectedIds.remove(person.id);
                                } else {
                                  _selectedIds.add(person.id);
                                }
                              });
                            },
                      child: Column(
                        children: [
                          Expanded(
                            child: Stack(
                              fit: StackFit.expand,
                              children: [
                                ClipRRect(
                                  borderRadius: BorderRadius.circular(14),
                                  child: Image(
                                    image: RemoteImageProvider(
                                      url: getFaceThumbnailUrl(person.id),
                                    ),
                                    fit: BoxFit.cover,
                                  ),
                                ),
                                if (isSelected)
                                  Container(
                                    decoration: BoxDecoration(
                                      borderRadius: BorderRadius.circular(14),
                                      border: Border.all(
                                        color: Theme.of(context).colorScheme.primary,
                                        width: 3,
                                      ),
                                      color: Theme.of(context).colorScheme.primary.withAlpha(65),
                                    ),
                                    child: const Align(
                                      alignment: Alignment.topRight,
                                      child: Padding(
                                        padding: EdgeInsets.all(6),
                                        child: Icon(Icons.check_circle, color: Colors.white, size: 24),
                                      ),
                                    ),
                                  ),
                              ],
                            ),
                          ),
                          const SizedBox(height: 6),
                          Text(
                            person.name.isNotEmpty ? person.name : 'Sin nombre',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(
                              fontSize: 12,
                              fontWeight: isSelected ? FontWeight.w700 : FontWeight.w500,
                            ),
                          ),
                        ],
                      ),
                    );
                  },
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}
