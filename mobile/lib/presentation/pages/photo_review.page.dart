import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'package:immich_mobile/domain/models/store.model.dart';
import 'package:immich_mobile/entities/store.entity.dart';

class _ReviewAssetItem {
  const _ReviewAssetItem({
    required this.id,
    required this.type,
    required this.fileName,
    this.dateLabel = '',
  });

  final String id;
  final String type;
  final String fileName;
  final String dateLabel;

  bool get isVideo => type.toUpperCase() == 'VIDEO';

  factory _ReviewAssetItem.fromJson(Map<String, dynamic> json) {
    final exif = json['exifInfo'] as Map<String, dynamic>?;
    final rawDate = (exif?['dateTimeOriginal'] as String?) ?? (json['fileCreatedAt'] as String?);
    String formatted = '';
    if (rawDate != null) {
      final dt = DateTime.tryParse(rawDate)?.toLocal();
      if (dt != null) {
        final d = dt.day.toString().padLeft(2, '0');
        final m = dt.month.toString().padLeft(2, '0');
        formatted = '$d/$m/${dt.year}';
      }
    }
    return _ReviewAssetItem(
      id: json['id'] as String,
      type: (json['type'] as String?) ?? 'IMAGE',
      fileName: (json['originalFileName'] as String?) ?? (json['id'] as String),
      dateLabel: formatted,
    );
  }
}

class _ReviewHistoryEntry {
  const _ReviewHistoryEntry({required this.asset, required this.trashed});
  final _ReviewAssetItem asset;
  final bool trashed;
}

class PhotoReviewPage extends StatefulWidget {
  const PhotoReviewPage({super.key});

  @override
  State<PhotoReviewPage> createState() => _PhotoReviewPageState();
}

class _PhotoReviewPageState extends State<PhotoReviewPage> {
  final List<_ReviewAssetItem> _queue = [];
  final Set<String> _seenIds = {};
  final List<_ReviewHistoryEntry> _history = [];

  bool _loading = false;
  bool _busy = false;
  bool _includeVideos = false;
  String? _error;

  int _keptCount = 0;
  int _trashedCount = 0;

  double _dragOffsetX = 0;
  static const double _swipeThreshold = 95;

  String get _endpoint => (Store.tryGet(StoreKey.serverEndpoint) ?? '').replaceAll(RegExp(r'/+$'), '');
  String get _accessToken => Store.tryGet(StoreKey.accessToken) ?? '';

  Map<String, String> get _headers => {
        'Content-Type': 'application/json',
        if (_accessToken.isNotEmpty) 'Authorization': 'Bearer $_accessToken',
      };

  String _previewUrl(String assetId) => '$_endpoint/assets/$assetId/thumbnail?size=preview';

  @override
  void initState() {
    super.initState();
    _fetchBatch(reset: true);
  }

  Future<void> _fetchBatch({bool reset = false}) async {
    if (_loading) return;
    if (_endpoint.isEmpty) {
      setState(() => _error = 'No hay servidor activo configurado.');
      return;
    }

    setState(() {
      _loading = true;
      _error = null;
      if (reset) {
        _queue.clear();
        _seenIds.clear();
      }
    });

    try {
      final body = <String, dynamic>{'size': 30};
      if (!_includeVideos) {
        body['type'] = 'IMAGE';
      }
      final res = await http.post(
        Uri.parse('$_endpoint/search/random'),
        headers: _headers,
        body: jsonEncode(body),
      );
      if (res.statusCode < 200 || res.statusCode >= 300) {
        throw Exception('HTTP ${res.statusCode}');
      }
      final list = jsonDecode(res.body) as List<dynamic>;
      final fresh = <_ReviewAssetItem>[];
      for (final item in list) {
        final map = item as Map<String, dynamic>;
        if (map['isTrashed'] == true) continue;
        final id = map['id'] as String?;
        if (id == null || _seenIds.contains(id)) continue;
        _seenIds.add(id);
        fresh.add(_ReviewAssetItem.fromJson(map));
      }
      if (!mounted) return;
      setState(() {
        _queue.addAll(fresh);
      });
      _precacheNext();
    } catch (e) {
      if (!mounted) return;
      setState(() => _error = 'No se pudieron cargar fotos al azar: $e');
    } finally {
      if (mounted) {
        setState(() => _loading = false);
      }
    }
  }

  void _precacheNext() {
    if (!mounted || _queue.length < 2) return;
    final next = _queue[1];
    precacheImage(NetworkImage(_previewUrl(next.id), headers: _headers), context).catchError((_) {});
  }

