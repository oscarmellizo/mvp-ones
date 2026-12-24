import 'dart:async';
import 'dart:math' as math;
import 'dart:typed_data';

import 'package:file_picker/file_picker.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:provider/provider.dart';

import '../../../../core/i18n/translations_service.dart';
import '../../../../core/media/photo_date_resolution.dart';
import '../../../../core/media/png_to_jpeg.dart';
import '../../../auth/presentation/auth_controller.dart';
import '../../adapters/api/event_photos_api.dart';
import '../../presentation/photos_ws_controller.dart';

class PhotoImportWebSheet extends StatefulWidget {
  final String eventId;
  const PhotoImportWebSheet({super.key, required this.eventId});

  @override
  State<PhotoImportWebSheet> createState() => _PhotoImportWebSheetState();
}

class _PhotoImportWebSheetState extends State<PhotoImportWebSheet> {
  bool get _isCollection => widget.eventId.startsWith('COLLECTION#');
  static const int _maxFiles = 15;
  final _dateResolver = const PhotoDateResolver();

  List<PlatformFile> _files = const [];
  PlatformFile? _zipFile;
  PhotoBatchUploadSession? _zipSession;
  final List<PhotoBatchUploadedPart> _uploadedParts = [];
  PhotoBatchStatus? _batchStatus;
  List<PhotoBatchEntry> _batchEntries = const [];
  String? _batchEntriesNextToken;
  double _zipProgress = 0;
  final Map<String, double> _progress = {};
  bool _uploading = false;
  bool _watchingBatch = false;
  bool _needsZipReselect = false;
  Object? _error;
  StreamSubscription<PhotoBatchProgress>? _batchProgressSubscription;

  Future<void> _pick() async {
    setState(() => _error = null);
    final res = await FilePicker.platform.pickFiles(
      type: FileType.custom,
      allowMultiple: true,
      allowedExtensions: const ['jpg', 'jpeg', 'png'],
    );
    if (res == null) return;
    var items = res.files
        .where((f) => (f.bytes != null || (f.path ?? '').isNotEmpty))
        .toList(growable: false);
    if (items.length > _maxFiles) {
      items = items.sublist(0, _maxFiles);
    }
    setState(() {
      _files = items;
      _zipFile = null;
      _zipSession = null;
      _uploadedParts.clear();
      _batchStatus = null;
      _batchEntries = const [];
      _batchEntriesNextToken = null;
      _needsZipReselect = false;
    });
  }

  Future<void> _pickZip() async {
    if (_uploading || _watchingBatch) return;
    setState(() => _error = null);
    try {
      final result = await FilePicker.platform.pickFiles(
        type: FileType.custom,
        allowedExtensions: const ['zip'],
        allowMultiple: false,
        withData: false,
        withReadStream: true,
      );
      if (result == null || result.files.isEmpty) return;
      final file = result.files.first;
      if (file.size <= 0 || file.size > 500000000) {
        setState(
            () => _error = StateError('El ZIP debe pesar 500 MB o menos.'));
        return;
      }
      setState(() {
        _files = const [];
        _zipFile = file;
        _zipSession = null;
        _uploadedParts.clear();
        _batchStatus = null;
        _batchEntries = const [];
        _batchEntriesNextToken = null;
        _needsZipReselect = false;
        _zipProgress = 0;
      });
    } catch (e) {
      setState(() => _error = e);
    }
  }

  Future<void> _reselectZipForResume() async {
    final current = _zipFile;
    if (current == null || _uploading || _watchingBatch) return;
    try {
      final result = await FilePicker.platform.pickFiles(
        type: FileType.custom,
        allowedExtensions: const ['zip'],
        allowMultiple: false,
        withData: false,
        withReadStream: true,
      );
      if (result == null || result.files.isEmpty) return;
      final selected = result.files.first;
      if (selected.name != current.name || selected.size != current.size) {
        setState(() {
          _error = StateError('Selecciona el mismo archivo ZIP para reanudar.');
        });
        return;
      }
      setState(() {
        _zipFile = selected;
        _needsZipReselect = false;
        _error = null;
      });
    } catch (error) {
      if (mounted) setState(() => _error = error);
    }
  }

