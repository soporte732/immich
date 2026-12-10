import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'package:immich_mobile/domain/models/store.model.dart';
import 'package:immich_mobile/entities/store.entity.dart';

class _SecretFolderItem {
  const _SecretFolderItem({
    required this.id,
    required this.name,
    required this.assetCount,
  });

  final String id;
  final String name;
  final int assetCount;

  factory _SecretFolderItem.fromJson(Map<String, dynamic> json) {
    return _SecretFolderItem(
      id: json['id'] as String,
      name: (json['name'] as String?) ?? '',
      assetCount: (json['assetCount'] as num?)?.toInt() ?? 0,
    );
  }
}

class _SecretAssetItem {
  const _SecretAssetItem({
    required this.id,
    required this.type,
    required this.fileName,
    this.localDateTime,
    this.duration,
  });

  final String id;
  final String type;
  final String fileName;
  final DateTime? localDateTime;
  final String? duration;

  bool get isVideo => type.toUpperCase() == 'VIDEO';

  factory _SecretAssetItem.fromJson(Map<String, dynamic> json) {
    final rawDate = json['localDateTime'] as String?;
    return _SecretAssetItem(
      id: json['id'] as String,
      type: (json['type'] as String?) ?? 'IMAGE',
      fileName: (json['originalFileName'] as String?) ?? (json['id'] as String),
      localDateTime: rawDate != null ? DateTime.tryParse(rawDate) : null,
      duration: json['duration']?.toString(),
    );
  }
}

class _SecretDateGroup {
  const _SecretDateGroup({required this.label, required this.items});
  final String label;
  final List<({int index, _SecretAssetItem asset})> items;
}

const _kSpanishMonths = [
  'ene',
  'feb',
  'mar',
  'abr',
  'may',
  'jun',
  'jul',
  'ago',
  'sep',
  'oct',
  'nov',
  'dic',
];

String _formatSpanishDate(DateTime? dt) {
  if (dt == null) return 'Sin fecha';
  final local = dt.toLocal();
  return '${local.day} ${_kSpanishMonths[local.month - 1]} ${local.year}';
}

class SecretFoldersPage extends StatefulWidget {
  const SecretFoldersPage({super.key});

  @override
  State<SecretFoldersPage> createState() => _SecretFoldersPageState();
}

class _SecretFoldersPageState extends State<SecretFoldersPage> {
  List<_SecretFolderItem> _folders = [];
  bool _loading = true;
  String? _error;

  String get _endpoint => (Store.tryGet(StoreKey.serverEndpoint) ?? '').replaceAll(RegExp(r'/+$'), '');
  String get _accessToken => Store.tryGet(StoreKey.accessToken) ?? '';

  Map<String, String> _headers({String? folderToken}) => {
        'Content-Type': 'application/json',
        if (_accessToken.isNotEmpty) 'Authorization': 'Bearer $_accessToken',
        if (folderToken != null) 'x-secret-folder-token': folderToken,
      };

  @override
  void initState() {
    super.initState();
    _loadFolders();
  }

