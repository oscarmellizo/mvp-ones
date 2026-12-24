import 'dart:io';
import 'dart:typed_data';

import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../auth/presentation/auth_controller.dart';
import '../adapters/api/professional_profiles_api.dart';

class ProfessionalProfilePage extends StatefulWidget {
  const ProfessionalProfilePage({super.key});

  @override
  State<ProfessionalProfilePage> createState() =>
      _ProfessionalProfilePageState();
}

class _ProfessionalProfilePageState extends State<ProfessionalProfilePage> {
  final _displayName = TextEditingController();
  final _description = TextEditingController();
  final _offerings = TextEditingController();
  final _website = TextEditingController();
  final _phones = TextEditingController();
  final _socialLinks = TextEditingController();
  final _newOrganization = TextEditingController();
  final _newMemberEmail = TextEditingController();

  List<Map<String, dynamic>> _personalProfiles = const [];
  List<Map<String, dynamic>> _organizations = const [];
  List<Map<String, dynamic>> _members = const [];
  List<String> _imageKeys = const [];
  List<String> _imageUrls = const [];
  String _ownerType = 'USER';
  String? _ownerId;
  String _role = 'PHOTOGRAPHER';
  bool _active = false;
  bool _isOwner = true;
  bool _loading = true;
  bool _saving = false;
  bool _uploadingImage = false;
  bool _creatingOrganization = false;
  bool _addingMember = false;
  String? _nextOrganizationsToken;
  String? _membersNextToken;
  Object? _error;

  @override
  void initState() {
    super.initState();
    _ownerId = context.read<AuthController>().user?.userId;
    _load();
  }

  @override
  void dispose() {
    _displayName.dispose();
    _description.dispose();
    _offerings.dispose();
    _website.dispose();
    _phones.dispose();
    _socialLinks.dispose();
    _newOrganization.dispose();
    _newMemberEmail.dispose();
    super.dispose();
  }

