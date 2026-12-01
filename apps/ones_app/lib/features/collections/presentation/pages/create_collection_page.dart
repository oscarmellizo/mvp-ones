import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/ui/ones_colors.dart';
import '../../adapters/api/collection_covers_api_repository.dart';
import '../../domain/collection.dart';
import '../collections_controller.dart';
import 'collection_detail_page.dart';

class CreateCollectionPage extends StatefulWidget {
  const CreateCollectionPage({super.key});

  @override
  State<CreateCollectionPage> createState() => _CreateCollectionPageState();
}

class _CreateCollectionPageState extends State<CreateCollectionPage> {
  final _formKey = GlobalKey<FormState>();
  final _nameController = TextEditingController();
  final _descriptionController = TextEditingController();
  final _inviteesController = TextEditingController();
  CollectionType _type = CollectionType.family;
  bool _saving = false;
  bool _coverBusy = false;
  String? _error;
  String? _coverError;
  String? _coverId;
  String? _reservationId;
  String? _previewUrl;
  Uint8List? _localCoverBytes;
  String _localCoverContentType = 'image/jpeg';
  OnesCollection? _createdCollection;
  double? _uploadProgress;

  @override
  void dispose() {
    _nameController.dispose();
    _descriptionController.dispose();
    _inviteesController.dispose();
    super.dispose();
  }

  List<String> _emails() => _inviteesController.text
      .split(RegExp(r'[,;\n]'))
      .map((email) => email.trim().toLowerCase())
      .where((email) => email.isNotEmpty)
      .toSet()
      .toList(growable: false);

  Future<void> _generateCover() async {
    final name = _nameController.text.trim();
    if (name.isEmpty) {
      setState(() {
        _coverError =
            'Escribe el nombre de la colección antes de generar una portada.';
      });
      return;
    }
    setState(() {
      _coverBusy = true;
      _coverError = null;
    });
    try {
      final repository = context.read<CollectionCoversApiRepository>();
      final oldCoverId = _coverId;
      setState(() {
        _coverId = null;
        _previewUrl = null;
        _reservationId = null;
      });
      if (oldCoverId != null) {
        try {
          await repository.cancel(oldCoverId);
        } catch (_) {
          // Expired previews are cleaned up by the temporary bucket lifecycle rule.
        }
      }
      final preview = await repository.generate(
        name: name,
        type: _type.apiValue,
        description: _descriptionController.text.trim(),
      );
      if (!mounted) return;
      setState(() {
        _coverId = preview.coverId;
        _previewUrl = preview.previewUrl;
        _reservationId = null;
        _localCoverBytes = null;
      });
    } catch (error) {
      if (mounted) {
        setState(() => _coverError = collectionCoverFailureMessage(
              error,
              'No pudimos generar la portada. Puedes intentarlo de nuevo o continuar sin ella.',
            ));
      }
    } finally {
      if (mounted) setState(() => _coverBusy = false);
    }
  }

  Future<void> _acceptCoverPreview() async {
    final id = _coverId;
    if (id == null) return;
    setState(() {
      _coverBusy = true;
      _coverError = null;
    });
    try {
      final reservation =
          await context.read<CollectionCoversApiRepository>().accept(id);
      if (mounted) setState(() => _reservationId = reservation);
    } catch (error) {
      if (mounted) {
        setState(() => _coverError = collectionCoverFailureMessage(
              error,
              'No pudimos guardar esta portada. Vuelve a intentarlo.',
            ));
      }
    } finally {
      if (mounted) setState(() => _coverBusy = false);
    }
  }

  Future<void> _pickCover() async {
    final result = await FilePicker.platform.pickFiles(
      type: FileType.image,
      withData: true,
    );
    if (!mounted || result == null || result.files.isEmpty) return;
    final file = result.files.single;
    final bytes = file.bytes;
    if (bytes == null || bytes.isEmpty) {
      setState(() => _coverError = 'No pudimos leer la imagen seleccionada.');
      return;
    }
    if (bytes.length > 10 * 1024 * 1024) {
      setState(() => _coverError = 'La imagen debe pesar menos de 10 MB.');
      return;
    }
    final extension = (file.extension ?? '').toLowerCase();
    if (!const {'jpg', 'jpeg', 'png'}.contains(extension)) {
      setState(() => _coverError = 'Selecciona una imagen PNG o JPEG.');
      return;
    }
    setState(() {
      _localCoverBytes = bytes;
      _localCoverContentType = extension == 'png' ? 'image/png' : 'image/jpeg';
      _coverId = null;
      _previewUrl = null;
      _reservationId = null;
      _coverError = null;
    });
  }