  Future<void> _loadFolders() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final res = await http.get(Uri.parse('$_endpoint/secret-folders'), headers: _headers());
      if (res.statusCode != 200) {
        throw Exception('Error ${res.statusCode}: ${res.body}');
      }
      final list = (jsonDecode(res.body) as List<dynamic>)
          .map((e) => _SecretFolderItem.fromJson(e as Map<String, dynamic>))
          .toList();
      if (mounted) {
        setState(() {
          _folders = list;
          _loading = false;
        });
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _error = 'No se pudieron cargar las carpetas secretas: $e';
          _loading = false;
        });
      }
    }
  }

  Future<void> _showCreateFolderDialog() async {
    final nameCtrl = TextEditingController();
    final pinCtrl = TextEditingController();
    String? dialogError;

    await showDialog<void>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDialogState) => AlertDialog(
          title: const Text('Nueva carpeta secreta'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: nameCtrl,
                decoration: const InputDecoration(labelText: 'Nombre'),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: pinCtrl,
                obscureText: true,
                decoration: const InputDecoration(labelText: 'PIN (mínimo 4 caracteres)'),
              ),
              if (dialogError != null) ...[
                const SizedBox(height: 8),
                Text(dialogError!, style: const TextStyle(color: Colors.red, fontSize: 13)),
              ],
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancelar')),
            FilledButton(
              onPressed: () async {
                final name = nameCtrl.text.trim();
                final pin = pinCtrl.text;
                if (name.isEmpty || pin.length < 4) {
                  setDialogState(() => dialogError = 'Ingresa un nombre y un PIN de al menos 4 caracteres.');
                  return;
                }
                try {
                  final res = await http.post(
                    Uri.parse('$_endpoint/secret-folders'),
                    headers: _headers(),
                    body: jsonEncode({'name': name, 'pin': pin}),
                  );
                  if (res.statusCode >= 400) {
                    setDialogState(() => dialogError = 'Error al crear carpeta (${res.statusCode}).');
                    return;
                  }
                  if (ctx.mounted) Navigator.pop(ctx);
                  await _loadFolders();
                } catch (e) {
                  setDialogState(() => dialogError = '$e');
                }
              },
              child: const Text('Crear'),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _promptUnlockAndOpen(_SecretFolderItem folder) async {
    final pinCtrl = TextEditingController();
    String? dialogError;

    await showDialog<void>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDialogState) => AlertDialog(
          title: Text('Desbloquear "${folder.name}"'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: pinCtrl,
                obscureText: true,
                autofocus: true,
                decoration: const InputDecoration(labelText: 'PIN de la carpeta'),
              ),
              if (dialogError != null) ...[
                const SizedBox(height: 8),
                Text(dialogError!, style: const TextStyle(color: Colors.red, fontSize: 13)),
              ],
            ],
          ),
          actions: [
            TextButton(onPressed: () => Navigator.pop(ctx), child: const Text('Cancelar')),
            FilledButton(
              onPressed: () async {
                try {
                  final res = await http.post(
                    Uri.parse('$_endpoint/secret-folders/${folder.id}/unlock'),
                    headers: _headers(),
                    body: jsonEncode({'pin': pinCtrl.text}),
                  );
                  if (res.statusCode != 200) {
                    setDialogState(() => dialogError = 'PIN incorrecto.');
                    return;
                  }
                  final data = jsonDecode(res.body) as Map<String, dynamic>;
                  final token = data['token'] as String;
                  if (ctx.mounted) Navigator.pop(ctx);
                  if (!mounted) return;
                  await Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) => _SecretFolderDetailPage(
                        folder: folder,
                        folderToken: token,
                        endpoint: _endpoint,
                        accessToken: _accessToken,
                      ),
                    ),
                  );
                  await _loadFolders();
                } catch (e) {
                  setDialogState(() => dialogError = 'Error de conexión: $e');
                }
              },
              child: const Text('Desbloquear'),
            ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Carpetas secretas'),
        actions: [
          IconButton(
            icon: const Icon(Icons.refresh),
            onPressed: _loadFolders,
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _showCreateFolderDialog,
        icon: const Icon(Icons.create_new_folder_outlined),
        label: const Text('Nueva carpeta'),
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _error != null
              ? Center(
                  child: Padding(
                    padding: const EdgeInsets.all(24),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(_error!, textAlign: TextAlign.center),
                        const SizedBox(height: 12),
                        FilledButton(onPressed: _loadFolders, child: const Text('Reintentar')),
                      ],
                    ),
                  ),
                )
              : _folders.isEmpty
                  ? const Center(
                      child: Padding(
                        padding: EdgeInsets.all(24),
                        child: Text(
                          'Aún no tienes carpetas secretas.\nToca "Nueva carpeta" para crear una con su propio PIN.',
                          textAlign: TextAlign.center,
                        ),
                      ),
                    )
                  : ListView.separated(
                      padding: const EdgeInsets.all(16),
                      itemCount: _folders.length,
                      separatorBuilder: (_, __) => const SizedBox(height: 10),
                      itemBuilder: (_, index) {
                        final folder = _folders[index];
                        return Card(
                          child: ListTile(
                            leading: const Icon(Icons.lock_outline_rounded),
                            title: Text(folder.name, style: const TextStyle(fontWeight: FontWeight.w600)),
                            subtitle: Text('${folder.assetCount} elementos ocultos'),
                            trailing: const Icon(Icons.chevron_right),
                            onTap: () => _promptUnlockAndOpen(folder),
                          ),
                        );
                      },
                    ),
    );
  }
}

