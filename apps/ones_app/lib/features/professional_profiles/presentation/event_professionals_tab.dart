import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../adapters/api/professional_profiles_api.dart';

class EventProfessionalsTab extends StatelessWidget {
  final List<Map<String, dynamic>> professionals;
  final String role;

  const EventProfessionalsTab({
    super.key,
    required this.professionals,
    required this.role,
  });

  @override
  Widget build(BuildContext context) {
    final providers = professionals
        .where((item) => _map(item['profile'])['role'] == role)
        .toList(growable: false);
    if (providers.isEmpty) {
      return const Center(child: Text('Aún no hay un perfil asociado.'));
    }
    return ListView(
      padding: const EdgeInsets.all(16),
      children: providers.map((provider) {
        final profile = _map(provider['profile']);
        final organization = _map(provider['organization']);
        final ownerName = provider['ownerName'] as String? ?? '';
        final images = _strings(profile['imageUrls']);
        final phones = _strings(profile['phoneNumbers']);
        final socials = _strings(profile['socialLinks']);
        return Card(
          clipBehavior: Clip.antiAlias,
          margin: const EdgeInsets.only(bottom: 16),
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  profile['displayName'] as String? ?? ownerName,
                  style: Theme.of(context).textTheme.titleLarge?.copyWith(
                        fontWeight: FontWeight.w900,
                      ),
                ),
                if (organization.isNotEmpty &&
                    organization['displayName'] != null)
                  Text('Empresa: ${organization['displayName']}'),
                if ((profile['description'] as String? ?? '').isNotEmpty) ...[
                  const SizedBox(height: 10),
                  Text(profile['description'] as String),
                ],
                if ((profile['offerings'] as String? ?? '').isNotEmpty) ...[
                  const SizedBox(height: 10),
                  Text(
                    'Servicios',
                    style: Theme.of(context).textTheme.titleSmall?.copyWith(
                          fontWeight: FontWeight.w800,
                        ),
                  ),
                  Text(profile['offerings'] as String),
                ],
                if ((profile['website'] as String? ?? '').isNotEmpty)
                  SelectableText('Web: ${profile['website']}'),
                ...phones.map((phone) => SelectableText('Teléfono: $phone')),
                ...socials.map((social) => SelectableText(social)),
                if (images.isNotEmpty) ...[
                  const SizedBox(height: 12),
                  SizedBox(
                    height: 116,
                    child: ListView.separated(
                      scrollDirection: Axis.horizontal,
                      itemCount: images.length,
                      separatorBuilder: (_, __) => const SizedBox(width: 8),
                      itemBuilder: (context, index) => ClipRRect(
                        borderRadius: BorderRadius.circular(10),
                        child: Image.network(
                          images[index],
                          width: 116,
                          height: 116,
                          fit: BoxFit.cover,
                          errorBuilder: (_, __, ___) => const SizedBox(
                            width: 116,
                            height: 116,
                            child: Icon(Icons.broken_image_outlined),
                          ),
                        ),
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
        );
      }).toList(growable: false),
    );
  }

  static Map<String, dynamic> _map(dynamic value) =>
      value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};

  static List<String> _strings(dynamic value) => value is List
      ? value.whereType<String>().toList(growable: false)
      : const [];
}

class EventProfessionalsManagerPage extends StatefulWidget {
  final String eventId;

  const EventProfessionalsManagerPage({super.key, required this.eventId});

  @override
  State<EventProfessionalsManagerPage> createState() =>
      _EventProfessionalsManagerPageState();
}

class _EventProfessionalsManagerPageState
    extends State<EventProfessionalsManagerPage> {
  final _email = TextEditingController();
  List<Map<String, dynamic>> _providers = const [];
  List<Map<String, dynamic>> _choices = const [];
  int? _selectedChoice;
  String? _choicesNextToken;
  bool _loading = true;
  bool _searching = false;
  bool _saving = false;
  Object? _error;

  @override
  void initState() {
    super.initState();
    _loadProviders();
  }

  @override
  void dispose() {
    _email.dispose();
    super.dispose();
  }

  Future<void> _loadProviders() async {
    setState(() => _loading = true);
    try {
      final providers = await context
          .read<ProfessionalProfilesApi>()
          .listEventProfessionals(widget.eventId);
      if (mounted) setState(() => _providers = providers);
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _search() async {
    final email = _email.text.trim();
    if (!email.contains('@') || _searching) return;
    setState(() {
      _searching = true;
      _error = null;
      _choices = const [];
      _selectedChoice = null;
      _choicesNextToken = null;
    });
    try {
      final page = await context
          .read<ProfessionalProfilesApi>()
          .lookupProviders(widget.eventId, email);
      if (!mounted) return;
      setState(() {
        _choices = page.items;
        _choicesNextToken = page.nextToken;
        if (page.items.isNotEmpty) _selectedChoice = 0;
      });
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _searching = false);
    }
  }

  Future<void> _loadMoreChoices() async {
    final nextToken = _choicesNextToken;
    if (nextToken == null || _searching) return;
    setState(() => _searching = true);
    try {
      final page =
          await context.read<ProfessionalProfilesApi>().lookupProviders(
                widget.eventId,
                _email.text.trim(),
                nextToken: nextToken,
              );
      if (!mounted) return;
      setState(() {
        _choices = [..._choices, ...page.items];
        _choicesNextToken = page.nextToken;
      });
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _searching = false);
    }
  }

  Future<void> _addSelected() async {
    final index = _selectedChoice;
    if (index == null || index < 0 || index >= _choices.length || _saving) {
      return;
    }
    final choice = _choices[index];
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      await context.read<ProfessionalProfilesApi>().addEventProfessional(
            eventId: widget.eventId,
            email: _email.text.trim(),
            ownerType: choice['ownerType'] as String? ?? '',
            ownerId: choice['ownerId'] as String? ?? '',
            role: choice['role'] as String? ?? '',
          );
      if (mounted) {
        Navigator.of(context).pop(true);
      }
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _remove(Map<String, dynamic> association) async {
    try {
      final data = _map(association['association']);
      await context.read<ProfessionalProfilesApi>().removeEventProfessional(
            widget.eventId,
            data['associationKey'] as String? ?? '',
          );
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (mounted) setState(() => _error = error);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Fotógrafos y organizadores')),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                const Text(
                  'Agrega el correo de una cuenta Ones con un perfil profesional activo. La asociación no crea una invitación de asistente.',
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _email,
                        keyboardType: TextInputType.emailAddress,
                        decoration: const InputDecoration(
                          labelText: 'Correo de Ones',
                          border: OutlineInputBorder(),
                        ),
                      ),
                    ),
                    const SizedBox(width: 8),
                    IconButton.filled(
                      onPressed: _searching ? null : _search,
                      icon: _searching
                          ? const SizedBox(
                              width: 18,
                              height: 18,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Icon(Icons.search),
                    ),
                  ],
                ),
                ...List.generate(_choices.length, (index) {
                  final choice = _choices[index];
                  final role = choice['role'] == 'PHOTOGRAPHER'
                      ? 'Fotógrafo'
                      : 'Organizador';
                  final owner = choice['ownerName'] as String? ?? '';
                  final display =
                      choice['profileDisplayName'] as String? ?? owner;
                  return RadioListTile<int>(
                    value: index,
                    groupValue: _selectedChoice,
                    onChanged: (value) =>
                        setState(() => _selectedChoice = value),
                    title: Text('$role · $display'),
                    subtitle: Text(
                      choice['ownerType'] == 'ORG'
                          ? 'Empresa: $owner'
                          : 'Perfil personal',
                    ),
                  );
                }),
                if (_choicesNextToken != null)
                  TextButton(
                    onPressed: _searching ? null : _loadMoreChoices,
                    child: const Text('Cargar más perfiles de empresa'),
                  ),
                if (_choices.isNotEmpty)
                  FilledButton(
                    onPressed: _saving ? null : _addSelected,
                    child: Text(_saving ? 'Agregando…' : 'Asociar al evento'),
                  ),
                const Divider(height: 28),
                const Text(
                  'Perfiles asociados',
                  style: TextStyle(fontWeight: FontWeight.w900),
                ),
                ..._providers.map((provider) {
                  final association = _map(provider['association']);
                  final profile = _map(provider['profile']);
                  return ListTile(
                    contentPadding: EdgeInsets.zero,
                    leading: Icon(association['role'] == 'PHOTOGRAPHER'
                        ? Icons.camera_alt_outlined
                        : Icons.event_outlined),
                    title: Text(profile['displayName'] as String? ??
                        provider['ownerName'] as String? ??
                        'Perfil profesional'),
                    subtitle: Text(association['role'] == 'PHOTOGRAPHER'
                        ? 'Fotógrafo'
                        : 'Organizador'),
                    trailing: IconButton(
                      tooltip: 'Quitar del evento',
                      onPressed: () => _remove(provider),
                      icon: const Icon(Icons.remove_circle_outline),
                    ),
                  );
                }),
                if (_providers.isEmpty)
                  const Padding(
                    padding: EdgeInsets.symmetric(vertical: 16),
                    child: Text('No hay perfiles profesionales asociados.'),
                  ),
                if (_error != null)
                  Text('Error: $_error',
                      style: const TextStyle(color: Colors.red)),
              ],
            ),
    );
  }

  static Map<String, dynamic> _map(dynamic value) =>
      value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};
}
