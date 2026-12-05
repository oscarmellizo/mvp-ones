import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/photos/domain/photo_upload_item.dart';
import 'package:ones_app/features/photos/presentation/photo_upload_preview_tile.dart';

PhotoUploadItem _upload(String status) {
  return PhotoUploadItem(
    id: 1,
    ownerId: 'owner',
    eventId: 'COLLECTION#collection',
    photoId: 'photo-1',
    localPath: '/does-not-exist/photo-1.jpg',
    contentType: 'image/jpeg',
    status: status,
    createdAt: '2026-01-01T00:00:00Z',
    s3KeyOriginal: null,
    frameId: null,
    orientation: null,
    cameraType: 'import',
    attempts: 0,
    lastError: null,
  );
}

void main() {
  testWidgets('explains that uploaded local photos may be ordered by date',
      (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            width: 140,
            height: 180,
            child: PhotoUploadPreviewTile(
              upload: _upload('uploaded'),
              label: 'Foto 1',
            ),
          ),
        ),
      ),
    );

    expect(find.text('Foto 1'), findsOneWidget);
    expect(
      find.text('Subida; se ordena por fecha original'),
      findsOneWidget,
    );
  });

  testWidgets('shows a retryable state for failed local uploads',
      (tester) async {
    var retries = 0;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            width: 140,
            height: 180,
            child: PhotoUploadPreviewTile(
              upload: _upload('failed'),
              label: 'Foto 1',
              onRetry: () => retries++,
            ),
          ),
        ),
      ),
    );

    expect(find.text('Error al subir; toca el icono para reintentar'),
        findsOneWidget);
    await tester.tap(find.byIcon(Icons.error_outline));

    expect(retries, 1);
  });

  testWidgets('offers completion resync for uploaded local photos',
      (tester) async {
    var resyncs = 0;
    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: SizedBox(
            width: 140,
            height: 180,
            child: PhotoUploadPreviewTile(
              upload: _upload('uploaded'),
              label: 'Foto 1',
              onResync: () => resyncs++,
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.byTooltip('Reintentar sincronizacion'));

    expect(resyncs, 1);
  });
}