class _SecretFolderDetailPage extends StatefulWidget {
  const _SecretFolderDetailPage({
    required this.folder,
    required this.folderToken,
    required this.endpoint,
    required this.accessToken,
  });

  final _SecretFolderItem folder;
  final String folderToken;
  final String endpoint;
  final String accessToken;

  @override
  State<_SecretFolderDetailPage> createState() => _SecretFolderDetailPageState();
}

class _SecretFolderDetailPageState extends State<_SecretFolderDetailPage> {
  List<_SecretAssetItem> _assets = [];
  bool _loading = true;
  String? _error;

  Map<String, String> get _headers => {
        'Content-Type': 'application/json',
        if (widget.accessToken.isNotEmpty) 'Authorization': 'Bearer ${widget.accessToken}',
        'x-secret-folder-token': widget.folderToken,
      };

  Map<String, String> get _imageHeaders => {
        if (widget.accessToken.isNotEmpty) 'Authorization': 'Bearer ${widget.accessToken}',
        'x-secret-folder-token': widget.folderToken,
      };

  String _secretThumbUrl(String assetId, {String size = 'thumbnail'}) {
    final encoded = Uri.encodeQueryComponent(widget.folderToken);
    return '${widget.endpoint}/secret-folders/${widget.folder.id}/assets/$assetId/thumbnail?size=$size&token=$encoded';
  }

  List<_SecretDateGroup> get _groupedAssets {
    final map = <String, List<({int index, _SecretAssetItem asset})>>{};
    final labels = <String, String>{};
    for (var i = 0; i < _assets.length; i++) {
      final asset = _assets[i];
      final dt = asset.localDateTime?.toLocal();
      final key = dt != null
          ? '${dt.year}-${dt.month.toString().padLeft(2, '0')}-${dt.day.toString().padLeft(2, '0')}'
          : 'no-date';
      labels.putIfAbsent(key, () => _formatSpanishDate(asset.localDateTime));
      map.putIfAbsent(key, () => []).add((index: i, asset: asset));
    }
    return [
      for (final entry in map.entries) _SecretDateGroup(label: labels[entry.key]!, items: entry.value),
    ];
  }

  @override
  void initState() {
    super.initState();
    _loadAssets();
  }

