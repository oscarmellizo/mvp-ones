import 'package:flutter/material.dart';
import 'package:flutter/foundation.dart';
import 'package:dio/dio.dart';
import 'package:provider/provider.dart';
import 'package:uuid/uuid.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/ui/ones_colors.dart';
import '../../../../core/ui/widgets/ones_card.dart';
import '../../../../core/ui/widgets/ones_search_field.dart';
import '../../adapters/api/event_templates_api_repository.dart';
import '../../domain/master_event_discovery.dart';
import '../events_controller.dart';
import '../discover_templates_controller.dart';
import 'create_event_page.dart';
import 'event_detail_page.dart';

class DiscoverPage extends StatefulWidget {
  const DiscoverPage({super.key});

  @override
  State<DiscoverPage> createState() => _DiscoverPageState();
}

class _DiscoverPageState extends State<DiscoverPage> {
  final _searchController = TextEditingController();

  String? _lastLanguage;
  List<MasterEventDiscoveryItem> _masterEvents = const [];
  final Map<String, String> _cloneIdempotencyKeys = {};
  final Set<String> _cloningMasterIds = {};
  String? _masterCursor;
  Object? _masterError;
  bool _masterLoading = false;

  static const Set<String> _discoverRequiredKeys = {
    'discover.search_templates',
    'discover.failed_load_templates',
    'discover.no_templates_found_for',
    'discover.public',
    'discover.status_label',
    'discover.frames_label',
    'discover.no_published_master_events',
    'discover.no_master_events_match',
    'discover.use_template_question',
    'discover.not_now',
    'discover.use_template',
  };

  String _formatError(Object error) {
    if (error is DioException) {
      final status = error.response?.statusCode;
      final data = error.response?.data;
      if (data is Map) {
        final code = data['code'] ?? data['error'];
        final msg = data['message'];
        return 'HTTP $status ${code ?? ''} ${msg ?? ''}'.trim();
      }
      if (data is String && data.trim().isNotEmpty) {
        return 'HTTP $status ${data.trim()}'.trim();
      }
      return 'HTTP $status ${error.message ?? 'Request failed'}'.trim();
    }
    return error.toString();
  }

