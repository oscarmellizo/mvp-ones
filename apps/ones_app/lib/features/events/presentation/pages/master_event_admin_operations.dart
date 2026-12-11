import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../domain/master_event_discovery.dart';
import '../../domain/master_events_repository.dart';
import '../events_controller.dart';
import 'master_event_error_text.dart';

class MasterEventAdminOperations extends StatefulWidget {
  final String eventId;

  const MasterEventAdminOperations({super.key, required this.eventId});

  @override
  State<MasterEventAdminOperations> createState() =>
      _MasterEventAdminOperationsState();
}

class _MasterEventAdminOperationsState
    extends State<MasterEventAdminOperations> {
  String _requestStatus = 'PENDING';
  List<MasterPackageRequest> _requests = const [];
  List<MasterBibDetection> _detections = const [];
  List<MasterAuditEntry> _audit = const [];
  Map<String, String> _auditFilters = const {};
  String? _requestCursor;
  String? _requestsError;
  String? _detectionCursor;
  String? _auditCursor;
  String? _backfillCursor;
  bool _loadingRequests = false;
  bool _loadingDetections = false;
  bool _loadingAudit = false;
  bool _backfilling = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _refresh());
  }

  Future<void> _refresh() async {
    await Future.wait([_loadRequests(), _loadDetections(), _loadAudit()]);
  }

  Future<void> _loadRequests({bool more = false}) async {
    if (_loadingRequests || (more && _requestCursor == null)) return;
    setState(() {
      _loadingRequests = true;
      _requestsError = null;
    });
    try {
      final page = await context
          .read<EventsController>()
          .listAdminMasterPackageRequests(
            widget.eventId,
            status: _requestStatus,
            cursor: more ? _requestCursor : null,
          );
      if (!mounted) return;
      setState(() {
        _requests = more ? [..._requests, ...page.items] : page.items;
        _requestCursor = page.nextCursor;
        _requestsError = null;
      });
    } catch (error) {
      if (mounted) {
        setState(() => _requestsError = masterEventErrorText(error));
      }
    } finally {
      if (mounted) setState(() => _loadingRequests = false);
    }
  }

  Future<void> _loadDetections({bool more = false}) async {
    if (_loadingDetections || (more && _detectionCursor == null)) return;
    setState(() => _loadingDetections = true);
    try {
      final page = await context
          .read<EventsController>()
          .listMasterBibDetections(
            widget.eventId,
            status: 'REVIEW_REQUIRED',
            cursor: more ? _detectionCursor : null,
          );
      if (mounted) {
        setState(() {
          _detections = more ? [..._detections, ...page.items] : page.items;
          _detectionCursor = page.nextCursor;
        });
      }
    } catch (error) {
      _message(
        'No se pudieron cargar las detecciones: ${masterEventErrorText(error)}',
      );
    } finally {
      if (mounted) setState(() => _loadingDetections = false);
    }
  }

  Future<void> _loadAudit({bool more = false}) async {
    if (_loadingAudit || (more && _auditCursor == null)) return;
    setState(() => _loadingAudit = true);
    try {
      final page = await context.read<EventsController>().listMasterAudit(
        widget.eventId,
        bibNumber: _auditFilters['bibNumber'],
        actorEmail: _auditFilters['actorEmail'],
        cloneEventId: _auditFilters['cloneEventId'],
        requestId: _auditFilters['requestId'],
        photoId: _auditFilters['photoId'],
        limit: 20,
        cursor: more ? _auditCursor : null,
      );
      if (mounted) {
        setState(() {
          _audit = more ? [..._audit, ...page.items] : page.items;
          _auditCursor = page.nextCursor;
        });
      }
    } catch (error) {
      _message(
        'No se pudo cargar la auditoría: ${masterEventErrorText(error)}',
      );
    } finally {
      if (mounted) setState(() => _loadingAudit = false);
    }
  }

  Future<void> _transition(
    MasterPackageRequest request, {
    required bool approve,
  }) async {
    String? reason;
    if (!approve) {
      reason = await showDialog<String>(
        context: context,
        builder: (context) {
          final controller = TextEditingController();
          return AlertDialog(
            title: const Text('Rechazar solicitud'),
            content: TextField(
              controller: controller,
              maxLength: 500,
              decoration: const InputDecoration(labelText: 'Motivo'),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context),
                child: const Text('Cancelar'),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(context, controller.text.trim()),
                child: const Text('Rechazar'),
              ),
            ],
          );
        },
      );
      if (reason == null) return;
      if (reason.isEmpty) {
        _message('El motivo de rechazo es obligatorio.');
        return;
      }
    }
    if (!mounted) return;
    try {
      final controller = context.read<EventsController>();
      await controller.transitionMasterPackageRequest(
        masterEventId: widget.eventId,
        requestId: request.requestId,
        revision: request.revision,
        approve: approve,
        rejectionReason: reason,
      );
      _message(approve ? 'Solicitud aprobada.' : 'Solicitud rechazada.');
      await _loadRequests();
      await _loadAudit();
    } catch (error) {
      _message('No se pudo actualizar la solicitud: $error');
    }
  }

  Future<void> _reviewDetection(
    MasterBibDetection detection, {
    required bool approve,
    String? bib,
  }) async {
    final corrected = bib ?? detection.bibNumber;
    try {
      await context.read<EventsController>().reviewMasterBibDetection(
        masterEventId: widget.eventId,
        detectionId: detection.detectionId,
        revision: detection.revision,
        bibNumber: corrected,
        status: approve ? 'MATCHABLE' : 'IGNORED',
      );
      _message(approve ? 'Dorsal confirmado.' : 'Detección ignorada.');
      await _loadDetections();
      await _loadAudit();
    } catch (error) {
      _message('No se pudo revisar la detección: $error');
    }
  }

  Future<void> _correctDetection(MasterBibDetection detection) async {
    final controller = TextEditingController(text: detection.bibNumber);
    final bib = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Corregir dorsal'),
        content: TextField(
          controller: controller,
          autofocus: true,
          decoration: const InputDecoration(labelText: 'Dorsal confirmado'),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, controller.text.trim()),
            child: const Text('Confirmar'),
          ),
        ],
      ),
    );
    controller.dispose();
    if (bib == null || bib.isEmpty) return;
    await _reviewDetection(detection, approve: true, bib: bib);
  }

  Future<void> _backfill() async {
    if (_backfilling) return;
    setState(() => _backfilling = true);
    try {
      final page = await context
          .read<EventsController>()
          .enqueueMasterPhotoBackfill(
            widget.eventId,
            limit: 100,
            cursor: _backfillCursor,
          );
      if (!mounted) return;
      setState(() => _backfillCursor = page.nextCursor);
      _message(
        '${page.enqueued} fotos listas enviadas a análisis.'
        '${page.nextCursor == null ? ' Procesamiento histórico completo.' : ' Usa el botón de nuevo para continuar.'}',
      );
    } catch (error) {
      _message('No se pudo iniciar el análisis histórico: $error');
    } finally {
      if (mounted) setState(() => _backfilling = false);
    }
  }

  Future<void> _filterAudit() async {
    const keys = {
      'bibNumber': 'Dorsal',
      'actorEmail': 'Correo del actor',
      'cloneEventId': 'ID del clon',
      'requestId': 'ID de solicitud',
      'photoId': 'ID de foto',
    };
    final controllers = {
      for (final key in keys.keys)
        key: TextEditingController(text: _auditFilters[key] ?? ''),
    };
    final values = await showDialog<Map<String, String>>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Filtrar auditoría'),
        content: SizedBox(
          width: 460,
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: keys.entries
                  .map(
                    (entry) => Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: TextField(
                        controller: controllers[entry.key],
                        decoration: InputDecoration(labelText: entry.value),
                      ),
                    ),
                  )
                  .toList(),
            ),
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancelar'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(context, <String, String>{}),
            child: const Text('Limpiar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, {
              for (final entry in controllers.entries)
                if (entry.value.text.trim().isNotEmpty)
                  entry.key: entry.value.text.trim(),
            }),
            child: const Text('Aplicar'),
          ),
        ],
      ),
    );
    for (final controller in controllers.values) {
      controller.dispose();
    }
    if (values == null || !mounted) return;
    setState(() {
      _auditFilters = values;
      _audit = const [];
      _auditCursor = null;
    });
    await _loadAudit();
  }

  void _message(String text) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(SnackBar(content: Text(text)));
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const Divider(height: 32),
        Text(
          'Solicitudes por dorsal',
          style: Theme.of(context).textTheme.titleLarge,
        ),
        const SizedBox(height: 8),
        Row(
          children: [
            const Expanded(child: Text('Pago del dorsal')),
            DropdownButton<String>(
              value: _requestStatus,
              items: const [
                DropdownMenuItem(value: 'PENDING', child: Text('Pendientes')),
                DropdownMenuItem(value: 'APPROVED', child: Text('Pagadas')),
                DropdownMenuItem(value: 'REJECTED', child: Text('Rechazadas')),
              ],
              onChanged: (value) {
                if (value == null) return;
                setState(() {
                  _requestStatus = value;
                  _requests = const [];
                  _requestCursor = null;
                });
                _loadRequests();
              },
            ),
          ],
        ),
        if (_loadingRequests && _requests.isEmpty)
          const LinearProgressIndicator(),
        if (_requestsError != null)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 8),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('No se pudieron cargar solicitudes: $_requestsError'),
                TextButton.icon(
                  onPressed: _loadingRequests ? null : () => _loadRequests(),
                  icon: const Icon(Icons.refresh),
                  label: const Text('Reintentar'),
                ),
              ],
            ),
          )
        else if (!_loadingRequests && _requests.isEmpty)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 8),
            child: Text('No hay solicitudes en este estado.'),
          ),
        ..._requests.map(
          (request) => Card(
            child: Padding(
              padding: const EdgeInsets.all(12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    request.bibNumbers.join(', '),
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                  Text(
                    '${request.packageName} · ${request.packagePrice} ${request.packageCurrency} por dorsal',
                  ),
                  Text(
                    'Clon ${request.cloneEventId} · Owner ${request.requesterId}',
                  ),
                  if (request.status == 'PENDING')
                    Wrap(
                      spacing: 8,
                      children: [
                        TextButton.icon(
                          onPressed: () => _transition(request, approve: false),
                          icon: const Icon(Icons.close),
                          label: const Text('Rechazar'),
                        ),
                        FilledButton.icon(
                          onPressed: () => _transition(request, approve: true),
                          icon: const Icon(Icons.check),
                          label: const Text('Marcar como pagado'),
                        ),
                      ],
                    ),
                ],
              ),
            ),
          ),
        ),
        if (_requestCursor != null)
          TextButton(
            onPressed: _loadingRequests
                ? null
                : () => _loadRequests(more: true),
            child: const Text('Más solicitudes'),
          ),
        const SizedBox(height: 12),
        Text(
          'Revisión de dorsales',
          style: Theme.of(context).textTheme.titleMedium,
        ),
        if (_loadingDetections)
          const LinearProgressIndicator()
        else if (_detections.isEmpty)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 8),
            child: Text('No hay dorsales pendientes de revisión.'),
          ),
        ..._detections.map(
          (detection) => Card(
            child: ListTile(
              title: Text('Detectado: ${detection.detectedBib}'),
              subtitle: Text(
                'Propuesta ${detection.bibNumber} · ${detection.confidence.toStringAsFixed(1)}% · Foto ${detection.photoId}',
              ),
              trailing: Wrap(
                spacing: 0,
                children: [
                  IconButton(
                    tooltip: 'Corregir y confirmar',
                    onPressed: () => _correctDetection(detection),
                    icon: const Icon(Icons.edit_outlined),
                  ),
                  IconButton(
                    tooltip: 'Confirmar',
                    onPressed: () => _reviewDetection(detection, approve: true),
                    icon: const Icon(Icons.check_circle_outline),
                  ),
                  IconButton(
                    tooltip: 'Ignorar',
                    onPressed: () =>
                        _reviewDetection(detection, approve: false),
                    icon: const Icon(Icons.remove_circle_outline),
                  ),
                ],
              ),
            ),
          ),
        ),
        if (_detectionCursor != null)
          TextButton(
            onPressed: _loadingDetections
                ? null
                : () => _loadDetections(more: true),
            child: const Text('Más dorsales pendientes'),
          ),
        const SizedBox(height: 8),
        OutlinedButton.icon(
          onPressed: _backfilling ? null : _backfill,
          icon: _backfilling
              ? const SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : const Icon(Icons.manage_search),
          label: Text(
            _backfillCursor == null
                ? 'Analizar fotos históricas'
                : 'Continuar fotos históricas',
          ),
        ),
        const Divider(height: 32),
        Row(
          children: [
            Expanded(
              child: Text(
                'Auditoría',
                style: Theme.of(context).textTheme.titleLarge,
              ),
            ),
            TextButton.icon(
              onPressed: _loadingAudit ? null : _filterAudit,
              icon: const Icon(Icons.filter_list),
              label: Text(_auditFilters.isEmpty ? 'Filtrar' : 'Editar filtros'),
            ),
          ],
        ),
        ..._audit.map(
          (entry) => ListTile(
            dense: true,
            contentPadding: EdgeInsets.zero,
            leading: const Icon(Icons.history),
            title: Text(entry.action),
            subtitle: Text(
              '${entry.occurredAt.toLocal()} · ${entry.actorEmail ?? entry.actorId}'
              '${entry.bibNumber == null ? '' : ' · Dorsal ${entry.bibNumber}'}'
              '${entry.photoId == null ? '' : ' · Foto ${entry.photoId}'}',
            ),
          ),
        ),
        if (_loadingAudit) const LinearProgressIndicator(),
        if (_auditCursor != null)
          TextButton(
            onPressed: _loadingAudit ? null : () => _loadAudit(more: true),
            child: const Text('Más registros de auditoría'),
          ),
      ],
    );
  }
}