  Future<void> _loadAssets() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final res = await http.get(
        Uri.parse('${widget.endpoint}/secret-folders/${widget.folder.id}/assets'),
        headers: _headers,
      );
      if (res.statusCode != 200) {
        throw Exception('Error ${res.statusCode}');
      }
      final items = (jsonDecode(res.body) as List<dynamic>)
          .map((e) => _SecretAssetItem.fromJson(e as Map<String, dynamic>))
          .toList();
      if (mounted) {
        setState(() {
          _assets = items;
          _loading = false;
        });
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _error = 'No se pudieron cargar los elementos: $e';
          _loading = false;
        });
      }
    }
  }

  Future<void> _removeAsset(_SecretAssetItem asset) async {
    await http.delete(
      Uri.parse('${widget.endpoint}/secret-folders/${widget.folder.id}/assets'),
      headers: _headers,
      body: jsonEncode({
        'assetIds': [asset.id],
      }),
    );
    await _loadAssets();
  }

  Future<void> _openAddAssetsSheet() async {
    final res = await http.post(
      Uri.parse('${widget.endpoint}/search/metadata'),
      headers: {
        'Content-Type': 'application/json',
        if (widget.accessToken.isNotEmpty) 'Authorization': 'Bearer ${widget.accessToken}',
      },
      body: jsonEncode({'page': 1, 'size': 60, 'order': 'desc'}),
    );
    if (res.statusCode != 200 || !mounted) return;
    final body = jsonDecode(res.body) as Map<String, dynamic>;
    final rawItems = ((body['assets'] as Map<String, dynamic>?)?['items'] as List<dynamic>?) ?? [];
    final candidates = rawItems.map((e) => _SecretAssetItem.fromJson(e as Map<String, dynamic>)).toList();
    final selected = <String>{};

    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setSheetState) => SafeArea(
          child: SizedBox(
            height: MediaQuery.of(ctx).size.height * 0.78,
            child: Column(
              children: [
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      const Text('Agregar a carpeta secreta', style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold)),
                      FilledButton(
                        onPressed: selected.isEmpty
                            ? null
                            : () async {
                                await http.post(
                                  Uri.parse('${widget.endpoint}/secret-folders/${widget.folder.id}/assets'),
                                  headers: _headers,
                                  body: jsonEncode({'assetIds': selected.toList()}),
                                );
                                if (ctx.mounted) Navigator.pop(ctx);
                                await _loadAssets();
                              },
                        child: Text('Mover (${selected.length})'),
                      ),
                    ],
                  ),
                ),
                Expanded(
                  child: GridView.builder(
                    padding: const EdgeInsets.all(8),
                    gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                      crossAxisCount: 3,
                      crossAxisSpacing: 6,
                      mainAxisSpacing: 6,
                    ),
                    itemCount: candidates.length,
                    itemBuilder: (_, index) {
                      final item = candidates[index];
                      final isSelected = selected.contains(item.id);
                      return GestureDetector(
                        onTap: () {
                          setSheetState(() {
                            if (isSelected) {
                              selected.remove(item.id);
                            } else {
                              selected.add(item.id);
                            }
                          });
                        },
                        child: Stack(
                          fit: StackFit.expand,
                          children: [
                            Image.network(
                              '${widget.endpoint}/assets/${item.id}/thumbnail?size=thumbnail',
                              headers: _imageHeaders,
                              fit: BoxFit.cover,
                            ),
                            if (isSelected)
                              Container(
                                color: Colors.blue.withAlpha(90),
                                child: const Icon(Icons.check_circle, color: Colors.white, size: 30),
                              ),
                          ],
                        ),
                      );
                    },
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Future<void> _deleteFolder() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text('Eliminar "${widget.folder.name}"'),
        content: const Text('Las fotos y videos dentro de esta carpeta volverán a tu galería normal.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Cancelar')),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: const Text('Eliminar')),
        ],
      ),
    );
    if (confirmed != true) return;
    await http.delete(
      Uri.parse('${widget.endpoint}/secret-folders/${widget.folder.id}'),
      headers: _headers,
    );
    if (mounted) Navigator.pop(context);
  }

  void _openAssetPreview(int initialIndex) {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => _SecretFolderViewerPage(
          assets: _assets,
          initialIndex: initialIndex,
          imageHeaders: _imageHeaders,
          thumbUrlBuilder: (id, size) => _secretThumbUrl(id, size: size),
          onRemoveAsset: _removeAsset,
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final groups = _groupedAssets;
    return Scaffold(
      appBar: AppBar(
        title: Text(widget.folder.name),
        actions: [
          IconButton(
            tooltip: 'Agregar fotos/videos',
            icon: const Icon(Icons.add_photo_alternate_outlined),
            onPressed: _openAddAssetsSheet,
          ),
          IconButton(
            tooltip: 'Eliminar carpeta',
            icon: const Icon(Icons.delete_outline),
            onPressed: _deleteFolder,
          ),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _error != null
              ? Center(child: Text(_error!))
              : _assets.isEmpty
                  ? const Center(child: Text('Esta carpeta está vacía. Toca + arriba para agregar fotos/videos.'))
                  : CustomScrollView(
                      slivers: [
                        for (final group in groups) ...[
                          SliverToBoxAdapter(
                            child: Padding(
                              padding: const EdgeInsets.fromLTRB(12, 16, 12, 8),
                              child: Text(
                                group.label,
                                style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600),
                              ),
                            ),
                          ),
                          SliverGrid(
                            delegate: SliverChildBuilderDelegate(
                              (_, i) {
                                final entry = group.items[i];
                                final asset = entry.asset;
                                return GestureDetector(
                                  onTap: () => _openAssetPreview(entry.index),
                                  onLongPress: () => _removeAsset(asset),
                                  child: Stack(
                                    fit: StackFit.expand,
                                    children: [
                                      Image.network(
                                        _secretThumbUrl(asset.id, size: 'thumbnail'),
                                        headers: _imageHeaders,
                                        fit: BoxFit.cover,
                                      ),
                                      if (asset.isVideo)
                                        const Positioned(
                                          right: 5,
                                          bottom: 5,
                                          child: Icon(Icons.play_circle_fill, color: Colors.white, size: 20),
                                        ),
                                    ],
                                  ),
                                );
                              },
                              childCount: group.items.length,
                            ),
                            gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                              crossAxisCount: 4,
                              crossAxisSpacing: 2,
                              mainAxisSpacing: 2,
                            ),
                          ),
                        ],
                        const SliverToBoxAdapter(child: SizedBox(height: 24)),
                      ],
                    ),
    );
  }
}

