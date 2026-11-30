import 'dart:async';

import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../core/i18n/translations_service.dart';
import '../../../core/ui/ones_colors.dart';
import '../adapters/secret_santa_api_repository.dart';
import 'secret_santa_ui_messages.dart';

class SecretSantaTabPage extends StatefulWidget {
  final String eventId;
  final String ownerId;
  final String currentUserId;

  const SecretSantaTabPage({
    super.key,
    required this.eventId,
    required this.ownerId,
    required this.currentUserId,
  });

  @override
  State<SecretSantaTabPage> createState() => _SecretSantaTabPageState();
}

class _SecretSantaTabPageState extends State<SecretSantaTabPage> {
  static const Set<String> _requiredTranslationKeys = {
    'secret_santa.title',
    'secret_santa.loading',
    'secret_santa.load_error',
    'secret_santa.retry',
    'secret_santa.conditions',
    'secret_santa.minimum_budget',
    'secret_santa.currency',
    'secret_santa.delivery_date',
    'secret_santa.delivery_time',
    'secret_santa.time_zone',
    'secret_santa.delivery_location',
    'secret_santa.save_conditions',
    'secret_santa.participants',
    'secret_santa.selected_participants',
    'secret_santa.missing_email',
    'secret_santa.selected_missing_email',
    'secret_santa.save_selection',
    'secret_santa.selection_saved',
    'secret_santa.draw',
    'secret_santa.draw_confirmation_title',
    'secret_santa.draw_confirmation_two',
    'secret_santa.draw_confirmation_many',
    'secret_santa.cancel',
    'secret_santa.cancel_title',
    'secret_santa.cancel_confirmation',
    'secret_santa.cancelled',
    'secret_santa.new_version',
    'secret_santa.processing',
    'secret_santa.draw_completed',
    'secret_santa.result_heading',
    'secret_santa.result_privacy_note',
    'secret_santa.participants_load_error',
    'secret_santa.refresh_error',
    'secret_santa.no_result',
    'secret_santa.retry_error',
    'secret_santa.suggested_minimum_note',
    'secret_santa.members_left_notice',
  };
  final _budget = TextEditingController();
  final _currency = TextEditingController(text: 'COP');
  final _date = TextEditingController();
  final _time = TextEditingController();
  final _timeZone = TextEditingController();
  final _location = TextEditingController();
  final Set<String> _selectedIds = {};
  final Set<String> _persistedSelectionIds = {};
  List<Map<String, dynamic>> _candidates = const [];
  Map<String, dynamic>? _game;
  Map<String, dynamic>? _myResult;
  Map<String, dynamic> _notifications = const {};
  bool _isOwner = false;
  bool _showConditions = false;
  bool _loading = true;
  bool _saving = false;
  bool _candidateLoadError = false;
  bool _refreshing = false;
  bool _refreshFailed = false;
  String? _error;
  Timer? _pollTimer;
  Duration? _pollInterval;
  String? _lastLanguage;

  SecretSantaApiRepository get _api => context.read<SecretSantaApiRepository>();
  int get _membersLeftCount {
    final value = _notifications['MEMBER_LEFT'];
    if (value is num) return value.toInt();
    return int.tryParse(value?.toString() ?? '') ?? 0;
  }

  bool get _selectionChanged =>
      _selectedIds.length != _persistedSelectionIds.length ||
      !_selectedIds.containsAll(_persistedSelectionIds);

  String _tr(String key, String fallback) {
    final translations = context.read<TranslationsService>();
    final resolvedFallback = translations.getCurrentLanguage() == 'es'
        ? secretSantaSpanishFallbacks[key] ?? fallback
        : fallback;
    return translations.translate(key, fallback: resolvedFallback);
  }

  @override
  void initState() {
    super.initState();
    _isOwner = widget.currentUserId == widget.ownerId;
    WidgetsBinding.instance.addPostFrameCallback((_) => _load());
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    _budget.dispose();
    _currency.dispose();
    _date.dispose();
    _time.dispose();
    _timeZone.dispose();
    _location.dispose();
    super.dispose();
  }

