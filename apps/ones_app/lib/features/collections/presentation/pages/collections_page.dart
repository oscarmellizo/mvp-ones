import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/ui/ones_colors.dart';
import '../../../../core/ui/widgets/ones_empty_state.dart';
import '../../../../core/ui/widgets/ones_search_field.dart';
import '../../../tutorial/presentation/tutorial_keys.dart';
import '../../domain/collection.dart';
import '../collections_controller.dart';
import 'collection_detail_page.dart';
import 'create_collection_page.dart';

class CollectionsPage extends StatefulWidget {
  const CollectionsPage({super.key});

  @override
  State<CollectionsPage> createState() => _CollectionsPageState();
}

class _CollectionsPageState extends State<CollectionsPage> {
  final TextEditingController _search = TextEditingController();

  @override
  void initState() {
    super.initState();
    _search.addListener(_refresh);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) context.read<CollectionsController>().refresh();
    });
  }

  @override
  void dispose() {
    _search
      ..removeListener(_refresh)
      ..dispose();
    super.dispose();
  }

  void _refresh() => setState(() {});

  Future<void> _create() async {
    await Navigator.of(context).push(
      MaterialPageRoute<void>(builder: (_) => const CreateCollectionPage()),
    );
    if (mounted) context.read<CollectionsController>().refresh();
  }

  Future<void> _toggleFavorite(
    BuildContext context,
    OnesCollection collection,
  ) async {
    try {
      await context.read<CollectionsController>().toggleFavorite(collection);
    } catch (_) {
      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content:
              Text('No pudimos actualizar tus favoritas. Intenta de nuevo.'),
        ),
      );
    }
  }

  void _openCollection(OnesCollection collection) {
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => CollectionDetailPage(collection: collection),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final controller = context.watch<CollectionsController>();
    final translations = context.watch<TranslationsService>();
    final language = translations.getCurrentLanguage();
    final query = _search.text.trim().toLowerCase();
    final byId = <String, OnesCollection>{
      for (final collection in controller.favorites)
        collection.id: collection.copyWithFavorite(true),
    };
    for (final collection in controller.collections) {
      byId.putIfAbsent(collection.id, () => collection);
    }
    final filtered = byId.values.where((collection) {
      if (query.isEmpty) return true;
      return collection.name.toLowerCase().contains(query) ||
          (collection.description ?? '').toLowerCase().contains(query) ||
          collection.type.label(language).toLowerCase().contains(query);
    }).toList()
      ..sort((a, b) {
        return b.updatedAt.compareTo(a.updatedAt);
      });
    final favoriteCollections =
        filtered.where((collection) => collection.isFavorite).toList();
    final otherCollections =
        filtered.where((collection) => !collection.isFavorite).toList();

    return ColoredBox(
      color: OnesColors.surfaceWarm,
      child: SafeArea(
        top: false,
        child: RefreshIndicator(
          onRefresh: controller.refresh,
          child: ListView(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
            children: [
              OnesSearchField(
                key: TutorialKeys.homeCollectionsSearch,
                controller: _search,
                hintText: translations.translate(
                  'collections.search',
                  fallback: 'Buscar colecciones',
                ),
                borderRadius: BorderRadius.circular(14),
                contentPadding:
                    const EdgeInsets.symmetric(horizontal: 16, vertical: 13),
                prefixIcon: const Icon(Icons.search),
                suffixIcon: query.isEmpty
                    ? null
                    : IconButton(
                        onPressed: _search.clear,
                        icon: const Icon(Icons.close, size: 18),
                        tooltip: translations.translate(
                          'common.clear',
                          fallback: 'Limpiar',
                        ),
                      ),
              ),
              const SizedBox(height: 18),
              if (controller.loading &&
                  controller.collections.isEmpty &&
                  controller.favorites.isEmpty)
                const Center(
                  child: Padding(
                    padding: EdgeInsets.all(40),
                    child: CircularProgressIndicator(),
                  ),
                )
              else if (controller.error != null &&
                  controller.collections.isEmpty &&
                  controller.favorites.isEmpty)
                OnesEmptyState(
                  icon: Icons.cloud_off_outlined,
                  title: translations.translate(
                    'collections.load_error',
                    fallback: 'No pudimos cargar tus colecciones',
                  ),
                  action: FilledButton.tonal(
                    onPressed: controller.refresh,
                    child: Text(translations.translate(
                      'common.retry',
                      fallback: 'Reintentar',
                    )),
                  ),
                )
              else if (filtered.isEmpty)
                OnesEmptyState(
                  icon: query.isEmpty
                      ? Icons.collections_bookmark_outlined
                      : Icons.search_off_outlined,
                  title: query.isEmpty
                      ? translations.translate(
                          'collections.empty_title',
                          fallback: 'Tus recuerdos empiezan aquí',
                        )
                      : translations.translate(
                          'collections.no_results',
                          fallback: 'No encontramos esa colección',
                        ),
                  message: query.isEmpty
                      ? translations.translate(
                          'collections.empty_message',
                          fallback:
                              'Crea un espacio para reunir fotos con las personas que elijas.',
                        )
                      : null,
                  action: query.isEmpty
                      ? FilledButton.icon(
                          onPressed: _create,
                          icon: const Icon(Icons.add),
                          label: Text(translations.translate(
                            'collections.create',
                            fallback: 'Crear colección',
                          )),
                        )
                      : null,
                )
              else if (query.isNotEmpty) ...[
                ...filtered.map(
                  (collection) => Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: _CollectionCard(
                      collection: collection,
                      language: language,
                      onFavorite: () => _toggleFavorite(context, collection),
                      onTap: () => Navigator.of(context).push(
                        MaterialPageRoute<void>(
                          builder: (_) =>
                              CollectionDetailPage(collection: collection),
                        ),
                      ),
                    ),
                  ),
                ),
                if (controller.hasMore || controller.loadingMore)
                  Center(
                    child: TextButton(
                      onPressed:
                          controller.loadingMore ? null : controller.loadMore,
                      child: Text(controller.loadingMore
                          ? 'Cargando…'
                          : 'Cargar más resultados'),
                    ),
                  ),
              ] else ...[
                if (favoriteCollections.isEmpty)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 18),
                    child: Text(
                      translations.translate(
                        'collections.favorite_hint',
                        fallback:
                            'Marca la estrella de una colección para tenerla siempre a mano.',
                      ),
                      style: const TextStyle(color: OnesColors.inkSoft),
                    ),
                  )
                else ...[
                  _SectionTitle(
                    title: translations.translate(
                      'collections.favorites',
                      fallback: 'Favoritas',
                    ),
                    count: favoriteCollections.length,
                  ),
                  const SizedBox(height: 10),
                  SizedBox(
                    height: 238,
                    child: ListView.separated(
                      scrollDirection: Axis.horizontal,
                      itemCount: favoriteCollections.length,
                      separatorBuilder: (_, __) => const SizedBox(width: 12),
                      itemBuilder: (context, index) {
                        final collection = favoriteCollections[index];
                        return SizedBox(
                          width: 280,
                          child: _CollectionCard(
                            collection: collection,
                            language: language,
                            large: true,
                            onFavorite: () =>
                                _toggleFavorite(context, collection),
                            onTap: () => _openCollection(collection),
                          ),
                        );
                      },
                    ),
                  ),
                  const SizedBox(height: 22),
                ],
                _SectionTitle(
                  title: translations.translate(
                    'collections.others',
                    fallback: 'Otras colecciones',
                  ),
                  count: otherCollections.length,
                ),
                const SizedBox(height: 10),
                ...otherCollections.map(
                  (collection) => Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: _CollectionCard(
                      collection: collection,
                      language: language,
                      onFavorite: () => _toggleFavorite(context, collection),
                      onTap: () => _openCollection(collection),
                    ),
                  ),
                ),
                if (controller.hasMore || controller.loadingMore)
                  Center(
                    child: Padding(
                      padding: const EdgeInsets.only(top: 10),
                      child: OutlinedButton(
                        onPressed:
                            controller.loadingMore ? null : controller.loadMore,
                        child: Text(controller.loadingMore
                            ? translations.translate(
                                'common.loading',
                                fallback: 'Cargando…',
                              )
                            : translations.translate(
                                'common.see_more',
                                fallback: 'Cargar más',
                              )),
                      ),
                    ),
                  ),
              ],
              if (controller.error != null && controller.collections.isNotEmpty)
                Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Text(
                    translations.translate(
                      'collections.refresh_error',
                      fallback: 'No se pudieron actualizar las colecciones.',
                    ),
                    style: const TextStyle(color: OnesColors.danger),
                    textAlign: TextAlign.center,
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _CollectionCard extends StatelessWidget {
  final OnesCollection collection;
  final String language;
  final VoidCallback onTap;
  final VoidCallback onFavorite;
  final bool large;

  const _CollectionCard({
    required this.collection,
    required this.language,
    required this.onTap,
    required this.onFavorite,
    this.large = false,
  });

  @override
  Widget build(BuildContext context) {
    return Material(
      color: OnesColors.white,
      borderRadius: BorderRadius.circular(20),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(20),
        child: Container(
          constraints: BoxConstraints(minHeight: large ? 148 : 112),
          padding: EdgeInsets.all(large ? 18 : 14),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(20),
            border: Border.all(color: OnesColors.surfaceMuted),
          ),
          child: Row(
            children: [
              Container(
                width: large ? 96 : 72,
                height: large ? 96 : 72,
                decoration: BoxDecoration(
                  color: OnesColors.white,
                  borderRadius: BorderRadius.circular(18),
                ),
                clipBehavior: Clip.antiAlias,
                child: collection.coverUrl == null
                    ? _CollectionCoverFallback(type: collection.type)
                    : Image.network(
                        collection.coverUrl!,
                        fit: BoxFit.cover,
                        errorBuilder: (_, __, ___) =>
                            _CollectionCoverFallback(type: collection.type),
                      ),
              ),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Text(
                      collection.name,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: OnesColors.purpleDeep,
                        fontSize: 16,
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                    const SizedBox(height: 5),
                    Row(
                      children: [
                        Icon(
                          collection.type == CollectionType.private
                              ? Icons.lock_outline
                              : _collectionTypeIcon(collection.type),
                          size: 15,
                          color: OnesColors.inkSoft,
                        ),
                        const SizedBox(width: 5),
                        Expanded(
                          child: Text(
                            collection.type.label(language),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              color: OnesColors.inkSoft,
                              fontSize: 13,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 8),
              Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  IconButton(
                    onPressed: onFavorite,
                    tooltip: collection.isFavorite
                        ? 'Quitar de favoritas'
                        : 'Agregar a favoritas',
                    icon: Icon(
                      collection.isFavorite ? Icons.star : Icons.star_outline,
                      color: OnesColors.purpleMid,
                    ),
                    constraints:
                        const BoxConstraints.tightFor(width: 48, height: 48),
                  ),
                  const Icon(Icons.chevron_right, color: OnesColors.inkSoft),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  final String title;
  final int count;

  const _SectionTitle({required this.title, required this.count});

  @override
  Widget build(BuildContext context) => Row(
        children: [
          Expanded(
            child: Text(
              title,
              style: const TextStyle(
                color: OnesColors.purpleDeep,
                fontSize: 19,
                fontWeight: FontWeight.w800,
              ),
            ),
          ),
          Text(
            '$count',
            style: const TextStyle(
              color: OnesColors.inkSoft,
              fontWeight: FontWeight.w700,
            ),
          ),
        ],
      );
}

class _CollectionCoverFallback extends StatelessWidget {
  final CollectionType type;

  const _CollectionCoverFallback({required this.type});

  @override
  Widget build(BuildContext context) => ColoredBox(
        color: OnesColors.surfaceWarm,
        child: Center(
          child: Icon(
            _collectionTypeIcon(type),
            color: OnesColors.purpleMid,
            size: 30,
          ),
        ),
      );
}

IconData _collectionTypeIcon(CollectionType type) => switch (type) {
      CollectionType.private => Icons.lock_outline,
      CollectionType.couple => Icons.favorite_border,
      CollectionType.family => Icons.family_restroom,
      CollectionType.friends => Icons.groups_outlined,
      CollectionType.pets => Icons.pets,
      CollectionType.travel => Icons.flight_takeoff,
      CollectionType.home => Icons.home_outlined,
      CollectionType.projects => Icons.work_outline,
      CollectionType.other => Icons.collections_bookmark_outlined,
    };