class _SecretFolderViewerPage extends StatefulWidget {
  const _SecretFolderViewerPage({
    required this.assets,
    required this.initialIndex,
    required this.imageHeaders,
    required this.thumbUrlBuilder,
    required this.onRemoveAsset,
  });

  final List<_SecretAssetItem> assets;
  final int initialIndex;
  final Map<String, String> imageHeaders;
  final String Function(String assetId, String size) thumbUrlBuilder;
  final Future<void> Function(_SecretAssetItem asset) onRemoveAsset;

  @override
  State<_SecretFolderViewerPage> createState() => _SecretFolderViewerPageState();
}

class _SecretFolderViewerPageState extends State<_SecretFolderViewerPage> {
  late final PageController _pageController;
  late int _currentIndex;

  @override
  void initState() {
    super.initState();
    _currentIndex = widget.initialIndex;
    _pageController = PageController(initialPage: widget.initialIndex);
  }

  @override
  void dispose() {
    _pageController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final current = widget.assets[_currentIndex];
    return Scaffold(
      backgroundColor: Colors.black,
      appBar: AppBar(
        backgroundColor: Colors.black,
        foregroundColor: Colors.white,
        title: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(current.fileName, style: const TextStyle(fontSize: 15), overflow: TextOverflow.ellipsis),
            Text(
              _formatSpanishDate(current.localDateTime),
              style: const TextStyle(fontSize: 11, color: Colors.white70),
            ),
          ],
        ),
        actions: [
          IconButton(
            tooltip: 'Sacar a galería',
            icon: const Icon(Icons.lock_open),
            onPressed: () async {
              await widget.onRemoveAsset(current);
              if (context.mounted) Navigator.pop(context);
            },
          ),
        ],
      ),
      body: PageView.builder(
        controller: _pageController,
        itemCount: widget.assets.length,
        onPageChanged: (index) => setState(() => _currentIndex = index),
        itemBuilder: (_, index) {
          final asset = widget.assets[index];
          return Center(
            child: InteractiveViewer(
              minScale: 1.0,
              maxScale: 4.0,
              child: Image.network(
                widget.thumbUrlBuilder(asset.id, 'preview'),
                headers: widget.imageHeaders,
                fit: BoxFit.contain,
                loadingBuilder: (_, child, progress) {
                  if (progress == null) return child;
                  return const Center(child: CircularProgressIndicator(color: Colors.white));
                },
                errorBuilder: (_, __, ___) => const Icon(Icons.broken_image_outlined, color: Colors.white54, size: 54),
              ),
            ),
          );
        },
      ),
    );
  }
}
