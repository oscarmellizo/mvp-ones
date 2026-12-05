import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/ui/ones_colors.dart';
import '../../../auth/presentation/auth_controller.dart';
import '../../domain/event.dart';
import '../../domain/master_events_repository.dart';
import '../events_controller.dart';
import 'master_event_admin_operations.dart';

class MasterEventAdminPage extends StatefulWidget {
  final Event event;

  const MasterEventAdminPage({super.key, required this.event});

  @override
  State<MasterEventAdminPage> createState() => _MasterEventAdminPageState();
}

class _MasterEventAdminPageState extends State<MasterEventAdminPage> {
  final _formKey = GlobalKey<FormState>();
  late final TextEditingController _nameController;
  late final TextEditingController _priceController;
  late final TextEditingController _currencyController;
  late final TextEditingController _collaboratorUserIdController;
  List<MasterCollaborator> _collaborators = const [];
  bool _loadingCollaborators = false;
  bool _assigningCollaborator = false;
  bool _published = false;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _nameController = TextEditingController(text: widget.event.packageName);
    _priceController = TextEditingController(text: widget.event.packagePrice);
    _currencyController = TextEditingController(
      text: widget.event.packageCurrency ?? 'COP',
    );
    _collaboratorUserIdController = TextEditingController();
    _published = widget.event.masterPublished;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && context.read<AuthController>().isAdmin) {
        _loadCollaborators();
      }
    });
  }

  @override
  void dispose() {
    _nameController.dispose();
    _priceController.dispose();
    _currencyController.dispose();
    _collaboratorUserIdController.dispose();
    super.dispose();
  }

  Future<void> _loadCollaborators() async {
    if (!mounted) return;
    setState(() => _loadingCollaborators = true);
    try {
      final collaborators = await context
          .read<EventsController>()
          .listMasterCollaborators(widget.event.id);
      if (mounted) setState(() => _collaborators = collaborators);
    } catch (_) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
        content: Text('No se pudieron cargar los fotógrafos asignados.'),
      ));
    } finally {
      if (mounted) setState(() => _loadingCollaborators = false);
    }
  }

  Future<void> _assignPhotographer() async {
    final userId = _collaboratorUserIdController.text.trim();
    if (userId.isEmpty || _assigningCollaborator) return;
    setState(() => _assigningCollaborator = true);
    try {
      await context.read<EventsController>().assignMasterPhotographer(
            eventId: widget.event.id,
            userId: userId,
          );
      if (!mounted) return;
      _collaboratorUserIdController.clear();
      await _loadCollaborators();
    } catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(error.toString())),
      );
    } finally {
      if (mounted) setState(() => _assigningCollaborator = false);
    }
  }

  Future<void> _revokePhotographer(String userId) async {
    try {
      await context.read<EventsController>().revokeMasterPhotographer(
            eventId: widget.event.id,
            userId: userId,
          );
      if (!mounted) return;
      await _loadCollaborators();
    } catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(error.toString())),
      );
    }
  }

  Future<void> _save() async {
    if (!_formKey.currentState!.validate() || _saving) return;
    setState(() => _saving = true);
    try {
      await context.read<EventsController>().updateMasterEvent(
            eventId: widget.event.id,
            published: _published,
            packageName: _nameController.text.trim(),
            packagePrice: _priceController.text.trim(),
            packageCurrency: _currencyController.text.trim().toUpperCase(),
          );
      if (!mounted) return;
      Navigator.of(context).pop(true);
    } catch (error) {
      if (!mounted) return;
      final message = error is Exception
          ? error.toString()
          : 'No se pudo guardar la configuración.';
      ScaffoldMessenger.of(context)
        ..clearSnackBars()
        ..showSnackBar(SnackBar(content: Text(message)));
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final translations = context.watch<TranslationsService>();
    if (!context.watch<AuthController>().isAdmin) {
      return Scaffold(
        appBar: AppBar(),
        body: Center(
          child: Text(translations.translate(
            'master_event.admin_required',
            fallback:
                'Solo el equipo administrador de Ones puede gestionar este evento.',
          )),
        ),
      );
    }
    return Scaffold(
      backgroundColor: OnesColors.surfaceWarm,
      appBar: AppBar(
        title: Text(translations.translate(
          'master_event.manage_title',
          fallback: 'Administrar carrera oficial',
        )),
      ),
      body: SafeArea(
        child: Form(
          key: _formKey,
          child: ListView(
            padding: const EdgeInsets.all(16),
            children: [
              Text(
                widget.event.title,
                style: const TextStyle(
                  color: OnesColors.black,
                  fontSize: 22,
                  fontWeight: FontWeight.w900,
                ),
              ),
              const SizedBox(height: 16),
              TextFormField(
                controller: _nameController,
                maxLength: 120,
                decoration: InputDecoration(
                  labelText: translations.translate(
                    'master_event.package_name',
                    fallback: 'Nombre del paquete',
                  ),
                ),
                validator: (value) => value == null || value.trim().isEmpty
                    ? 'Campo obligatorio'
                    : null,
              ),
              const SizedBox(height: 8),
              TextFormField(
                controller: _priceController,
                keyboardType:
                    const TextInputType.numberWithOptions(decimal: true),
                decoration: InputDecoration(
                  labelText: translations.translate(
                    'master_event.package_price',
                    fallback: 'Precio informativo',
                  ),
                  helperText: translations.translate(
                    'master_event.no_payment',
                    fallback: 'Ones no procesa pagos en esta versión.',
                  ),
                ),
                validator: (value) {
                  final amount = value?.trim() ?? '';
                  if (!RegExp(r'^\d+(\.\d{1,4})?$').hasMatch(amount)) {
                    return 'Ingresa un valor decimal válido (máximo 4 decimales).';
                  }
                  return null;
                },
              ),
              const SizedBox(height: 8),
              TextFormField(
                controller: _currencyController,
                maxLength: 3,
                textCapitalization: TextCapitalization.characters,
                decoration: InputDecoration(
                  labelText: translations.translate(
                    'master_event.currency',
                    fallback: 'Moneda ISO 4217',
                  ),
                ),
                validator: (value) =>
                    RegExp(r'^[A-Za-z]{3}$').hasMatch(value?.trim() ?? '')
                        ? null
                        : 'Ingresa el código de tres letras de una moneda.',
              ),
              const SizedBox(height: 12),
              SwitchListTile(
                contentPadding: EdgeInsets.zero,
                value: _published,
                onChanged: _saving
                    ? null
                    : (value) => setState(() => _published = value),
                title: Text(translations.translate(
                  'master_event.publish',
                  fallback: 'Visible en Discovery',
                )),
                subtitle: Text(translations.translate(
                  'master_event.publish_window',
                  fallback:
                      'La publicación y las solicitudes cierran 30 días después de la fecha final.',
                )),
              ),
              const SizedBox(height: 20),
              Text(
                translations.translate(
                  'master_event.photographers',
                  fallback: 'Fotógrafos autorizados',
                ),
                style: const TextStyle(
                  color: OnesColors.black,
                  fontWeight: FontWeight.w900,
                  fontSize: 17,
                ),
              ),
              const SizedBox(height: 4),
              Text(translations.translate(
                'master_event.photographers_help',
                fallback: 'La asignación da acceso solo a este evento Máster.',
              )),
              Row(
                children: [
                  Expanded(
                    child: TextField(
                      controller: _collaboratorUserIdController,
                      decoration: InputDecoration(
                        labelText: translations.translate(
                          'master_event.photographer_user_id',
                          fallback: 'ID de usuario existente',
                        ),
                      ),
                    ),
                  ),
                  IconButton(
                    onPressed:
                        _assigningCollaborator ? null : _assignPhotographer,
                    icon: _assigningCollaborator
                        ? const SizedBox(
                            width: 18,
                            height: 18,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : const Icon(Icons.person_add_alt_1),
                  ),
                ],
              ),
              if (_loadingCollaborators)
                const LinearProgressIndicator()
              else if (_collaborators.isEmpty)
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Text(translations.translate(
                    'master_event.no_photographers',
                    fallback: 'Aún no hay fotógrafos asignados.',
                  )),
                )
              else
                ..._collaborators.map(
                  (collaborator) => ListTile(
                    contentPadding: EdgeInsets.zero,
                    leading: const Icon(Icons.camera_alt_outlined),
                    title: Text(collaborator.userId),
                    subtitle: Text(collaborator.role),
                    trailing: IconButton(
                      tooltip: translations.translate(
                        'master_event.revoke_photographer',
                        fallback: 'Revocar acceso',
                      ),
                      onPressed: () => _revokePhotographer(collaborator.userId),
                      icon: const Icon(Icons.remove_circle_outline),
                    ),
                  ),
                ),
              MasterEventAdminOperations(eventId: widget.event.id),
              const SizedBox(height: 18),
              FilledButton(
                onPressed: _saving ? null : _save,
                child: _saving
                    ? const SizedBox(
                        width: 20,
                        height: 20,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : Text(translations.translate(
                        'common.save',
                        fallback: 'Guardar',
                      )),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
