import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:provider/provider.dart';
import 'package:uuid/uuid.dart';

import '../../../../core/ui/ones_colors.dart';
import '../../domain/master_event_discovery.dart';
import '../events_controller.dart';
import 'master_event_error_text.dart';

class MasterPackageRequestsPage extends StatefulWidget {
  final String cloneEventId;
  final String masterEventId;
  final String packageName;
  final String packagePrice;
  final String packageCurrency;

  const MasterPackageRequestsPage({
    super.key,
    required this.cloneEventId,
    required this.masterEventId,
    required this.packageName,
    required this.packagePrice,
    required this.packageCurrency,
  });

  @override
  State<MasterPackageRequestsPage> createState() =>
      _MasterPackageRequestsPageState();
}

class _MasterPackageRequestsPageState extends State<MasterPackageRequestsPage> {
  final _bibController = TextEditingController();
  List<MasterPackageRequest> _requests = const [];
  String? _cursor;
  String? _pendingIdempotencyKey;
  String? _pendingPayloadFingerprint;
  String? _submittedRequestId;
  bool _loading = false;
  bool _submitting = false;
  Object? _error;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _load());
  }

  @override
  void dispose() {
    _bibController.dispose();
    super.dispose();
  }

  Future<void> _load({bool more = false}) async {
    if (_loading || (more && _cursor == null)) return;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page =
          await context.read<EventsController>().listMasterPackageRequests(
                widget.cloneEventId,
                limit: 20,
                cursor: more ? _cursor : null,
              );
      if (!mounted) return;
      setState(() {
        _requests = more ? [..._requests, ...page.items] : page.items;
        _cursor = page.nextCursor;
        if (page.items.any((item) => item.requestId == _submittedRequestId)) {
          _submittedRequestId = null;
        }
      });
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  List<String> _parseBibs(String value) => value
      .split(RegExp(r'[\s,;]+'))
      .map((bib) => bib.trim())
      .where((bib) => bib.isNotEmpty)
      .toSet()
      .toList(growable: false);

  Future<void> _submit() async {
    final bibs = _parseBibs(_bibController.text);
    if (bibs.length != 1) {
      _message('Envía una solicitud por cada dorsal.');
      return;
    }
    final fingerprint =
        (bibs.map((bib) => bib.toUpperCase()).toList()..sort()).join('\u0000');
    if (_pendingIdempotencyKey == null ||
        _pendingPayloadFingerprint != fingerprint) {
      _pendingIdempotencyKey = const Uuid().v4();
      _pendingPayloadFingerprint = fingerprint;
    }
    setState(() => _submitting = true);
    try {
      final request =
          await context.read<EventsController>().createMasterPackageRequest(
            cloneEventId: widget.cloneEventId,
            bibNumbers: bibs,
            idempotencyKey: _pendingIdempotencyKey!,
          );
      if (!mounted) return;
      setState(() => _submittedRequestId = request.requestId);
      _bibController.clear();
      _pendingIdempotencyKey = null;
      _pendingPayloadFingerprint = null;
      _message('Solicitud enviada. Ones revisará los dorsales.');
      await _load();
    } catch (error) {
      if (mounted) _message('No se pudo enviar la solicitud: $error');
    } finally {
      if (mounted) setState(() => _submitting = false);
    }
  }

  Future<void> _edit(MasterPackageRequest request) async {
    final controller =
        TextEditingController(text: request.bibNumbers.join(', '));
    final value = await showDialog<String>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Editar dorsales'),
        content: TextField(
          controller: controller,
          autofocus: true,
          keyboardType: TextInputType.number,
          inputFormatters: [FilteringTextInputFormatter.digitsOnly],
          decoration: const InputDecoration(
            labelText: 'Dorsales',
            helperText: 'Una solicitud por dorsal.',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, controller.text),
            child: const Text('Guardar'),
          ),
        ],
      ),
    );
    controller.dispose();
    if (value == null || !mounted) return;
    final bibs = _parseBibs(value);
    if (bibs.length != 1) {
      _message('Cada solicitud debe contener un solo dorsal.');
      return;
    }
    try {
      await context.read<EventsController>().updateMasterPackageRequestBibs(
            cloneEventId: widget.cloneEventId,
            requestId: request.requestId,
            revision: request.revision,
            bibNumbers: bibs,
          );
      if (!mounted) return;
      _message('Dorsales actualizados.');
      await _load();
    } catch (error) {
      if (mounted) _message('No se pudo actualizar la solicitud: $error');
    }
  }

  void _message(String text) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(SnackBar(content: Text(text)));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: OnesColors.surfaceWarm,
      appBar: AppBar(
        title: const Text('Solicitud de fotos oficiales'),
        actions: [
          IconButton(
            tooltip: 'Actualizar',
            onPressed: _loading ? null : () => _load(),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: SafeArea(
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Card(
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(widget.packageName,
                        style: Theme.of(context).textTheme.titleMedium),
                    const SizedBox(height: 4),
                    Text(
                        'Precio por dorsal: ${widget.packagePrice} ${widget.packageCurrency}'),
                    const SizedBox(height: 8),
                    const Text(
                      'Envía una solicitud por cada dorsal. El equipo de Ones marcará cada pago; las fotos se compartirán con el propietario asociado.',
                    ),
                    const SizedBox(height: 12),
                    TextField(
                      controller: _bibController,
                      enabled: !_submitting,
                      keyboardType: TextInputType.number,
                      inputFormatters: [FilteringTextInputFormatter.digitsOnly],
                      decoration: const InputDecoration(
                        labelText: 'Número de dorsal',
                        hintText: 'Ej. 1042',
                        border: OutlineInputBorder(),
                      ),
                    ),
                    const SizedBox(height: 10),
                    SizedBox(
                      width: double.infinity,
                      child: FilledButton.icon(
                        onPressed: _submitting ? null : _submit,
                        icon: _submitting
                            ? const SizedBox(
                                width: 18,
                                height: 18,
                                child:
                                    CircularProgressIndicator(strokeWidth: 2),
                              )
                            : const Icon(Icons.send_outlined),
                        label: const Text('Enviar solicitud'),
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(height: 16),
            Text('Mis solicitudes',
                style: Theme.of(context).textTheme.titleLarge),
            if (_loading && _requests.isEmpty)
              const Padding(
                padding: EdgeInsets.all(24),
                child: Center(child: CircularProgressIndicator()),
              ),
            if (_error != null && _requests.isEmpty)
              Card(
                child: ListTile(
                  title: const Text('No se pudieron cargar tus solicitudes.'),
                  subtitle: Text(
                    [
                      masterEventErrorText(_error!),
                      if (_submittedRequestId != null)
                        'La solicitud se envió. Reintenta cargar la lista antes de volver a registrarla.',
                    ].join('\n'),
                  ),
                  trailing: TextButton(
                    onPressed: () => _load(),
                    child: const Text('Reintentar'),
                  ),
                ),
              ),
            if (_submittedRequestId != null &&
                _requests.isEmpty &&
                _error == null)
              Card(
                child: ListTile(
                  title: const Text('Solicitud enviada.'),
                  subtitle: const Text(
                    'La lista todavía no la muestra. Actualízala antes de volver a enviar el dorsal.',
                  ),
                  trailing: TextButton(
                    onPressed: () => _load(),
                    child: const Text('Actualizar'),
                  ),
                ),
              ),
            if (!_loading &&
                _requests.isEmpty &&
                _error == null &&
                _submittedRequestId == null)
              const Padding(
                padding: EdgeInsets.symmetric(vertical: 24),
                child: Text('Aún no tienes solicitudes.'),
              ),
            ..._requests.map(_requestCard),
            if (_cursor != null)
              Center(
                child: TextButton(
                  onPressed: _loading ? null : () => _load(more: true),
                  child: Text(_loading ? 'Cargando…' : 'Ver más'),
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _requestCard(MasterPackageRequest request) {
    final statusColor = switch (request.status) {
      'APPROVED' => Colors.green,
      'REJECTED' => Colors.red,
      _ => Colors.orange,
    };
    final statusLabel = switch (request.status) {
      'APPROVED' => 'PAGADO',
      'REJECTED' => 'RECHAZADO',
      _ => 'PENDIENTE DE PAGO',
    };
    return Card(
      margin: const EdgeInsets.only(top: 10),
      child: Padding(
        padding: const EdgeInsets.all(14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text('Dorsal: ${request.bibNumbers.join(', ')}',
                      style: const TextStyle(fontWeight: FontWeight.w700)),
                ),
                Chip(
                  label: Text(statusLabel),
                  side: BorderSide(color: statusColor),
                ),
              ],
            ),
            Text(
                '${request.packagePrice} ${request.packageCurrency} · ${request.packageName}'),
            if (request.rejectionReason?.isNotEmpty == true)
              Padding(
                padding: const EdgeInsets.only(top: 6),
                child: Text('Motivo: ${request.rejectionReason}'),
              ),
            if (request.status == 'PENDING')
              Align(
                alignment: Alignment.centerRight,
                child: TextButton.icon(
                  onPressed: () => _edit(request),
                  icon: const Icon(Icons.edit_outlined),
                  label: const Text('Editar dorsal'),
                ),
              ),
          ],
        ),
      ),
    );
  }
}