  @override
  void initState() {
    super.initState();
    _lastLanguage = context.read<TranslationsService>().getCurrentLanguage();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !context.mounted) return;
      context.read<TranslationsService>().ensurePageTranslations(
        page: 'discover',
        requiredKeys: _discoverRequiredKeys,
      );
      final ctrl = context.read<DiscoverTemplatesController>();
      if (ctrl.templates.isEmpty && !ctrl.loading) {
        ctrl.load();
      }
      _loadMasterEvents();
    });
    _searchController.addListener(_onSearchChanged);
  }

  @override
  void dispose() {
    _searchController.removeListener(_onSearchChanged);
    _searchController.dispose();
    super.dispose();
  }

  void _onSearchChanged() => setState(() {});

  Future<void> _loadMasterEvents({bool loadMore = false}) async {
    if (_masterLoading || (loadMore && _masterCursor == null)) return;
    setState(() {
      _masterLoading = true;
      _masterError = null;
    });
    try {
      final page = await context.read<EventsController>().listMasterEvents(
        limit: 20,
        cursor: loadMore ? _masterCursor : null,
      );
      if (!mounted || !context.mounted) return;
      setState(() {
        _masterEvents = loadMore
            ? [..._masterEvents, ...page.items]
            : page.items;
        _masterCursor = page.nextCursor;
      });
    } catch (error) {
      if (!context.mounted) return;
      setState(() => _masterError = error);
    } finally {
      if (mounted) setState(() => _masterLoading = false);
    }
  }

  Future<void> _cloneMasterEvent(
    BuildContext context,
    MasterEventDiscoveryItem master,
  ) async {
    final key = _cloneIdempotencyKeys.putIfAbsent(
      master.eventId,
      () => const Uuid().v4(),
    );
    setState(() => _cloningMasterIds.add(master.eventId));
    try {
      final eventId = await context.read<EventsController>().createMasterClone(
        master.eventId,
        idempotencyKey: key,
      );
      _cloneIdempotencyKeys.remove(master.eventId);
      if (!context.mounted) return;
      Navigator.of(
        context,
      ).pushNamed(EventDetailPage.routeName, arguments: eventId);
    } catch (_) {
      if (!context.mounted) return;
      ScaffoldMessenger.of(context)
        ..clearSnackBars()
        ..showSnackBar(
          SnackBar(
            content: Text(
              context.read<TranslationsService>().translate(
                'discover.master_clone_failed',
                fallback:
                    'No se pudo crear tu evento privado. Intenta de nuevo.',
              ),
            ),
          ),
        );
    } finally {
      if (mounted) {
        setState(() => _cloningMasterIds.remove(master.eventId));
      }
    }
  }

  Widget _masterEventsSection(
    BuildContext context,
    TranslationsService translations,
    List<MasterEventDiscoveryItem> events,
  ) {
    if (_masterLoading && _masterEvents.isEmpty) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 18),
        child: Center(child: CircularProgressIndicator()),
      );
    }
    if (_masterError != null && _masterEvents.isEmpty) {
      return OnesCard(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              translations.translate(
                'discover.master_events_failed',
                fallback: 'No se pudieron cargar las carreras oficiales.',
              ),
            ),
            TextButton(
              onPressed: _masterLoading ? null : () => _loadMasterEvents(),
              child: Text(
                translations.translate('common.retry', fallback: 'Reintentar'),
              ),
            ),
          ],
        ),
      );
    }
    if (events.isEmpty) {
      final hasSearch = _searchController.text.trim().isNotEmpty;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Padding(
            padding: const EdgeInsets.only(bottom: 10, top: 4),
            child: Text(
              translations.translate(
                'discover.master_events_title',
                fallback: 'Carreras oficiales',
              ),
              style: const TextStyle(
                color: OnesColors.black,
                fontSize: 19,
                fontWeight: FontWeight.w900,
              ),
            ),
          ),
          OnesCard(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  translations.translate(
                    hasSearch
                        ? 'discover.no_master_events_match'
                        : 'discover.no_published_master_events',
                    fallback: hasSearch
                        ? 'No hay carreras oficiales que coincidan con esta búsqueda.'
                        : 'No hay carreras oficiales publicadas por el momento.',
                  ),
                ),
                TextButton(
                  onPressed: _masterLoading ? null : () => _loadMasterEvents(),
                  child: Text(
                    translations.translate(
                      'common.retry',
                      fallback: 'Actualizar',
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      );
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.only(bottom: 10, top: 4),
          child: Text(
            translations.translate(
              'discover.master_events_title',
              fallback: 'Carreras oficiales',
            ),
            style: const TextStyle(
              color: OnesColors.black,
              fontSize: 19,
              fontWeight: FontWeight.w900,
            ),
          ),
        ),
        ...events.map(
          (event) => Padding(
            padding: const EdgeInsets.only(bottom: 10),
            child: _MasterEventCard(
              event: event,
              loading: _cloningMasterIds.contains(event.eventId),
              onClone: () => _cloneMasterEvent(context, event),
            ),
          ),
        ),
        if (_masterCursor != null)
          Center(
            child: TextButton(
              onPressed: _masterLoading
                  ? null
                  : () => _loadMasterEvents(loadMore: true),
              child: Text(
                _masterLoading
                    ? translations.translate(
                        'common.loading',
                        fallback: 'Cargando...',
                      )
                    : translations.translate(
                        'discover.load_more',
                        fallback: 'Ver más',
                      ),
              ),
            ),
          ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final ctrl = context.watch<DiscoverTemplatesController>();
    final t = context.watch<TranslationsService>();

    final lang = t.getCurrentLanguage();
    if (_lastLanguage != lang) {
      _lastLanguage = lang;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        context.read<TranslationsService>().ensurePageTranslations(
          page: 'discover',
          requiredKeys: _discoverRequiredKeys,
        );
      });
    }
    final q = _searchController.text.trim().toLowerCase();
    final items = ctrl.templates;
    final filtered = items
        .where((t) {
          if (q.isEmpty) return true;
          return t.name.toLowerCase().contains(q);
        })
        .toList(growable: false);
    final filteredMasters = _masterEvents
        .where((event) {
          if (q.isEmpty) return true;
          return event.title.toLowerCase().contains(q) ||
              event.location.toLowerCase().contains(q);
        })
        .toList(growable: false);

    return Scaffold(
      backgroundColor: OnesColors.surfaceWarm,
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.fromLTRB(16, 14, 16, 120),
          children: [
            OnesSearchField(
              controller: _searchController,
              hintText: t.translate(
                'discover.search_events_and_templates',
                fallback: 'Buscar carreras y plantillas',
              ),
            ),
            const SizedBox(height: 14),
            _masterEventsSection(context, t, filteredMasters),
            const SizedBox(height: 8),
            if (ctrl.loading && items.isEmpty)
              const Center(child: CircularProgressIndicator())
            else if (ctrl.error != null && items.isEmpty)
              OnesCard(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      t.translate('discover.failed_load_templates'),
                      style: TextStyle(
                        color: OnesColors.black.withOpacity(0.6),
                      ),
                    ),
                    if (kDebugMode) ...[
                      const SizedBox(height: 6),
                      Text(
                        _formatError(ctrl.error!),
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          color: OnesColors.danger,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ],
                  ],
                ),
              )
            else ...[
              if (filtered.isEmpty && q.isNotEmpty)
                OnesCard(
                  child: Text(
                    '${t.translate('discover.no_templates_found_for')} "$q".',
                    style: TextStyle(color: OnesColors.black.withOpacity(0.6)),
                  ),
                )
              else if (filtered.isNotEmpty)
                ...filtered.map(
                  (t) => Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: _TemplateCard(
                      template: t,
                      onTap: () => _openTemplate(context, t),
                    ),
                  ),
                ),
            ],
          ],
        ),
      ),
    );
  }

  Future<void> _openTemplate(BuildContext context, EventTemplate template) {
    return showModalBottomSheet(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (ctx) {
        return _TemplateDetailsSheet(
          template: template,
          onUseTemplate: () {
            Navigator.of(ctx).pop();
            Navigator.of(context).push(
              MaterialPageRoute(
                builder: (_) => CreateEventPage(
                  initialTitle: template.name,
                  initialLocation: null,
                  initialStartDate: null,
                  initialStartTime: null,
                  initialEndDate: null,
                  initialEndTime: null,
                  initialFrameIds: template.frameIds,
                ),
              ),
            );
          },
        );
      },
    );
  }
}

