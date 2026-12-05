import 'dart:io';

import 'package:flutter/material.dart';

import '../domain/photo_upload_item.dart';
import 'photo_upload_status_badge.dart';

class PhotoUploadPreviewTile extends StatelessWidget {
  final PhotoUploadItem upload;
  final String label;
  final double? progress;
  final VoidCallback? onRetry;
  final VoidCallback? onResync;
  final bool resyncing;

  const PhotoUploadPreviewTile({
    super.key,
    required this.upload,
    required this.label,
    this.progress,
    this.onRetry,
    this.onResync,
    this.resyncing = false,
  });

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Expanded(
          child: ClipRRect(
            borderRadius: BorderRadius.circular(8),
            child: Stack(
              fit: StackFit.expand,
              children: [
                Image.file(
                  File(upload.localPath),
                  fit: BoxFit.cover,
                  cacheWidth: 360,
                  errorBuilder: (_, __, ___) => const ColoredBox(
                    color: Color(0xFFE9E4DC),
                    child: Center(
                      child: Icon(Icons.broken_image_outlined),
                    ),
                  ),
                ),
                Positioned(
                  right: 4,
                  bottom: 4,
                  child: PhotoUploadStatusBadge(
                    status: upload.status,
                    progress: progress,
                    onRetry: onRetry,
                  ),
                ),
                if (onResync != null || resyncing)
                  Positioned(
                    top: 4,
                    right: 4,
                    child: Material(
                      color: Colors.black54,
                      shape: const CircleBorder(),
                      child: IconButton(
                        visualDensity: VisualDensity.compact,
                        tooltip: 'Reintentar sincronizacion',
                        onPressed: resyncing ? null : onResync,
                        icon: resyncing
                            ? const SizedBox(
                                width: 18,
                                height: 18,
                                child: CircularProgressIndicator(
                                  strokeWidth: 2,
                                  color: Colors.white,
                                ),
                              )
                            : const Icon(
                                Icons.refresh,
                                color: Colors.white,
                                size: 18,
                              ),
                      ),
                    ),
                  ),
              ],
            ),
          ),
        ),
        const SizedBox(height: 3),
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 12),
        ),
        Text(
          _statusLabel(upload.status),
          maxLines: 2,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(fontSize: 10),
        ),
      ],
    );
  }

  static String _statusLabel(String status) {
    return switch (status.trim().toLowerCase()) {
      'pending' => 'Esperando la subida',
      'uploading' => 'Subiendo',
      'uploaded' ||
      'processing' ||
      'retrying' =>
        'Subida; se ordena por fecha original',
      'failed' => 'Error al subir; toca el icono para reintentar',
      'missing_file' => 'Archivo local no disponible; vuelve a importarla',
      _ => 'Guardada en el dispositivo',
    };
  }
}