  Future<void> _startUpload() async {
    if (_files.isEmpty || _uploading) return;

    setState(() => _uploading = true);

    try {
      final api = context.read<EventPhotosApi>();
      final t = context.read<TranslationsService>();

      Future<void> uploadOne(PlatformFile f) async {
        try {
          final name = f.name;
          final ext = name.split('.').last.toLowerCase();
          Uint8List bytes = f.bytes ?? Uint8List.fromList([]);
          if (bytes.isEmpty) return;

          final dateResolution = await _dateResolver.resolveFromBytes(
            bytes: bytes,
            filename: name,
          );

          if (ext == 'png') {
            bytes = await compute(pngToJpegBytes, bytes);
          }

          final photoId = DateTime.now().microsecondsSinceEpoch.toString() +
              name.hashCode.toUnsigned(20).toString();

          final presign = await api.presignPut(
            eventId: widget.eventId,
            photoId: photoId,
            contentType: 'image/jpeg',
          );

          await api.uploadBytesToPresignedUrl(
            putUrl: presign.putUrl,
            bytes: bytes,
            contentType: 'image/jpeg',
            onProgress: (sent, total) {
              if (!mounted) return;
              setState(() {
                _progress[name] =
                    total > 0 ? (sent / total).clamp(0.0, 1.0) : 0.0;
              });
            },
          );

          await api.complete(
            eventId: widget.eventId,
            photoId: photoId,
            s3KeyOriginal: presign.s3KeyOriginal,
            createdAt: dateResolution.createdAt.toIso8601String(),
            originalFilename: name,
            metadataCreatedAt: dateResolution.metadataDate?.toIso8601String(),
            filenameCreatedAt: dateResolution.filenameDate?.toIso8601String(),
            createdAtSource: dateResolution.source,
            deviceUtcOffsetMinutes: dateResolution.deviceUtcOffsetMinutes,
          );

          setState(() => _progress[name] = 1.0);
        } catch (e) {
          setState(() => _progress[f.name] = -1);
        }
      }

      final files = _files;
      for (final f in files) {
        _progress[f.name] = 0.0;
      }
      setState(() {});

      // Limited concurrency: up to 4 parallel uploads
      final queue = List<PlatformFile>.from(files);
      final workers = <Future<void>>[];
      final poolSize = queue.length < 4 ? queue.length : 4;
      Future<void> worker() async {
        while (true) {
          PlatformFile? f;
          if (queue.isEmpty) break;
          f = queue.removeLast();
          await uploadOne(f);
        }
      }

      for (var i = 0; i < poolSize; i++) {
        workers.add(worker());
      }
      await Future.wait(workers);

      if (!mounted) return;
      if (_progress.values.any((v) => v < 0)) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
              content: Text(t.translate('event_detail.upload_failed',
                  fallback: 'Algunas fotos fallaron al subir'))),
        );
      } else {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
              content: Text(t.translate('event_detail.upload_done',
                  fallback: 'Fotos subidas'))),
        );
        Navigator.of(context).pop(true);
      }
    } catch (e) {
      setState(() => _error = e);
    } finally {
      setState(() => _uploading = false);
    }
  }

  Future<void> _startZipUpload() async {
    if (_isCollection) return;
    final selected = _zipFile;
    if (selected == null || _uploading || _watchingBatch) return;
    setState(() {
      _uploading = true;
      _error = null;
    });
    final api = context.read<EventPhotosApi>();
    try {
      final session = _zipSession ??
          await api.startPhotoBatch(
            eventId: widget.eventId,
            filename: selected.name,
            compressedSizeBytes: selected.size,
          );
      _zipSession = session;
      if (_uploadedParts.length < session.partCount) {
        final stream = selected.readStream ??
            (selected.bytes == null ? null : Stream.value(selected.bytes!));
        if (stream == null) {
          throw StateError('El navegador no pudo leer el archivo ZIP.');
        }
        final reader = _ZipPartReader(stream);
        try {
          final resumeOffset = _uploadedParts.fold<int>(
            0,
            (total, part) =>
                total +
                math.min(
                  session.partSizeBytes,
                  selected.size - (part.partNumber - 1) * session.partSizeBytes,
                ),
          );
          if (resumeOffset > 0) await reader.skipExactly(resumeOffset);
          for (var index = _uploadedParts.length;
              index < session.partCount;
              index++) {
            final partNumber = index + 1;
            final start = index * session.partSizeBytes;
            final length =
                math.min(session.partSizeBytes, selected.size - start);
            final signed = await api.presignPhotoBatchPart(
              eventId: widget.eventId,
              batchId: session.batchId,
              partNumber: partNumber,
            );
            final bytes = await reader.readExactly(length);
            final etag = await api.uploadPhotoBatchPartBytes(
              url: signed.url,
              bytes: bytes,
              onProgress: (sent, total) {
                if (!mounted) return;
                setState(() {
                  _zipProgress = ((start + sent) / selected.size)
                      .clamp(0.0, 1.0)
                      .toDouble();
                });
              },
            );
            _uploadedParts.add(
              PhotoBatchUploadedPart(partNumber: partNumber, etag: etag),
            );
            if (mounted) {
              setState(() {
                _zipProgress = ((start + length) / selected.size)
                    .clamp(0.0, 1.0)
                    .toDouble();
              });
            }
          }
        } finally {
          await reader.cancel();
        }
      }

      final status = await api.completePhotoBatch(
        eventId: widget.eventId,
        batchId: session.batchId,
        parts: List.unmodifiable(_uploadedParts),
      );
      if (!mounted) return;
      setState(() => _batchStatus = status);
      unawaited(_watchPhotoBatch(api, session.batchId));
    } catch (e) {
      if (mounted) {
        setState(() {
          _error = e;
          _needsZipReselect = _zipSession != null;
        });
      }
    } finally {
      if (mounted) setState(() => _uploading = false);
    }
  }

  Future<void> _watchPhotoBatch(EventPhotosApi api, String batchId) async {
    if (_watchingBatch) return;
    setState(() => _watchingBatch = true);
    final ws = context.read<PhotosWsController>();
    ws.subscribe(eventId: widget.eventId);
    unawaited(ws.connect());
    await _batchProgressSubscription?.cancel();
    _batchProgressSubscription = ws.batchProgress
        .where((progress) =>
            progress.eventId == widget.eventId && progress.batchId == batchId)
        .listen((progress) {
      if (!mounted) return;
      setState(() {
        _batchStatus = PhotoBatchStatus(
          batchId: progress.batchId,
          status: progress.status,
          acceptedCount: progress.acceptedCount,
          skippedCount: progress.skippedCount,
          failedCount: progress.failedCount,
          totalEntries: progress.totalEntries,
          errorSummary: null,
        );
      });
    });
    try {
      while (mounted) {
        final status = await api.getPhotoBatchStatus(
          eventId: widget.eventId,
          batchId: batchId,
        );
        if (!mounted) return;
        setState(() => _batchStatus = status);
        if (status.isTerminal) {
          await _loadPhotoBatchEntries(api, batchId);
          return;
        }
        await Future<void>.delayed(const Duration(seconds: 5));
      }
    } catch (e) {
      if (mounted) setState(() => _error = e);
    } finally {
      await _batchProgressSubscription?.cancel();
      _batchProgressSubscription = null;
      if (mounted) setState(() => _watchingBatch = false);
    }
  }

  Future<void> _loadPhotoBatchEntries(
    EventPhotosApi api,
    String batchId, {
    bool append = false,
  }) async {
    final page = await api.listPhotoBatchEntries(
      eventId: widget.eventId,
      batchId: batchId,
      nextToken: append ? _batchEntriesNextToken : null,
    );
    if (!mounted) return;
    setState(() {
      _batchEntries = append ? [..._batchEntries, ...page.items] : page.items;
      _batchEntriesNextToken = page.nextToken;
    });
  }

  @override
  void dispose() {
    _batchProgressSubscription?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final t = context.watch<TranslationsService>();
    final authed = context.select<AuthController, bool>((a) => a.isSignedIn);
    final api = context.read<EventPhotosApi>();

    return SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    t.translate('event_detail.action_upload_photos',
                        fallback: 'Subir fotos'),
                    style: const TextStyle(
                        fontWeight: FontWeight.w900, fontSize: 16),
                  ),
                ),
                IconButton(
                  onPressed:
                      _uploading ? null : () => Navigator.of(context).pop(),
                  icon: const Icon(Icons.close),
                ),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              t.translate('event_detail.upload_limit_hint',
                  fallback:
                      'Selecciona hasta 15 imágenes o importa un ZIP de hasta 500 MB.'),
            ),
            const SizedBox(height: 12),
            Row(
              children: [
                FilledButton.icon(
                  onPressed: _uploading ? null : _pick,
                  icon: const Icon(Icons.add_photo_alternate_outlined),
                  label: Text(t.translate('event_detail.action_pick',
                      fallback: 'Elegir')),
                ),
                const SizedBox(width: 12),
                if (!_isCollection)
                  OutlinedButton.icon(
                    onPressed: _uploading || _watchingBatch ? null : _pickZip,
                    icon: const Icon(Icons.folder_zip_outlined),
                    label: Text(t.translate(
                      'event_detail.action_import_zip',
                      fallback: 'Importar ZIP',
                    )),
                  ),
                const SizedBox(width: 12),
                FilledButton(
                  onPressed: (!_uploading && authed && _files.isNotEmpty)
                      ? _startUpload
                      : null,
                  child: Text(t.translate('event_detail.action_upload',
                      fallback: 'Cargar fotos')),
                ),
              ],
            ),
            if (_zipFile != null) ...[
              const SizedBox(height: 10),
              Row(
                children: [
                  const Icon(Icons.folder_zip_outlined),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      '${_zipFile!.name} · ${(_zipFile!.size / (1024 * 1024)).toStringAsFixed(1)} MB',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                  FilledButton(
                    onPressed: !authed ||
                            _uploading ||
                            _watchingBatch ||
                            _needsZipReselect ||
                            _batchStatus?.isTerminal == true
                        ? null
                        : _startZipUpload,
                    child: Text(_uploading
                        ? t.translate('common.uploading',
                            fallback: 'Subiendo...')
                        : t.translate(
                            'event_detail.action_upload_zip',
                            fallback: 'Cargar ZIP',
                          )),
                  ),
                ],
              ),
              if (_needsZipReselect)
                TextButton.icon(
                  onPressed: _uploading ? null : _reselectZipForResume,
                  icon: const Icon(Icons.refresh),
                  label: const Text('Seleccionar ZIP para reanudar'),
                ),
            ],
            if (_uploading) ...[
              const SizedBox(height: 8),
              LinearProgressIndicator(value: _zipProgress),
              Text('${(_zipProgress * 100).round()}%'),
            ],
            if (_batchStatus != null) ...[
              const SizedBox(height: 8),
              Text(
                '${_batchStatus!.status} · ${_batchStatus!.acceptedCount} '
                'cargadas · ${_batchStatus!.skippedCount} omitidas · '
                '${_batchStatus!.failedCount} fallidas'
                '${_batchStatus!.totalEntries > 0 ? ' / ${_batchStatus!.totalEntries}' : ''}',
                style: const TextStyle(fontWeight: FontWeight.w700),
              ),
              if (_batchStatus!.errorSummary?.isNotEmpty == true)
                Text(_batchStatus!.errorSummary!,
                    style: const TextStyle(color: Colors.red)),
              if (_batchStatus!.isTerminal)
                ExpansionTile(
                  tilePadding: EdgeInsets.zero,
                  title: const Text('Detalle de archivos'),
                  children: [
                    ..._batchEntries.map((entry) => ListTile(
                          dense: true,
                          contentPadding: EdgeInsets.zero,
                          leading: Icon(
                            entry.status == 'COMPLETED'
                                ? Icons.check_circle_outline
                                : Icons.warning_amber_outlined,
                            color: entry.status == 'COMPLETED'
                                ? Colors.green
                                : Colors.orange,
                          ),
                          title: Text(entry.originalFilename),
                          subtitle: Text(
                            entry.reason == null
                                ? entry.status
                                : '${entry.status}: ${entry.reason}',
                          ),
                        )),
                    if (_batchEntriesNextToken != null)
                      TextButton(
                        onPressed: _uploading
                            ? null
                            : () => _loadPhotoBatchEntries(
                                  api,
                                  _batchStatus!.batchId,
                                  append: true,
                                ),
                        child: const Text('Ver más archivos'),
                      ),
                  ],
                ),
            ],
            if (_error != null) ...[
              const SizedBox(height: 10),
              Text('${t.translate('common.error', fallback: 'Error')}: $_error',
                  style: const TextStyle(color: Colors.red)),
            ],
            const SizedBox(height: 12),
            Flexible(
              child: GridView.builder(
                shrinkWrap: true,
                gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
                  crossAxisCount: 6,
                  mainAxisSpacing: 8,
                  crossAxisSpacing: 8,
                ),
                itemCount: _files.length,
                itemBuilder: (context, i) {
                  final f = _files[i];
                  final name = f.name;
                  final bytes = f.bytes;
                  final p = _progress[name];
                  return Stack(
                    children: [
                      Positioned.fill(
                        child: ClipRRect(
                          borderRadius: BorderRadius.circular(8),
                          child: bytes != null
                              ? Image.memory(bytes, fit: BoxFit.cover)
                              : Container(
                                  color: Colors.grey.shade200,
                                  child: Center(
                                    child: Text(name,
                                        maxLines: 2,
                                        overflow: TextOverflow.ellipsis,
                                        textAlign: TextAlign.center),
                                  ),
                                ),
                        ),
                      ),
                      if (p != null && p > 0 && p < 1.0)
                        Positioned(
                          left: 0,
                          right: 0,
                          bottom: 0,
                          child:
                              LinearProgressIndicator(value: p, minHeight: 4),
                        ),
                      Positioned(
                        top: 4,
                        right: 4,
                        child: InkWell(
                          onTap: _uploading
                              ? null
                              : () {
                                  setState(() {
                                    final next =
                                        List<PlatformFile>.from(_files);
                                    next.removeAt(i);
                                    _files = next;
                                  });
                                },
                          child: Container(
                            decoration: const BoxDecoration(
                              color: Colors.white,
                              shape: BoxShape.circle,
                            ),
                            padding: const EdgeInsets.all(2),
                            child: const Icon(Icons.close,
                                size: 16, color: Colors.red),
                          ),
                        ),
                      ),
                    ],
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _ZipPartReader {
  final StreamIterator<List<int>> _iterator;
  List<int> _current = const [];
  int _offset = 0;

  _ZipPartReader(Stream<List<int>> stream) : _iterator = StreamIterator(stream);

  Future<Uint8List> readExactly(int length) async {
    final builder = BytesBuilder(copy: false);
    var remaining = length;
    while (remaining > 0) {
      if (_offset >= _current.length) {
        if (!await _iterator.moveNext()) {
          throw StateError('El archivo ZIP terminó antes de lo esperado.');
        }
        _current = _iterator.current;
        _offset = 0;
      }
      final count = math.min(remaining, _current.length - _offset).toInt();
      builder.add(_current.sublist(_offset, _offset + count));
      _offset += count;
      remaining -= count;
    }
    return builder.takeBytes();
  }

  Future<void> skipExactly(int length) async {
    var remaining = length;
    while (remaining > 0) {
      final skipped = math.min(remaining, 64 * 1024).toInt();
      await readExactly(skipped);
      remaining -= skipped;
    }
  }

  Future<void> cancel() => _iterator.cancel();
}