  Future<void> _load({bool appendOrganizations = false}) async {
    setState(() {
      _loading = !appendOrganizations;
      _error = null;
    });
    try {
      final api = context.read<ProfessionalProfilesApi>();
      final profiles = await api.listPersonalProfiles();
      final organizationPage = await api.listMyOrganizations(
        nextToken: appendOrganizations ? _nextOrganizationsToken : null,
      );
      final organizations = <Map<String, dynamic>>[];
      final seenOrganizationIds = <String>{};
      for (final item in [
        if (appendOrganizations) ..._organizations,
        ...organizationPage.items,
      ]) {
        final organization = _map(item['organization']);
        final id = organization['organizationId'] as String? ?? '';
        if (id.isNotEmpty && seenOrganizationIds.add(id)) {
          organizations.add(item);
        }
      }
      if (!mounted) return;
      setState(() {
        _personalProfiles = profiles;
        _organizations = organizations;
        _nextOrganizationsToken = organizationPage.nextToken;
      });
      setState(_loadSelectedProfile);
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Map<String, dynamic>? get _selectedOrganization {
    if (_ownerType != 'ORG') return null;
    for (final item in _organizations) {
      final organization = _map(item['organization']);
      if (organization['organizationId'] == _ownerId) return item;
    }
    return null;
  }

  void _loadSelectedProfile() {
    Map<String, dynamic>? profile;
    if (_ownerType == 'USER') {
      for (final candidate in _personalProfiles) {
        if (candidate['role'] == _role) profile = candidate;
      }
      _isOwner = true;
    } else {
      final organizationView = _selectedOrganization;
      _isOwner = organizationView?['owner'] == true;
      for (final candidate in _list(organizationView?['profiles'])) {
        if (candidate['role'] == _role) profile = candidate;
      }
    }
    _active = profile?['active'] == true;
    _displayName.text = profile?['displayName'] as String? ?? '';
    _description.text = profile?['description'] as String? ?? '';
    _offerings.text = profile?['offerings'] as String? ?? '';
    _website.text = profile?['website'] as String? ?? '';
    _phones.text = _list(profile?['phoneNumbers']).join('\n');
    _socialLinks.text = _list(profile?['socialLinks']).join('\n');
    _imageKeys = _strings(profile?['imageKeys']);
    _imageUrls = _strings(profile?['imageUrls']);
    _loadMembers();
  }

  Future<void> _loadMembers({bool append = false}) async {
    final organization = _selectedOrganization;
    final org = _map(organization?['organization']);
    final id = org['organizationId'] as String?;
    if (id == null || organization?['owner'] != true) {
      if (mounted) {
        setState(() {
          _members = const [];
          _membersNextToken = null;
        });
      }
      return;
    }
    try {
      final page =
          await context.read<ProfessionalProfilesApi>().listOrganizationMembers(
                id,
                nextToken: append ? _membersNextToken : null,
              );
      if (mounted) {
        setState(() {
          _members = append ? [..._members, ...page.items] : page.items;
          _membersNextToken = page.nextToken;
        });
      }
    } catch (_) {
      if (mounted && !append) setState(() => _members = const []);
    }
  }

  void _selectOwner(String value) {
    if (value == 'USER') {
      _ownerType = 'USER';
      _ownerId = context.read<AuthController>().user?.userId;
    } else {
      _ownerType = 'ORG';
      _ownerId = value;
    }
    setState(_loadSelectedProfile);
  }

  void _selectRole(String value) {
    setState(() {
      _role = value;
      _loadSelectedProfile();
    });
  }

  Future<void> _save() async {
    final ownerId = _ownerId;
    if (ownerId == null || ownerId.isEmpty || !_isOwner || _saving) return;
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      final data = <String, dynamic>{
        'active': _active,
        'displayName': _displayName.text.trim(),
        'description': _description.text.trim(),
        'offerings': _offerings.text.trim(),
        'website': _website.text.trim(),
        'phoneNumbers': _lines(_phones.text, max: 5),
        'socialLinks': _lines(_socialLinks.text, max: 10),
        'imageKeys': _imageKeys,
      };
      final api = context.read<ProfessionalProfilesApi>();
      final saved = _ownerType == 'USER'
          ? await api.savePersonalProfile(_role, data)
          : await api.saveOrganizationProfile(ownerId, _role, data);
      if (!mounted) return;
      setState(() {
        _imageKeys = _strings(saved['imageKeys']);
        _imageUrls = _strings(saved['imageUrls']);
      });
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Perfil profesional guardado.')),
      );
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<void> _addImage() async {
    if (_uploadingImage || !_isOwner || _imageKeys.length >= 12) return;
    setState(() {
      _uploadingImage = true;
      _error = null;
    });
    try {
      final result = await FilePicker.platform.pickFiles(
        type: FileType.image,
        allowMultiple: false,
        withData: true,
      );
      if (result == null || result.files.isEmpty) return;
      final file = result.files.first;
      final name = file.name.toLowerCase();
      final contentType = name.endsWith('.png')
          ? 'image/png'
          : name.endsWith('.webp')
              ? 'image/webp'
              : 'image/jpeg';
      Uint8List bytes;
      if (file.bytes != null) {
        bytes = file.bytes!;
      } else if (file.path != null) {
        bytes = await File(file.path!).readAsBytes();
      } else {
        throw StateError('No se pudo leer la imagen seleccionada.');
      }
      if (!mounted) return;
      if (bytes.isEmpty || bytes.length > 5 * 1024 * 1024) {
        throw StateError('Cada imagen debe pesar 5 MB o menos.');
      }
      final ownerId = _ownerId;
      if (ownerId == null) throw StateError('No se encontró el perfil.');
      final api = context.read<ProfessionalProfilesApi>();
      final upload = await api.presignProfileImage(
        ownerType: _ownerType,
        ownerId: ownerId,
        role: _role,
        filename: file.name,
        contentType: contentType,
        sizeBytes: bytes.length,
      );
      await api.uploadProfileImage(
        uploadUrl: upload.uploadUrl,
        bytes: bytes,
        contentType: contentType,
      );
      final nextKeys = [..._imageKeys, upload.imageKey];
      final profileData = <String, dynamic>{
        'active': _active,
        'displayName': _displayName.text.trim(),
        'description': _description.text.trim(),
        'offerings': _offerings.text.trim(),
        'website': _website.text.trim(),
        'phoneNumbers': _lines(_phones.text, max: 5),
        'socialLinks': _lines(_socialLinks.text, max: 10),
        'imageKeys': nextKeys,
      };
      final saved = _ownerType == 'USER'
          ? await api.savePersonalProfile(_role, profileData)
          : await api.saveOrganizationProfile(ownerId, _role, profileData);
      if (!mounted) return;
      setState(() {
        _imageKeys = _strings(saved['imageKeys']);
        _imageUrls = _strings(saved['imageUrls']);
      });
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _uploadingImage = false);
    }
  }

  Future<void> _createOrganization() async {
    final name = _newOrganization.text.trim();
    if (name.isEmpty || _creatingOrganization) return;
    setState(() => _creatingOrganization = true);
    try {
      final created = await context
          .read<ProfessionalProfilesApi>()
          .createOrganization(name);
      await _load();
      if (!mounted) return;
      setState(() {
        final createdId = created['organizationId'] as String?;
        if (createdId != null &&
            !_organizations.any((item) =>
                _map(item['organization'])['organizationId'] == createdId)) {
          _organizations = [
            {
              'organization': created,
              'owner': true,
              'profiles': const <Map<String, dynamic>>[],
            },
            ..._organizations,
          ];
        }
        _ownerType = 'ORG';
        _ownerId = createdId;
      });
      _loadSelectedProfile();
      _newOrganization.clear();
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _creatingOrganization = false);
    }
  }