class _MasterEventCard extends StatelessWidget {
  final MasterEventDiscoveryItem event;
  final bool loading;
  final VoidCallback onClone;

  const _MasterEventCard({
    required this.event,
    required this.loading,
    required this.onClone,
  });

  @override
  Widget build(BuildContext context) {
    final t = context.watch<TranslationsService>();
    final date = MaterialLocalizations.of(
      context,
    ).formatMediumDate(event.startAt.toLocal());
    return OnesCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const CircleAvatar(
                backgroundColor: OnesColors.green,
                child: Icon(Icons.directions_run, color: OnesColors.white),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      event.title,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        color: OnesColors.black,
                        fontSize: 16,
                        fontWeight: FontWeight.w900,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      t.translate(
                        'discover.official_event',
                        fallback: 'Evento oficial de Ones',
                      ),
                      style: const TextStyle(
                        color: OnesColors.purpleDark,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          Wrap(
            spacing: 14,
            runSpacing: 8,
            children: [
              _MasterEventFact(icon: Icons.calendar_today, text: date),
              _MasterEventFact(
                icon: Icons.place_outlined,
                text: event.location,
              ),
            ],
          ),
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: OnesColors.surfaceWarm,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Row(
              children: [
                const Icon(
                  Icons.local_offer_outlined,
                  color: OnesColors.purpleDark,
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        event.packageName,
                        style: const TextStyle(fontWeight: FontWeight.w800),
                      ),
                      Text('${event.packagePrice} ${event.packageCurrency}'),
                    ],
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 12),
          SizedBox(
            width: double.infinity,
            child: FilledButton.icon(
              onPressed: loading ? null : onClone,
              icon: loading
                  ? const SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.add),
              label: Text(
                t.translate(
                  'discover.create_private_event',
                  fallback: 'Crear mi evento privado',
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class _MasterEventFact extends StatelessWidget {
  final IconData icon;
  final String text;

  const _MasterEventFact({required this.icon, required this.text});

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(icon, size: 16, color: OnesColors.black.withOpacity(0.6)),
        const SizedBox(width: 5),
        Text(
          text.isEmpty ? '-' : text,
          style: TextStyle(color: OnesColors.black.withOpacity(0.7)),
        ),
      ],
    );
  }
}

class _TemplateCard extends StatelessWidget {
  final EventTemplate template;
  final VoidCallback onTap;

  const _TemplateCard({required this.template, required this.onTap});

  @override
  Widget build(BuildContext context) {
    final t = context.watch<TranslationsService>();
    return InkWell(
      onTap: onTap,
      borderRadius: const BorderRadius.all(Radius.circular(12)),
      child: Ink(
        padding: const EdgeInsets.all(12),
        decoration: const BoxDecoration(
          color: OnesColors.white,
          borderRadius: const BorderRadius.all(Radius.circular(12)),
        ),
        child: Row(
          children: [
            ClipRRect(
              borderRadius: const BorderRadius.all(Radius.circular(12)),
              child: Container(
                width: 56,
                height: 56,
                color: OnesColors.surfaceMuted,
                child: const Icon(Icons.event, color: OnesColors.purpleDark),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    template.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(
                      fontWeight: FontWeight.w900,
                      fontSize: 16,
                    ),
                  ),
                  const SizedBox(height: 6),
                  Row(
                    children: [
                      Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 10,
                          vertical: 6,
                        ),
                        decoration: BoxDecoration(
                          color: OnesColors.green.withOpacity(0.25),
                          borderRadius: const BorderRadius.all(
                            Radius.circular(12),
                          ),
                        ),
                        child: Text(
                          t.translate('discover.public'),
                          style: TextStyle(
                            fontWeight: FontWeight.w900,
                            color: OnesColors.purpleDark,
                            fontSize: 12,
                          ),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Text(
                          '${template.status} • ${template.frameIds.length} frame${template.frameIds.length == 1 ? '' : 's'}',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(
                            color: OnesColors.black.withOpacity(0.55),
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            const Icon(Icons.chevron_right),
          ],
        ),
      ),
    );
  }
}

class _TemplateDetailsSheet extends StatelessWidget {
  final EventTemplate template;
  final VoidCallback onUseTemplate;

  const _TemplateDetailsSheet({
    required this.template,
    required this.onUseTemplate,
  });

  @override
  Widget build(BuildContext context) {
    final t = context.watch<TranslationsService>();
    return DraggableScrollableSheet(
      initialChildSize: 0.62,
      minChildSize: 0.40,
      maxChildSize: 0.90,
      builder: (context, scrollController) {
        return Container(
          decoration: BoxDecoration(
            color: OnesColors.white,
            borderRadius: const BorderRadius.all(Radius.circular(12)),
          ),
          child: ListView(
            controller: scrollController,
            padding: const EdgeInsets.fromLTRB(16, 10, 16, 16),
            children: [
              Center(
                child: Container(
                  width: 44,
                  height: 5,
                  decoration: BoxDecoration(
                    color: OnesColors.black.withOpacity(0.12),
                    borderRadius: const BorderRadius.all(Radius.circular(12)),
                  ),
                ),
              ),
              const SizedBox(height: 14),
              ClipRRect(
                borderRadius: const BorderRadius.all(Radius.circular(12)),
                child: Container(
                  height: 160,
                  color: OnesColors.surfaceMuted,
                  child: const Icon(
                    Icons.event,
                    size: 80,
                    color: OnesColors.purpleDark,
                  ),
                ),
              ),
              const SizedBox(height: 14),
              Text(
                template.name,
                style: const TextStyle(
                  fontWeight: FontWeight.w900,
                  fontSize: 20,
                ),
              ),
              const SizedBox(height: 10),
              _InfoRow(
                label: t.translate('discover.status_label'),
                value: template.status,
              ),
              _InfoRow(
                label: t.translate('discover.frames_label'),
                value:
                    '${template.frameIds.length} frame${template.frameIds.length == 1 ? '' : 's'}',
              ),
              const SizedBox(height: 12),
              if (template.frames.isNotEmpty)
                Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: template.frames.map((f) {
                    final hasVertical =
                        f.verticalUrl != null && f.verticalUrl!.isNotEmpty;
                    final hasHorizontal =
                        f.horizontalUrl != null && f.horizontalUrl!.isNotEmpty;
                    if (!hasVertical && !hasHorizontal) {
                      return const SizedBox.shrink();
                    }
                    return Padding(
                      padding: const EdgeInsets.only(bottom: 12),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          if (f.name != null && f.name!.isNotEmpty) ...[
                            Text(
                              f.name!,
                              style: const TextStyle(
                                fontWeight: FontWeight.w800,
                              ),
                            ),
                            const SizedBox(height: 6),
                          ],
                          Row(
                            children: [
                              if (hasVertical)
                                Expanded(
                                  child: AspectRatio(
                                    aspectRatio: 9 / 16,
                                    child: ClipRRect(
                                      borderRadius: const BorderRadius.all(
                                        Radius.circular(12),
                                      ),
                                      child: Image.network(
                                        f.verticalUrl!,
                                        fit: BoxFit.cover,
                                      ),
                                    ),
                                  ),
                                ),
                              if (hasVertical && hasHorizontal)
                                const SizedBox(width: 8),
                              if (hasHorizontal)
                                Expanded(
                                  child: AspectRatio(
                                    aspectRatio: 16 / 9,
                                    child: ClipRRect(
                                      borderRadius: const BorderRadius.all(
                                        Radius.circular(12),
                                      ),
                                      child: Image.network(
                                        f.horizontalUrl!,
                                        fit: BoxFit.cover,
                                      ),
                                    ),
                                  ),
                                ),
                            ],
                          ),
                        ],
                      ),
                    );
                  }).toList(),
                ),
              const SizedBox(height: 16),
              Text(
                t.translate('discover.use_template_question'),
                style: const TextStyle(fontWeight: FontWeight.w900),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton(
                      onPressed: () => Navigator.of(context).pop(),
                      style: OutlinedButton.styleFrom(
                        padding: const EdgeInsets.symmetric(vertical: 12),
                        shape: const RoundedRectangleBorder(
                          borderRadius: const BorderRadius.all(
                            Radius.circular(12),
                          ),
                        ),
                      ),
                      child: Text(t.translate('discover.not_now')),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: FilledButton(
                      onPressed: onUseTemplate,
                      style: FilledButton.styleFrom(
                        backgroundColor: OnesColors.purpleMid,
                        foregroundColor: OnesColors.white,
                        padding: const EdgeInsets.symmetric(vertical: 12),
                        shape: const RoundedRectangleBorder(
                          borderRadius: const BorderRadius.all(
                            Radius.circular(12),
                          ),
                        ),
                      ),
                      child: Text(
                        t.translate('discover.use_template'),
                        style: const TextStyle(fontWeight: FontWeight.w900),
                      ),
                    ),
                  ),
                ],
              ),
            ],
          ),
        );
      },
    );
  }
}

class _InfoRow extends StatelessWidget {
  final String label;
  final String value;

  const _InfoRow({required this.label, required this.value});

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: Row(
        children: [
          Expanded(
            child: Text(
              label,
              style: TextStyle(
                color: Colors.black.withOpacity(0.55),
                fontWeight: FontWeight.w700,
              ),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Text(
              value,
              textAlign: TextAlign.right,
              style: const TextStyle(fontWeight: FontWeight.w800),
            ),
          ),
        ],
      ),
    );
  }
}