  Future<void> _decide({required bool trash}) async {
    if (_busy || _queue.isEmpty) return;
    final asset = _queue.first;

    setState(() {
      _busy = true;
      _error = null;
      _dragOffsetX = 0;
      _queue.removeAt(0);
    });

    if (trash) {
      try {
        final req = http.Request('DELETE', Uri.parse('$_endpoint/assets'))
          ..headers.addAll(_headers)
          ..body = jsonEncode({'ids': [asset.id], 'force': false});
        final streamed = await req.send();
        if (streamed.statusCode < 200 || streamed.statusCode >= 300) {
          throw Exception('HTTP ${streamed.statusCode}');
        }
        if (mounted) {
          setState(() {
            _trashedCount++;
            _history.insert(0, _ReviewHistoryEntry(asset: asset, trashed: true));
            if (_history.length > 30) _history.removeLast();
          });
        }
      } catch (e) {
        if (mounted) {
          setState(() {
            _queue.insert(0, asset);
            _error = 'No se pudo enviar a papelera: $e';
          });
        }
      }
    } else {
      if (mounted) {
        setState(() {
          _keptCount++;
          _history.insert(0, _ReviewHistoryEntry(asset: asset, trashed: false));
          if (_history.length > 30) _history.removeLast();
        });
      }
    }

    if (mounted) {
      setState(() => _busy = false);
      _precacheNext();
      if (_queue.length < 8 && !_loading) {
        _fetchBatch(reset: false);
      }
    }
  }