  Future<void> _finishWithCollection(OnesCollection collection) async {
    if (!mounted) return;
    Navigator.of(context).pushReplacement(
      MaterialPageRoute<void>(
        builder: (_) => CollectionDetailPage(collection: collection),
      ),
    );
  }

  Future<void> _applySelectedCover(OnesCollection collection) async {
    final repository = context.read<CollectionCoversApiRepository>();
    if (_reservationId case final reservationId?) {
      await repository.setFromReservation(
        collectionId: collection.id,
        reservationId: reservationId,
      );
    } else if (_localCoverBytes case final bytes?) {
      final upload = await repository.presignUpload(
        collectionId: collection.id,
        contentType: _localCoverContentType,
      );
      await Dio().put(
        upload.uploadUrl,
        data: bytes,
        options: Options(headers: {'Content-Type': _localCoverContentType}),
        onSendProgress: (sent, total) {
          if (mounted && total > 0) {
            setState(() => _uploadProgress = sent / total);
          }
        },
      );
      await repository.setFromUpload(
        collectionId: collection.id,
        uploadKey: upload.uploadKey,
      );
    }
  }

  Future<void> _submit() async {
    if (_createdCollection == null && !_formKey.currentState!.validate()) {
      return;
    }
    setState(() {
      _saving = true;
      _error = null;
      _coverError = null;
    });
    try {
      final collection = _createdCollection ??
          await context.read<CollectionsController>().create(
                name: _nameController.text.trim(),
                type: _type,
                description: _descriptionController.text.trim(),
                inviteeEmails: _type == CollectionType.private ? [] : _emails(),
              );
      _createdCollection = collection;
      if (_reservationId != null || _localCoverBytes != null) {
        setState(() => _coverBusy = true);
        try {
          await _applySelectedCover(collection);
          _reservationId = null;
          _localCoverBytes = null;
        } catch (error) {
          if (mounted) {
            setState(() => _coverError = collectionCoverFailureMessage(
                  error,
                  'La colección ya se creó, pero no pudimos guardar la portada. Reintenta o continúa sin portada.',
                ));
          }
          return;
        } finally {
          if (mounted) setState(() => _coverBusy = false);
        }
      }
      await _finishWithCollection(collection);
    } catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final t = context.watch<TranslationsService>();
    final language = t.getCurrentLanguage();
    final privateType = _type == CollectionType.private;

    return Scaffold(
      backgroundColor: OnesColors.surfaceWarm,
      appBar: AppBar(
        title: Text(t.translate(
          'collections.create',
          fallback: 'Nueva colección',
        )),
      ),
      body: SafeArea(
        child: Form(
          key: _formKey,
          child: ListView(
            padding: const EdgeInsets.fromLTRB(20, 12, 20, 28),
            children: [
              Text(
                t.translate(
                  'collections.create_intro',
                  fallback: 'Un espacio para guardar recuerdos juntos.',
                ),
                style: Theme.of(context).textTheme.bodyLarge?.copyWith(
                      color: OnesColors.inkSoft,
                    ),
              ),
              const SizedBox(height: 22),
              TextFormField(
                controller: _nameController,
                autofocus: true,
                maxLength: 100,
                textCapitalization: TextCapitalization.sentences,
                decoration: InputDecoration(
                  labelText:
                      t.translate('collections.name', fallback: 'Nombre'),
                  hintText: t.translate(
                    'collections.name_hint',
                    fallback: 'Ej. Viajes de la familia',
                  ),
                ),
                validator: (value) => value == null || value.trim().isEmpty
                    ? t.translate(
                        'collections.name_required',
                        fallback: 'Escribe un nombre para continuar.',
                      )
                    : null,
              ),
              const SizedBox(height: 12),
              Text(
                t.translate('collections.type', fallback: 'Tipo de colección'),
                style: const TextStyle(
                  color: OnesColors.purpleDeep,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 10),
              GridView.builder(
                shrinkWrap: true,
                physics: const NeverScrollableScrollPhysics(),
                itemCount: CollectionType.values.length,
                gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: 3,
                  crossAxisSpacing: 8,
                  mainAxisSpacing: 8,
                  childAspectRatio: 1.15,
                ),
                itemBuilder: (context, index) {
                  final type = CollectionType.values[index];
                  return _CollectionTypeCard(
                    type: type,
                    label: type.label(language),
                    selected: _type == type,
                    onTap: () => setState(() => _type = type),
                  );
                },
              ),
              const SizedBox(height: 10),
              Text(
                _typeDescription(t, _type),
                style: const TextStyle(
                  color: OnesColors.inkSoft,
                  fontSize: 13,
                ),
              ),
              const SizedBox(height: 16),
              TextFormField(
                controller: _descriptionController,
                maxLength: 500,
                maxLines: 3,
                textCapitalization: TextCapitalization.sentences,
                decoration: InputDecoration(
                  labelText: t.translate(
                    'collections.description_optional',
                    fallback: 'Descripción (opcional)',
                  ),
                  alignLabelWithHint: true,
                ),
              ),
              const SizedBox(height: 16),
              Text(
                t.translate('collections.cover_optional',
                    fallback: 'Portada (opcional)'),
                style: const TextStyle(
                  color: OnesColors.purpleDeep,
                  fontWeight: FontWeight.w800,
                ),
              ),
              const SizedBox(height: 8),
              if (_previewUrl != null || _localCoverBytes != null)
                ClipRRect(
                  borderRadius: BorderRadius.circular(16),
                  child: _previewUrl != null
                      ? Image.network(_previewUrl!,
                          height: 150,
                          width: double.infinity,
                          fit: BoxFit.cover,
                          errorBuilder: (_, __, ___) => Container(
                                height: 150,
                                alignment: Alignment.center,
                                color: OnesColors.surfaceWarm,
                                child: const Text(
                                  'No se pudo cargar la vista previa. Intenta generarla otra vez.',
                                  textAlign: TextAlign.center,
                                ),
                              ))
                      : Image.memory(_localCoverBytes!,
                          height: 150,
                          width: double.infinity,
                          fit: BoxFit.cover),
                ),
              if (_reservationId != null)
                const Padding(
                  padding: EdgeInsets.only(top: 6),
                  child: Text('Portada lista para guardar con la colección.'),
                ),
              if (_uploadProgress != null)
                LinearProgressIndicator(value: _uploadProgress),
              Wrap(
                spacing: 8,
                runSpacing: 8,
                children: [
                  OutlinedButton.icon(
                    onPressed: _saving ||
                            _coverBusy ||
                            _nameController.text.trim().isEmpty
                        ? null
                        : _generateCover,
                    icon: const Icon(Icons.auto_awesome_outlined),
                    label: Text(_coverBusy
                        ? 'Procesando…'
                        : _previewUrl == null
                            ? 'Generar con IA'
                            : 'Generar otra'),
                  ),
                  OutlinedButton.icon(
                    onPressed: _saving || _coverBusy ? null : _pickCover,
                    icon: const Icon(Icons.upload_outlined),
                    label: const Text('Subir imagen'),
                  ),
                  if (_previewUrl != null && _reservationId == null)
                    FilledButton.tonal(
                      onPressed: _coverBusy ? null : _acceptCoverPreview,
                      child: const Text('Usar portada'),
                    ),
                  if (_previewUrl != null || _localCoverBytes != null)
                    TextButton(
                      onPressed: _coverBusy
                          ? null
                          : () {
                              setState(() {
                                _previewUrl = null;
                                _coverId = null;
                                _reservationId = null;
                                _localCoverBytes = null;
                              });
                            },
                      child: const Text('Quitar'),
                    ),
                ],
              ),
              if (_coverError != null) ...[
                const SizedBox(height: 6),
                Text(_coverError!,
                    style: const TextStyle(color: OnesColors.danger)),
                if (_createdCollection != null)
                  TextButton(
                    onPressed: () => _finishWithCollection(_createdCollection!),
                    child: const Text('Continuar sin portada'),
                  ),
              ],
              if (!privateType) ...[
                const SizedBox(height: 12),
                TextFormField(
                  controller: _inviteesController,
                  keyboardType: TextInputType.emailAddress,
                  maxLines: 3,
                  decoration: InputDecoration(
                    labelText: _type == CollectionType.couple
                        ? t.translate(
                            'collections.partner_email',
                            fallback: 'Correo de tu pareja',
                          )
                        : t.translate(
                            'collections.invitees_optional',
                            fallback: 'Invitar por correo (opcional)',
                          ),
                    hintText: _type == CollectionType.couple
                        ? 'nombre@correo.com'
                        : 'nombre@correo.com, otra@correo.com',
                    helperText: _type == CollectionType.couple
                        ? t.translate(
                            'collections.partner_required_help',
                            fallback:
                                'La colección Pareja necesita una invitación para crearse.',
                          )
                        : t.translate(
                            'collections.invitees_help',
                            fallback:
                                'Puedes invitar más personas después de crearla.',
                          ),
                  ),
                  validator: (_) {
                    final emails = _emails();
                    if (_type == CollectionType.couple && emails.length != 1) {
                      return t.translate(
                        'collections.partner_required',
                        fallback: 'Agrega el correo de una persona.',
                      );
                    }
                    if (emails.any((email) => !email.contains('@'))) {
                      return t.translate(
                        'collections.email_invalid',
                        fallback: 'Revisa los correos ingresados.',
                      );
                    }
                    return null;
                  },
                ),
              ] else
                Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Text(
                    t.translate(
                      'collections.private_help',
                      fallback:
                          'Solo tú podrás entrar a esta colección. Aun así, puedes compartir fotos individuales.',
                    ),
                    style: const TextStyle(color: OnesColors.inkSoft),
                  ),
                ),
              if (_error != null) ...[
                const SizedBox(height: 12),
                Text(_error!, style: const TextStyle(color: OnesColors.danger)),
              ],
              const SizedBox(height: 22),
              FilledButton.icon(
                onPressed: _saving ? null : _submit,
                icon: _saving
                    ? const SizedBox(
                        width: 18,
                        height: 18,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(Icons.collections_bookmark_outlined),
                label: Text(t.translate(
                  'collections.create',
                  fallback: 'Crear colección',
                )),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

String _typeDescription(TranslationsService translations, CollectionType type) {
  final details = switch (type) {
    CollectionType.private => (
        'collections.type_private_help',
        'Solo tú podrás entrar. Aun así, puedes compartir fotos individuales.'
      ),
    CollectionType.couple => (
        'collections.type_couple_help',
        'Comparte este espacio con una persona.'
      ),
    CollectionType.family => (
        'collections.type_family_help',
        'Reúne recuerdos para compartir con tu familia.'
      ),
    CollectionType.friends => (
        'collections.type_friends_help',
        'Reúne recuerdos para compartir con tus amigos.'
      ),
    CollectionType.pets => (
        'collections.type_pets_help',
        'Guarda recuerdos de tus mascotas y compártelos con sus cuidadores.'
      ),
    CollectionType.travel => (
        'collections.type_travel_help',
        'Organiza las fotos de un viaje con las personas que lo vivieron.'
      ),
    CollectionType.home => (
        'collections.type_home_help',
        'Reúne recuerdos, avances y proyectos relacionados con tu hogar.'
      ),
    CollectionType.projects => (
        'collections.type_projects_help',
        'Organiza fotos de un proyecto con sus participantes.'
      ),
    CollectionType.other => (
        'collections.type_other_help',
        'Crea un espacio compartido para cualquier otro propósito.'
      ),
  };
  return translations.translate(details.$1, fallback: details.$2);
}

class _CollectionTypeCard extends StatelessWidget {
  final CollectionType type;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  const _CollectionTypeCard({
    required this.type,
    required this.label,
    required this.selected,
    required this.onTap,
  });

  IconData get _icon => switch (type) {
        CollectionType.private => Icons.lock_outline,
        CollectionType.couple => Icons.favorite_border,
        CollectionType.family => Icons.family_restroom,
        CollectionType.friends => Icons.groups_outlined,
        CollectionType.pets => Icons.pets_outlined,
        CollectionType.travel => Icons.flight_takeoff_outlined,
        CollectionType.home => Icons.home_outlined,
        CollectionType.projects => Icons.work_outline,
        CollectionType.other => Icons.category_outlined,
      };

  @override
  Widget build(BuildContext context) {
    return Semantics(
      button: true,
      selected: selected,
      label: label,
      child: Material(
        color: OnesColors.white,
        borderRadius: BorderRadius.circular(16),
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(16),
          child: DecoratedBox(
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(16),
              border: Border.all(
                color:
                    selected ? OnesColors.purpleMid : OnesColors.surfaceMuted,
                width: selected ? 2 : 1,
              ),
            ),
            child: Stack(
              children: [
                Center(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(_icon, color: OnesColors.purpleDeep, size: 27),
                      const SizedBox(height: 6),
                      Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 4),
                        child: Text(
                          label,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          textAlign: TextAlign.center,
                          style: const TextStyle(
                            color: OnesColors.purpleDeep,
                            fontSize: 12,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                      ),
                    ],
                  ),
                ),
                if (selected)
                  const Positioned(
                    top: 5,
                    right: 5,
                    child: Icon(
                      Icons.check_circle,
                      size: 17,
                      color: OnesColors.purpleMid,
                    ),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