  Future<void> _addMember() async {
    final organization = _selectedOrganization;
    final org = _map(organization?['organization']);
    final id = org['organizationId'] as String?;
    final email = _newMemberEmail.text.trim();
    if (id == null || email.isEmpty || _addingMember) return;
    setState(() => _addingMember = true);
    try {
      await context
          .read<ProfessionalProfilesApi>()
          .addOrganizationMember(id, email);
      _newMemberEmail.clear();
      await _loadMembers();
    } catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _addingMember = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final organization = _selectedOrganization;
    final org = _map(organization?['organization']);
    final selectedOwner = _ownerType == 'USER' ? 'USER' : _ownerId ?? 'USER';
    return Scaffold(
      appBar: AppBar(title: const Text('Perfiles profesionales')),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                const Text(
                  'Activa uno o ambos roles y completa la vitrina que verán los asistentes.',
                ),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  key: ValueKey(selectedOwner),
                  initialValue: selectedOwner,
                  decoration: const InputDecoration(
                    labelText: 'Identidad del perfil',
                    border: OutlineInputBorder(),
                  ),
                  items: [
                    const DropdownMenuItem(
                      value: 'USER',
                      child: Text('Mi perfil personal'),
                    ),
                    ..._organizations.map((view) {
                      final company = _map(view['organization']);
                      return DropdownMenuItem(
                        value: company['organizationId'] as String,
                        child: Text(
                            company['displayName'] as String? ?? 'Empresa'),
                      );
                    }),
                  ],
                  onChanged: (value) {
                    if (value != null) _selectOwner(value);
                  },
                ),
                if (_nextOrganizationsToken != null)
                  TextButton(
                    onPressed: () => _load(appendOrganizations: true),
                    child: const Text('Cargar más empresas'),
                  ),
                const SizedBox(height: 12),
                SegmentedButton<String>(
                  segments: const [
                    ButtonSegment(
                      value: 'PHOTOGRAPHER',
                      label: Text('Fotógrafo'),
                      icon: Icon(Icons.camera_alt_outlined),
                    ),
                    ButtonSegment(
                      value: 'ORGANIZER',
                      label: Text('Organizador'),
                      icon: Icon(Icons.event_outlined),
                    ),
                  ],
                  selected: {_role},
                  onSelectionChanged: (value) => _selectRole(value.first),
                ),
                const SizedBox(height: 12),
                SwitchListTile(
                  contentPadding: EdgeInsets.zero,
                  title: const Text('Perfil activo'),
                  value: _active,
                  onChanged: _isOwner
                      ? (value) => setState(() => _active = value)
                      : null,
                ),
                TextField(
                  controller: _displayName,
                  enabled: _isOwner,
                  decoration:
                      const InputDecoration(labelText: 'Nombre público'),
                ),
                TextField(
                  controller: _description,
                  enabled: _isOwner,
                  maxLines: 3,
                  decoration: const InputDecoration(labelText: 'Descripción'),
                ),
                TextField(
                  controller: _offerings,
                  enabled: _isOwner,
                  maxLines: 3,
                  decoration: const InputDecoration(
                    labelText: 'Servicios y ofertas',
                  ),
                ),
                TextField(
                  controller: _website,
                  enabled: _isOwner,
                  decoration: const InputDecoration(labelText: 'Sitio web'),
                ),
                TextField(
                  controller: _phones,
                  enabled: _isOwner,
                  maxLines: 3,
                  decoration: const InputDecoration(
                    labelText: 'Teléfonos (uno por línea, máximo 5)',
                  ),
                ),
                TextField(
                  controller: _socialLinks,
                  enabled: _isOwner,
                  maxLines: 3,
                  decoration: const InputDecoration(
                    labelText:
                        'Redes sociales (un enlace por línea, máximo 10)',
                  ),
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    const Expanded(
                      child: Text('Portafolio (máximo 12 imágenes)'),
                    ),
                    TextButton.icon(
                      onPressed: !_isOwner ||
                              _uploadingImage ||
                              _imageKeys.length >= 12
                          ? null
                          : _addImage,
                      icon: _uploadingImage
                          ? const SizedBox(
                              width: 16,
                              height: 16,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Icon(Icons.add_photo_alternate_outlined),
                      label: const Text('Agregar'),
                    ),
                  ],
                ),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: List.generate(_imageKeys.length, (index) {
                    final url =
                        index < _imageUrls.length ? _imageUrls[index] : '';
                    return Stack(
                      children: [
                        ClipRRect(
                          borderRadius: BorderRadius.circular(8),
                          child: SizedBox(
                            width: 88,
                            height: 88,
                            child: url.isEmpty
                                ? const ColoredBox(
                                    color: Color(0xFFE8E5E1),
                                    child: Icon(Icons.image_outlined),
                                  )
                                : Image.network(url, fit: BoxFit.cover),
                          ),
                        ),
                        if (_isOwner)
                          Positioned(
                            right: 2,
                            top: 2,
                            child: IconButton(
                              visualDensity: VisualDensity.compact,
                              onPressed: () => setState(() {
                                _imageKeys = [..._imageKeys]..removeAt(index);
                                if (index < _imageUrls.length) {
                                  _imageUrls = [..._imageUrls]..removeAt(index);
                                }
                              }),
                              icon: const Icon(Icons.close, size: 16),
                              style: IconButton.styleFrom(
                                backgroundColor: Colors.white,
                              ),
                            ),
                          ),
                      ],
                    );
                  }),
                ),
                if (_ownerType == 'ORG' && _isOwner) ...[
                  const SizedBox(height: 20),
                  const Divider(),
                  const Text(
                    'Miembros de la empresa',
                    style: TextStyle(fontWeight: FontWeight.w800),
                  ),
                  Row(
                    children: [
                      Expanded(
                        child: TextField(
                          controller: _newMemberEmail,
                          keyboardType: TextInputType.emailAddress,
                          decoration: const InputDecoration(
                            labelText: 'Correo de una cuenta Ones',
                          ),
                        ),
                      ),
                      IconButton(
                        onPressed: _addingMember ? null : _addMember,
                        icon: const Icon(Icons.person_add_alt_1),
                      ),
                    ],
                  ),
                  ..._members.map((member) {
                    final userId = member['userId'] as String? ?? '';
                    return ListTile(
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      leading: const Icon(Icons.person_outline),
                      title: Text(member['email'] as String? ?? userId),
                      trailing: userId.isEmpty || userId == _ownerId
                          ? null
                          : IconButton(
                              tooltip: 'Quitar miembro',
                              onPressed: () async {
                                try {
                                  await context
                                      .read<ProfessionalProfilesApi>()
                                      .removeOrganizationMember(
                                        org['organizationId'] as String,
                                        userId,
                                      );
                                  await _loadMembers();
                                } catch (error) {
                                  if (mounted) {
                                    setState(() => _error = error);
                                  }
                                }
                              },
                              icon: const Icon(Icons.person_remove_outlined),
                            ),
                    );
                  }),
                  if (_membersNextToken != null)
                    TextButton(
                      onPressed: () => _loadMembers(append: true),
                      child: const Text('Cargar más miembros'),
                    ),
                ],
                const SizedBox(height: 16),
                if (_ownerType == 'USER' || _isOwner)
                  FilledButton(
                    onPressed: _saving ? null : _save,
                    child: Text(_saving ? 'Guardando…' : 'Guardar perfil'),
                  )
                else
                  const Text(
                    'Solo el propietario de la empresa puede editar su vitrina.',
                  ),
                const SizedBox(height: 20),
                const Divider(),
                const Text(
                  '¿Tienes una empresa?',
                  style: TextStyle(fontWeight: FontWeight.w800),
                ),
                Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _newOrganization,
                        decoration: const InputDecoration(
                          labelText: 'Nombre de empresa',
                        ),
                      ),
                    ),
                    IconButton(
                      onPressed:
                          _creatingOrganization ? null : _createOrganization,
                      icon: const Icon(Icons.add_business_outlined),
                    ),
                  ],
                ),
                if (org.isNotEmpty && !_isOwner)
                  Text('Empresa: ${org['displayName'] ?? ''}'),
                if (_error != null)
                  Padding(
                    padding: const EdgeInsets.only(top: 12),
                    child: Text(
                      'Error: $_error',
                      style: const TextStyle(color: Colors.red),
                    ),
                  ),
              ],
            ),
    );
  }

  static List<String> _lines(String value, {required int max}) => value
      .split('\n')
      .map((line) => line.trim())
      .where((line) => line.isNotEmpty)
      .take(max)
      .toList(growable: false);

  static Map<String, dynamic> _map(dynamic value) =>
      value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};

  static List<Map<String, dynamic>> _list(dynamic value) => value is List
      ? value
          .whereType<Map>()
          .map((item) => Map<String, dynamic>.from(item))
          .toList(growable: false)
      : const [];

  static List<String> _strings(dynamic value) => value is List
      ? value.whereType<String>().toList(growable: false)
      : const [];
}