  Future<void> _undoLast() async {
    if (_busy || _history.isEmpty) return;
    final last = _history.first;
    setState(() {
      _busy = true;
      _error = null;
    });

    try {
      if (last.trashed) {
        final res = await http.post(
          Uri.parse('$_endpoint/trash/restore/assets'),
          headers: _headers,
          body: jsonEncode({'ids': [last.asset.id]}),
        );
        if (res.statusCode < 200 || res.statusCode >= 300) {
          throw Exception('HTTP ${res.statusCode}');
        }
      }
      if (!mounted) return;
      setState(() {
        _history.removeAt(0);
        if (last.trashed) {
          _trashedCount = (_trashedCount - 1).clamp(0, 1 << 30);
        } else {
          _keptCount = (_keptCount - 1).clamp(0, 1 << 30);
        }
        _queue.insert(0, last.asset);
      });
    } catch (e) {
      if (!mounted) return;
      setState(() => _error = 'No se pudo deshacer: $e');
    } finally {
      if (mounted) {
        setState(() => _busy = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final current = _queue.isNotEmpty ? _queue.first : null;
    final ratio = (_dragOffsetX / _swipeThreshold).clamp(-1.0, 1.0);

    return Scaffold(
      appBar: AppBar(
        title: const Text('Aprobar fotos'),
        actions: [
          IconButton(
            tooltip: _includeVideos ? 'Solo fotos' : 'Incluir videos',
            icon: Icon(_includeVideos ? Icons.videocam_rounded : Icons.videocam_off_outlined),
            onPressed: () {
              setState(() => _includeVideos = !_includeVideos);
              _fetchBatch(reset: true);
            },
          ),
          IconButton(
            tooltip: 'Nuevo lote al azar',
            icon: const Icon(Icons.refresh_rounded),
            onPressed: () => _fetchBatch(reset: true),
          ),
        ],
      ),
      body: SafeArea(
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  const Text(
                    '← Papelera   ·   Conservar →',
                    style: TextStyle(fontSize: 12, fontWeight: FontWeight.w500),
                  ),
                  Row(
                    children: [
                      _StatBadge(label: 'OK: $_keptCount', color: Colors.green),
                      const SizedBox(width: 8),
                      _StatBadge(label: 'Papelera: $_trashedCount', color: Colors.redAccent),
                    ],
                  ),
                ],
              ),
            ),
            if (_error != null)
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
                child: Text(
                  _error!,
                  style: const TextStyle(color: Colors.redAccent, fontSize: 12),
                ),
              ),
            Expanded(
              child: Center(
                child: current == null
                    ? (_loading
                        ? const CircularProgressIndicator()
                        : Column(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              const Text('No hay más fotos en este lote.'),
                              const SizedBox(height: 12),
                              FilledButton.icon(
                                onPressed: () => _fetchBatch(reset: true),
                                icon: const Icon(Icons.refresh_rounded),
                                label: const Text('Cargar fotos al azar'),
                              ),
                            ],
                          ))
                    : Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
                        child: GestureDetector(
                          onHorizontalDragUpdate: (details) {
                            if (_busy) return;
                            setState(() => _dragOffsetX += details.delta.dx);
                          },
                          onHorizontalDragEnd: (_) {
                            if (_busy) return;
                            if (_dragOffsetX <= -_swipeThreshold) {
                              _decide(trash: true);
                            } else if (_dragOffsetX >= _swipeThreshold) {
                              _decide(trash: false);
                            } else {
                              setState(() => _dragOffsetX = 0);
                            }
                          },
                          child: Transform.translate(
                            offset: Offset(_dragOffsetX, 0),
                            child: Transform.rotate(
                              angle: _dragOffsetX * 0.0008,
                              child: ClipRRect(
                                borderRadius: BorderRadius.circular(24),
                                child: Stack(
                                  fit: StackFit.expand,
                                  children: [
                                    ColoredBox(
                                      color: Colors.black,
                                      child: Image.network(
                                        _previewUrl(current.id),
                                        headers: _headers,
                                        fit: BoxFit.contain,
                                        loadingBuilder: (context, child, progress) {
                                          if (progress == null) return child;
                                          return const Center(child: CircularProgressIndicator());
                                        },
                                        errorBuilder: (_, __, ___) => const Center(
                                          child: Icon(Icons.broken_image_outlined, size: 48, color: Colors.white54),
                                        ),
                                      ),
                                    ),
                                    if (current.isVideo)
                                      const Positioned(
                                        top: 14,
                                        left: 14,
                                        child: DecoratedBox(
                                          decoration: BoxDecoration(
                                            color: Colors.black54,
                                            borderRadius: BorderRadius.all(Radius.circular(8)),
                                          ),
                                          child: Padding(
                                            padding: EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                                            child: Row(
                                              mainAxisSize: MainAxisSize.min,
                                              children: [
                                                Icon(Icons.videocam_rounded, size: 16, color: Colors.white),
                                                SizedBox(width: 4),
                                                Text('Video', style: TextStyle(color: Colors.white, fontSize: 12)),
                                              ],
                                            ),
                                          ),
                                        ),
                                      ),
                                    if (ratio < -0.25)
                                      Positioned(
                                        top: 24,
                                        left: 20,
                                        child: Opacity(
                                          opacity: ratio.abs(),
                                          child: _SwipeStamp(text: 'PAPELERA', color: Colors.redAccent),
                                        ),
                                      ),
                                    if (ratio > 0.25)
                                      Positioned(
                                        top: 24,
                                        right: 20,
                                        child: Opacity(
                                          opacity: ratio.abs(),
                                          child: _SwipeStamp(text: 'CONSERVAR', color: Colors.greenAccent),
                                        ),
                                      ),
                                    Positioned(
                                      left: 0,
                                      right: 0,
                                      bottom: 0,
                                      child: Container(
                                        color: Colors.black.withAlpha(170),
                                        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
                                        child: Row(
                                          children: [
                                            Expanded(
                                              child: Text(
                                                current.fileName,
                                                maxLines: 1,
                                                overflow: TextOverflow.ellipsis,
                                                style: const TextStyle(color: Colors.white, fontSize: 12),
                                              ),
                                            ),
                                            if (current.dateLabel.isNotEmpty) ...[
                                              const SizedBox(width: 8),
                                              Text(
                                                current.dateLabel,
                                                style: const TextStyle(color: Colors.white70, fontSize: 12),
                                              ),
                                            ],
                                          ],
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(20, 8, 20, 20),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                children: [
                  FilledButton.icon(
                    onPressed: _busy || current == null ? null : () => _decide(trash: true),
                    style: FilledButton.styleFrom(
                      backgroundColor: Colors.redAccent,
                      foregroundColor: Colors.white,
                      padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
                    ),
                    icon: const Icon(Icons.delete_outline_rounded),
                    label: const Text('Papelera'),
                  ),
                  IconButton.outlined(
                    tooltip: 'Deshacer',
                    onPressed: _busy || _history.isEmpty ? null : _undoLast,
                    icon: const Icon(Icons.undo_rounded),
                  ),
                  FilledButton.icon(
                    onPressed: _busy || current == null ? null : () => _decide(trash: false),
                    style: FilledButton.styleFrom(
                      backgroundColor: Colors.green,
                      foregroundColor: Colors.white,
                      padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 14),
                    ),
                    icon: const Icon(Icons.check_rounded),
                    label: const Text('Conservar'),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _StatBadge extends StatelessWidget {
  const _StatBadge({required this.label, required this.color});
  final String label;
  final Color color;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
      decoration: BoxDecoration(
        color: color.withAlpha(35),
        borderRadius: BorderRadius.circular(8),
      ),
      child: Text(
        label,
        style: TextStyle(color: color, fontSize: 12, fontWeight: FontWeight.w600),
      ),
    );
  }
}

class _SwipeStamp extends StatelessWidget {
  const _SwipeStamp({required this.text, required this.color});
  final String text;
  final Color color;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
      decoration: BoxDecoration(
        color: Colors.black.withAlpha(150),
        border: Border.all(color: color, width: 3),
        borderRadius: BorderRadius.circular(12),
      ),
      child: Text(
        text,
        style: TextStyle(color: color, fontSize: 18, fontWeight: FontWeight.w900, letterSpacing: 1.2),
      ),
    );
  }
}
