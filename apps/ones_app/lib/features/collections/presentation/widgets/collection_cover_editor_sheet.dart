import 'package:dio/dio.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../../core/ui/ones_colors.dart';
import '../../adapters/api/collection_covers_api_repository.dart';
import '../../domain/collection.dart';

class CollectionCoverEditorSheet extends StatefulWidget {
  final OnesCollection collection;

  const CollectionCoverEditorSheet({super.key, required this.collection});

  @override
  State<CollectionCoverEditorSheet> createState() =>
      _CollectionCoverEditorSheetState();
}

class _CollectionCoverEditorSheetState
    extends State<CollectionCoverEditorSheet> {
  String? _coverId;
  String? _previewUrl;
  bool _busy = false;
  String? _error;
  double? _progress;

  Future<void> _generate() async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final repository = context.read<CollectionCoversApiRepository>();
      final oldCoverId = _coverId;
      setState(() {
        _coverId = null;
        _previewUrl = null;
      });
      if (oldCoverId != null) {
        try {
          await repository.cancel(oldCoverId);
        } catch (_) {
          // Expired previews are cleaned up by the temporary bucket lifecycle rule.
        }
      }
      final preview = await repository.generate(
        name: widget.collection.name,
        description: widget.collection.description,
        type: widget.collection.type.apiValue,
      );
      if (mounted) {
        setState(() {
          _coverId = preview.coverId;
          _previewUrl = preview.previewUrl;
        });
      }
    } catch (error) {
      if (mounted) {
        setState(() => _error = collectionCoverFailureMessage(
            error, 'No pudimos generar la portada.'));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _acceptPreview() async {
    final id = _coverId;
    if (id == null) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final repository = context.read<CollectionCoversApiRepository>();
      final reservationId = await repository.accept(id);
      await repository.setFromReservation(
        collectionId: widget.collection.id,
        reservationId: reservationId,
      );
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (mounted) {
        setState(() => _error = collectionCoverFailureMessage(
            error, 'No pudimos guardar la portada.'));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _upload() async {
    final result = await FilePicker.platform.pickFiles(
      type: FileType.image,
      withData: true,
    );
    if (!mounted || result == null || result.files.isEmpty) return;
    final file = result.files.single;
    final bytes = file.bytes;
    final extension = (file.extension ?? '').toLowerCase();
    if (bytes == null ||
        bytes.isEmpty ||
        !const {'jpg', 'jpeg', 'png'}.contains(extension)) {
      setState(() => _error = 'Selecciona una imagen PNG o JPEG.');
      return;
    }
    if (bytes.length > 10 * 1024 * 1024) {
      setState(() => _error = 'La imagen debe pesar menos de 10 MB.');
      return;
    }
    final contentType = extension == 'png' ? 'image/png' : 'image/jpeg';
    setState(() {
      _busy = true;
      _error = null;
      _progress = 0;
    });
    var uploadStage = 'solicitar la autorización de subida';
    try {
      final repository = context.read<CollectionCoversApiRepository>();
      final upload = await repository.presignUpload(
        collectionId: widget.collection.id,
        contentType: contentType,
      );
      uploadStage = 'subir la imagen al almacenamiento';
      await Dio().put(
        upload.uploadUrl,
        data: bytes,
        options: Options(headers: {'Content-Type': contentType}),
        onSendProgress: (sent, total) {
          if (mounted && total > 0) setState(() => _progress = sent / total);
        },
      );
      uploadStage = 'guardar la portada en la colección';
      await repository.setFromUpload(
        collectionId: widget.collection.id,
        uploadKey: upload.uploadKey,
      );
      if (mounted) Navigator.of(context).pop(true);
    } catch (error) {
      if (mounted) {
        setState(() => _error = collectionCoverFailureMessage(
              error,
              'No pudimos $uploadStage. Puedes volver a intentarlo.',
            ));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      child: Padding(
        padding: EdgeInsets.fromLTRB(
          20,
          20,
          20,
          20 + MediaQuery.viewInsetsOf(context).bottom,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              'Portada de ${widget.collection.name}',
              style: const TextStyle(
                color: OnesColors.purpleDeep,
                fontSize: 20,
                fontWeight: FontWeight.w800,
              ),
            ),
            const SizedBox(height: 14),
            if (_previewUrl != null)
              ClipRRect(
                borderRadius: BorderRadius.circular(16),
                child: Image.network(
                  _previewUrl!,
                  height: 180,
                  fit: BoxFit.cover,
                  errorBuilder: (_, __, ___) => Container(
                    height: 180,
                    alignment: Alignment.center,
                    color: OnesColors.surfaceWarm,
                    child: const Text(
                      'No se pudo cargar la vista previa. Intenta generarla otra vez.',
                      textAlign: TextAlign.center,
                    ),
                  ),
                ),
              ),
            if (_progress != null) LinearProgressIndicator(value: _progress),
            if (_error != null) ...[
              const SizedBox(height: 8),
              Text(_error!, style: const TextStyle(color: OnesColors.danger)),
            ],
            const SizedBox(height: 12),
            OutlinedButton.icon(
              onPressed: _busy ? null : _generate,
              icon: const Icon(Icons.auto_awesome_outlined),
              label: Text(_previewUrl == null ? 'Generar con IA' : 'Regenerar'),
            ),
            if (_previewUrl != null)
              FilledButton.tonal(
                onPressed: _busy ? null : _acceptPreview,
                child: const Text('Usar esta portada'),
              ),
            OutlinedButton.icon(
              onPressed: _busy ? null : _upload,
              icon: const Icon(Icons.upload_outlined),
              label: const Text('Subir PNG o JPEG'),
            ),
            if (_busy)
              const Center(
                child: Padding(
                  padding: EdgeInsets.all(8),
                  child: CircularProgressIndicator(),
                ),
              ),
          ],
        ),
      ),
    );
  }
}