  Future<void> _load() async {
    if (!mounted) return;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final response = await _api.state(widget.eventId);
      final game = Map<String, dynamic>.from(response['game'] as Map);
      final selectedValue = response['selected'];
      final selected = selectedValue is List
          ? selectedValue
              .whereType<Map>()
              .map((row) => Map<String, dynamic>.from(row))
              .toList(growable: false)
          : const <Map<String, dynamic>>[];
      final persistedIds =
          selected.map((row) => row['userId'].toString()).toSet();
      var candidateLoadError = false;
      var candidates = <Map<String, dynamic>>[];
      if (_isOwner && game['status'] == 'OPEN') {
        try {
          candidates = await _api.eligible(widget.eventId);
        } catch (_) {
          candidateLoadError = true;
        }
      }
      final eligibleIds = candidates
          .map((candidate) => candidate['userId']?.toString() ?? '')
          .where((id) => id.isNotEmpty)
          .toSet();
      final selectedIds =
          _isOwner && game['status'] == 'OPEN' && !candidateLoadError
              ? persistedIds.intersection(eligibleIds)
              : persistedIds;
      if (!mounted) return;
      setState(() {
        _game = game;
        _candidates = candidates;
        _candidateLoadError = candidateLoadError;
        _refreshFailed = false;
        _selectedIds
          ..clear()
          ..addAll(selectedIds);
        _persistedSelectionIds
          ..clear()
          ..addAll(persistedIds);
        _showConditions = _isOwner || response['showConditions'] == true;
        _myResult = response['myResult'] is Map
            ? Map<String, dynamic>.from(response['myResult'] as Map)
            : null;
        _notifications = response['notifications'] is Map
            ? Map<String, dynamic>.from(response['notifications'] as Map)
            : const {};
        _budget.text = game['minBudget']?.toString() ?? _budget.text;
        _currency.text = game['currency']?.toString() ?? _currency.text;
        _date.text = game['deliveryDate']?.toString() ?? _date.text;
        _time.text = game['deliveryTime']?.toString() ?? _time.text;
        _timeZone.text = game['deliveryTimeZone']?.toString() ?? _timeZone.text;
        _location.text = game['deliveryLocation']?.toString() ?? _location.text;
        _loading = false;
      });
      _syncPolling();
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _error =
            _tr('secret_santa.load_error', 'No se pudo cargar Amigo Secreto.');
      });
    }
  }

  void _syncPolling() {
    final status = _game?['status'];
    final interval = status == 'DRAWING'
        ? const Duration(seconds: 4)
        : _isOwner && status == 'DRAWN'
            ? const Duration(seconds: 60)
            : null;
    if (interval == null) {
      _pollTimer?.cancel();
      _pollTimer = null;
      _pollInterval = null;
      return;
    }
    if (_pollTimer != null && _pollInterval == interval) return;
    _pollTimer?.cancel();
    _pollInterval = interval;
    _pollTimer = Timer.periodic(interval, (_) {
      _refreshStatus();
    });
  }

  Future<void> _refreshStatus() async {
    if (_refreshing) return;
    _refreshing = true;
    try {
      final response = await _api.state(widget.eventId);
      if (!mounted) return;
      setState(() {
        _refreshFailed = false;
        _game = Map<String, dynamic>.from(response['game'] as Map);
        _myResult = response['myResult'] is Map
            ? Map<String, dynamic>.from(response['myResult'] as Map)
            : null;
        _notifications = response['notifications'] is Map
            ? Map<String, dynamic>.from(response['notifications'] as Map)
            : const {};
      });
      _syncPolling();
    } catch (_) {
      if (mounted) setState(() => _refreshFailed = true);
    } finally {
      _refreshing = false;
    }
  }

  Future<void> _saveConfiguration() async {
    if (_budget.text.trim().isEmpty ||
        _date.text.trim().isEmpty ||
        _time.text.trim().isEmpty ||
        _timeZone.text.trim().isEmpty ||
        _location.text.trim().isEmpty) {
      _toast('Completa todas las condiciones del intercambio.');
      return;
    }
    setState(() => _saving = true);
    try {
      await _api.configure(
        widget.eventId,
        minBudget: _budget.text.trim(),
        currency: _currency.text.trim().toUpperCase(),
        deliveryDate: _date.text.trim(),
        deliveryTime: _time.text.trim(),
        deliveryTimeZone: _timeZone.text.trim(),
        deliveryLocation: _location.text.trim(),
      );
      _toast('Condiciones guardadas.');
      await _load();
    } catch (_) {
      _toast('No se pudieron guardar las condiciones.');
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _saveSelection() async {
    setState(() => _saving = true);
    try {
      if (_selectionChanged) {
        await _api.saveSelection(widget.eventId, _selectedIds.toList());
      }
      _toast(_tr(
        'secret_santa.selection_saved',
        'Selection saved. No invitations were sent.',
      ));
      await _load();
    } catch (error) {
      _toast(secretSantaSelectionErrorMessage(error));
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _draw() async {
    final count = _selectedIds.length;
    if (count < 2) {
      _toast('Selecciona al menos dos miembros.');
      return;
    }
    final selectedCandidates = _candidates
        .where((candidate) =>
            _selectedIds.contains(candidate['userId']?.toString()))
        .toList(growable: false);
    if (selectedCandidates.length != count) {
      _toast('La lista de miembros cambió. Actualiza la selección.');
      await _load();
      return;
    }
    if (selectedCandidates.any((candidate) => candidate['hasEmail'] != true)) {
      _toast(
          secretSantaSpanishFallbacks['secret_santa.selected_missing_email']!);
      return;
    }
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(
            _tr('secret_santa.draw_confirmation_title', 'Realizar el sorteo')),
        content: Text(count == 2
            ? _tr('secret_santa.draw_confirmation_two',
                'With two participants each person gets the other. Continue?')
            : _tr('secret_santa.draw_confirmation_many',
                'Assignments are private and cannot change without cancellation. Continue?')),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: Text(_tr('secret_santa.cancel', 'Volver')),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: Text(_tr('secret_santa.draw', 'Sortear')),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    setState(() => _saving = true);
    try {
      if (_selectionChanged) {
        await _api.saveSelection(widget.eventId, _selectedIds.toList());
      }
      await _api.draw(widget.eventId);
      await _load();
    } catch (error) {
      await _load();
      if (_game?['status'] != 'DRAWING' && _game?['status'] != 'DRAWN') {
        _toast(secretSantaDrawErrorMessage(error));
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _cancelDraw() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(_tr('secret_santa.cancel_title', 'Cancelar el sorteo')),
        content: Text(_tr('secret_santa.cancel_confirmation',
            'Results will no longer be available and participants will be notified.')),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: Text(_tr('secret_santa.cancel', 'Volver')),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: Text(_tr('secret_santa.cancel_title', 'Cancelar sorteo')),
          ),
        ],
      ),
    );
    if (confirmed != true) return;
    try {
      await _api.cancel(widget.eventId);
      await _load();
    } catch (_) {
      _toast('No se pudo cancelar el sorteo.');
    }
  }

  Future<void> _reopen() async {
    try {
      await _api.reopen(widget.eventId);
      await _load();
    } catch (_) {
      _toast('No se pudo iniciar una nueva versión.');
    }
  }

  void _toast(String value) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(SnackBar(content: Text(value)));
  }

  Widget _field(String label, TextEditingController controller,
      {TextInputType? keyboardType}) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: TextField(
        controller: controller,
        keyboardType: keyboardType,
        decoration: InputDecoration(
          labelText: label,
          border: const OutlineInputBorder(),
          isDense: true,
        ),
      ),
    );
  }

  Widget _conditions() {
    final game = _game!;
    final rows = <String>[
      '${_tr('secret_santa.minimum_budget', 'Suggested minimum')}: ${game['minBudget'] ?? _budget.text} ${game['currency'] ?? _currency.text}',
      '${_tr('secret_santa.delivery_date', 'Date')}: ${game['deliveryDate'] ?? _date.text}',
      '${_tr('secret_santa.delivery_time', 'Time')}: ${game['deliveryTime'] ?? _time.text} (${game['deliveryTimeZone'] ?? _timeZone.text})',
      '${_tr('secret_santa.delivery_location', 'Location')}: ${game['deliveryLocation'] ?? _location.text}',
    ];
    return Card(
      color: OnesColors.white,
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(_tr('secret_santa.conditions', 'Exchange conditions'),
                style: Theme.of(context).textTheme.titleMedium),
            const SizedBox(height: 8),
            ...rows.map((row) => Padding(
                  padding: const EdgeInsets.symmetric(vertical: 3),
                  child: Text(row),
                )),
            const SizedBox(height: 6),
            Text(
              _tr('secret_santa.suggested_minimum_note',
                  'This amount is a suggested minimum, not a required purchase.'),
              style: const TextStyle(color: Colors.black54),
            ),
          ],
        ),
      ),
    );
  }

  Widget _result() {
    final result = _myResult;
    if (result == null) return const SizedBox.shrink();
    final preferred = result['preferredName']?.toString().trim();
    final real = result['realName']?.toString().trim();
    final hasPreferred = preferred != null && preferred.isNotEmpty;
    final hasReal = real != null && real.isNotEmpty;
    final recipientName =
        hasPreferred ? preferred : (hasReal ? real : 'Participante');
    return Card(
      color: OnesColors.white,
      child: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.center,
          children: [
            result['picture'] is String
                ? CircleAvatar(
                    radius: 34,
                    backgroundImage: NetworkImage(result['picture'] as String),
                  )
                : const CircleAvatar(
                    radius: 34,
                    child: Icon(Icons.card_giftcard, size: 32),
                  ),
            const SizedBox(height: 12),
            Text(
              _tr('secret_santa.result_heading', 'Tu amigo secreto es'),
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 4),
            Text(
              recipientName,
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.headlineSmall?.copyWith(
                    fontWeight: FontWeight.bold,
                  ),
            ),
            if (hasPreferred && hasReal && preferred != real) ...[
              const SizedBox(height: 4),
              Text('Nombre real: $real'),
            ],
            const SizedBox(height: 12),
            Text(
              _tr(
                'secret_santa.result_privacy_note',
                'Este resultado es privado. Guárdalo en secreto hasta el intercambio.',
              ),
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.bodySmall,
            ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final translations = context.watch<TranslationsService>();
    final language = translations.getCurrentLanguage();
    if (_lastLanguage != language) {
      _lastLanguage = language;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        context.read<TranslationsService>().ensurePageTranslations(
              page: 'secret_santa',
              requiredKeys: _requiredTranslationKeys,
            );
      });
    }
    if (_loading) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const CircularProgressIndicator(),
            const SizedBox(height: 12),
            Text(_tr('secret_santa.loading', 'Loading Secret Santa...')),
          ],
        ),
      );
    }
    if (_error != null || _game == null) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(_error ??
                _tr('secret_santa.no_result', 'No draw is available.')),
            TextButton(
              onPressed: _load,
              child: Text(_tr('secret_santa.retry', 'Retry')),
            ),
          ],
        ),
      );
    }

    final status = _game!['status']?.toString() ?? 'OPEN';
    final isOpen = status == 'OPEN';
    final isDrawing = status == 'DRAWING';
    final isDrawn = status == 'DRAWN';
    final isCancelled = status == 'CANCELLED';

    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Text(_tr('secret_santa.title', 'Secret Santa'),
            style: Theme.of(context).textTheme.headlineSmall),
        const SizedBox(height: 8),
        if (isDrawing)
          Card(
            child: ListTile(
              leading: const CircularProgressIndicator(),
              title: Text(_tr('secret_santa.processing',
                  'The draw is being processed securely.')),
            ),
          ),
        if (_refreshFailed)
          Card(
            child: ListTile(
              leading: const Icon(Icons.cloud_off_outlined),
              title: Text(_tr(
                'secret_santa.refresh_error',
                'No pudimos actualizar el estado; volveremos a intentarlo.',
              )),
              trailing: IconButton(
                tooltip: _tr('secret_santa.retry', 'Reintentar'),
                onPressed: _refreshStatus,
                icon: const Icon(Icons.refresh),
              ),
            ),
          ),
        if (isCancelled)
          Card(
            child: ListTile(
              title: Text(
                  _tr('secret_santa.cancelled', 'The draw was cancelled.')),
              subtitle: Text(_tr('secret_santa.new_version',
                  'A new selection is required to draw again.')),
              trailing: _isOwner
                  ? TextButton(
                      onPressed: _reopen,
                      child:
                          Text(_tr('secret_santa.new_version', 'New version')),
                    )
                  : null,
            ),
          ),
        if (_showConditions && !isCancelled) _conditions(),
        if (_isOwner && isOpen && _candidateLoadError)
          Card(
            child: ListTile(
              leading: const Icon(Icons.people_outline),
              title: Text(_tr(
                'secret_santa.participants_load_error',
                'No pudimos cargar los participantes. El sorteo y la selección están deshabilitados hasta reintentar.',
              )),
              trailing: IconButton(
                tooltip: _tr('secret_santa.retry', 'Reintentar'),
                onPressed: _saving ? null : _load,
                icon: const Icon(Icons.refresh),
              ),
            ),
          ),
        if (_myResult != null) _result(),
        if (_isOwner && isDrawn)
          Text(
            'Correo: ${_notifications['SENT'] ?? 0} enviados, '
            '${_notifications['FAILED'] ?? 0} con error, '
            '${_notifications['SENDING'] ?? 0} en proceso.',
          ),
        if (_isOwner && isDrawn && _membersLeftCount > 0)
          Card(
            child: ListTile(
              leading: const Icon(Icons.person_off_outlined),
              title: Text(_tr(
                'secret_santa.members_left_notice',
                '$_membersLeftCount participant(s) left the event; their results are no longer accessible.',
              ).replaceAll('{count}', '$_membersLeftCount')),
            ),
          ),
        if (_isOwner && isOpen) ...[
          const SizedBox(height: 8),
          Text(_tr('secret_santa.conditions', 'Conditions'),
              style: Theme.of(context).textTheme.titleLarge),
          const SizedBox(height: 10),
          _field(
              _tr('secret_santa.minimum_budget', 'Suggested minimum'), _budget,
              keyboardType: TextInputType.number),
          _field(_tr('secret_santa.currency', 'ISO currency'), _currency),
          Row(
            children: [
              Expanded(
                child: _field(
                    _tr('secret_santa.delivery_date', 'Date (YYYY-MM-DD)'),
                    _date),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: _field(
                    _tr('secret_santa.delivery_time', 'Time (HH:MM)'), _time),
              ),
            ],
          ),
          _field(
              _tr('secret_santa.time_zone', 'Time zone (e.g. America/Bogota)'),
              _timeZone),
          _field(_tr('secret_santa.delivery_location', 'Delivery location'),
              _location),
          Align(
            alignment: Alignment.centerRight,
            child: OutlinedButton(
              onPressed: _saving ? null : _saveConfiguration,
              child:
                  Text(_tr('secret_santa.save_conditions', 'Save conditions')),
            ),
          ),
          const Divider(height: 32),
          Text(
              '${_tr('secret_santa.selected_participants', 'Selected participants')} (${_selectedIds.length})',
              style: Theme.of(context).textTheme.titleLarge),
          ..._candidates.map((candidate) {
            final id = candidate['userId']?.toString() ?? '';
            final name = candidate['displayName']?.toString().trim();
            final selected = _selectedIds.contains(id);
            return CheckboxListTile(
              value: selected,
              contentPadding: EdgeInsets.zero,
              title: Text(name == null || name.isEmpty ? 'Participante' : name),
              subtitle: candidate['hasEmail'] == true
                  ? null
                  : Text(_tr('secret_santa.missing_email', 'Email missing')),
              onChanged: _saving ||
                      id.isEmpty ||
                      (!selected && candidate['hasEmail'] != true)
                  ? null
                  : (value) => setState(() {
                        if (value == true) {
                          _selectedIds.add(id);
                        } else {
                          _selectedIds.remove(id);
                        }
                      }),
            );
          }),
          Align(
            alignment: Alignment.centerRight,
            child: OutlinedButton(
              onPressed: _saving || _candidateLoadError ? null : _saveSelection,
              child: Text(_tr('secret_santa.save_selection', 'Save selection')),
            ),
          ),
          const SizedBox(height: 12),
          FilledButton.icon(
            onPressed: _saving || _candidateLoadError ? null : _draw,
            icon: const Icon(Icons.shuffle),
            label: Text(_tr('secret_santa.draw', 'Run draw')),
          ),
        ],
        if (_isOwner && isDrawn) ...[
          Text(
              _tr('secret_santa.draw_completed', 'Draw {version} completed.')
                  .replaceAll('{version}', '${_game!['drawVersion']}'),
              style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 8),
          OutlinedButton(
            onPressed: _cancelDraw,
            child: Text(_tr('secret_santa.cancel_title', 'Cancel draw')),
          ),
        ],
      ],
    );
  }
}
