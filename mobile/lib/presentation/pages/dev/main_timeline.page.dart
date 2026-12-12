import 'dart:async';

import 'package:auto_route/auto_route.dart';
import 'package:flutter/material.dart';
import 'package:hooks_riverpod/hooks_riverpod.dart';
import 'package:immich_mobile/data/store.dart';
import 'package:immich_mobile/extensions/build_context_extensions.dart';
import 'package:immich_mobile/extensions/string_extensions.dart';
import 'package:immich_mobile/presentation/pages/photo_review.page.dart';
import 'package:immich_mobile/presentation/widgets/feature_message/feature_message_dialog.widget.dart';
import 'package:immich_mobile/presentation/widgets/images/remote_image_provider.dart';
import 'package:immich_mobile/presentation/widgets/memory/memory_lane.widget.dart';
import 'package:immich_mobile/presentation/widgets/timeline/timeline.widget.dart';
import 'package:immich_mobile/providers/feature_message.provider.dart';
import 'package:immich_mobile/providers/infrastructure/memory.provider.dart';
import 'package:immich_mobile/routing/router.dart';
import 'package:immich_mobile/utils/image_url_builder.dart';
import 'package:immich_mobile/widgets/common/immich_sliver_app_bar.dart';

@RoutePage()
class MainTimelinePage extends ConsumerStatefulWidget {
  const MainTimelinePage({super.key});

  @override
  ConsumerState<MainTimelinePage> createState() => _MainTimelinePageState();
}

class _MainTimelinePageState extends ConsumerState<MainTimelinePage> {
  bool _groupByPerson = false;
  String _personQuery = '';
  bool _onlyNamed = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      if (!mounted) {
        return;
      }
      final service = ref.read(featureMessageServiceProvider);
      if (!service.shouldShow()) {
        return;
      }

      await service.markSeen();
      if (!mounted) {
        return;
      }

      await showFeatureMessageDialog(context);
    });
  }

  Widget _buildModeBar(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(12, 8, 12, 6),
      child: Row(
        children: [
          ChoiceChip(
            avatar: const Icon(Icons.calendar_month_outlined, size: 16),
            label: const Text('Por fecha'),
            selected: !_groupByPerson,
            onSelected: (_) {
              if (_groupByPerson) {
                setState(() => _groupByPerson = false);
              }
            },
          ),
          const SizedBox(width: 8),
          ChoiceChip(
            avatar: const Icon(Icons.people_outline_rounded, size: 16),
            label: const Text('Por persona'),
            selected: _groupByPerson,
            onSelected: (_) {
              if (!_groupByPerson) {
                setState(() => _groupByPerson = true);
              }
            },
          ),
          const Spacer(),
          ActionChip(
            avatar: const Icon(Icons.style_outlined, size: 16),
            label: const Text('Aprobar'),
            onPressed: () {
              Navigator.of(context).push(
                MaterialPageRoute<void>(builder: (_) => const PhotoReviewPage()),
              );
            },
          ),
        ],
      ),
    );
  }

  Widget _buildGroupedByPerson(BuildContext context) {
    final peopleAsync = ref.watch(Store.people.all());

    return Scaffold(
      body: CustomScrollView(
        slivers: [
          const ImmichSliverAppBar(snap: false, floating: true, pinned: true, showUploadButton: false),
          SliverToBoxAdapter(child: _buildModeBar(context)),
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(12, 4, 12, 8),
              child: Row(
                children: [
                  Expanded(
                    child: TextField(
                      decoration: InputDecoration(
                        hintText: 'Buscar persona...',
                        prefixIcon: const Icon(Icons.search, size: 20),
                        isDense: true,
                        contentPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
                        border: OutlineInputBorder(borderRadius: BorderRadius.circular(14)),
                      ),
                      onChanged: (v) => setState(() => _personQuery = v),
                    ),
                  ),
                  const SizedBox(width: 8),
                  FilterChip(
                    label: const Text('Con nombre'),
                    selected: _onlyNamed,
                    onSelected: (v) => setState(() => _onlyNamed = v),
                  ),
                ],
              ),
            ),
          ),
          peopleAsync.when(
            data: (people) {
              final q = _personQuery.trim().toLowerCase().removeDiacritics();
              final filtered = people.where((p) {
                if (_onlyNamed && p.name.trim().isEmpty) return false;
                if (q.isEmpty) return true;
                return p.name.toLowerCase().removeDiacritics().contains(q);
              }).toList();

              if (filtered.isEmpty) {
                return SliverFillRemaining(
                  hasScrollBody: false,
                  child: Center(
                    child: Text(
                      people.isEmpty ? 'No se han detectado personas todavía.' : 'No hay coincidencias.',
                      style: context.textTheme.bodyMedium,
                    ),
                  ),
                );
              }

              return SliverPadding(
                padding: const EdgeInsets.fromLTRB(12, 8, 12, 24),
                sliver: SliverGrid(
                  gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                    crossAxisCount: 3,
                    childAspectRatio: 0.82,
                    mainAxisSpacing: 12,
                    crossAxisSpacing: 10,
                  ),
                  delegate: SliverChildBuilderDelegate(
                    (context, index) {
                      final person = filtered[index];
                      return InkWell(
                        borderRadius: BorderRadius.circular(16),
                        onTap: () {
                          unawaited(context.pushRoute(PersonRoute(person: person)));
                        },
                        child: Column(
                          children: [
                            Expanded(
                              child: AspectRatio(
                                aspectRatio: 1,
                                child: Material(
                                  shape: const CircleBorder(),
                                  elevation: 2,
                                  child: CircleAvatar(
                                    key: ValueKey(person.id),
                                    backgroundImage: RemoteImageProvider(
                                      url: getFaceThumbnailUrl(person.id, updatedAt: person.updatedAt),
                                    ),
                                  ),
                                ),
                              ),
                            ),
                            const SizedBox(height: 6),
                            Text(
                              person.name.trim().isEmpty ? 'Sin nombre' : person.name.trim(),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: context.textTheme.bodySmall?.copyWith(fontWeight: FontWeight.w600),
                            ),
                          ],
                        ),
                      );
                    },
                    childCount: filtered.length,
                  ),
                ),
              );
            },
            error: (err, _) => SliverFillRemaining(
              hasScrollBody: false,
              child: Center(child: Text('Error cargando personas: $err')),
            ),
            loading: () => const SliverFillRemaining(
              hasScrollBody: false,
              child: Center(child: CircularProgressIndicator()),
            ),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (_groupByPerson) {
      return _buildGroupedByPerson(context);
    }

    final hasMemories = ref.watch(memoryLaneProvider.select((state) => state.value?.isNotEmpty ?? false));
    return Timeline(
      topSliverWidget: SliverToBoxAdapter(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            _buildModeBar(context),
            const MemoryLane(),
          ],
        ),
      ),
      topSliverWidgetHeight: (hasMemories ? 200 : 0) + 56,
      showStorageIndicator: true,
    );
  }
}
