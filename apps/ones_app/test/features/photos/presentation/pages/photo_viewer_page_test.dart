import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mocktail/mocktail.dart';
import 'package:ones_app/core/i18n/translations_service.dart';
import 'package:ones_app/core/utils/datetime_formatters.dart';
import 'package:ones_app/features/photos/adapters/api/event_photos_api.dart';
import 'package:ones_app/features/photos/domain/event_photo.dart';
import 'package:ones_app/features/photos/presentation/pages/photo_viewer_page.dart';
import 'package:ones_app/features/photos/presentation/photos_gallery_controller.dart';
import 'package:provider/provider.dart';

class _PhotosApi extends Mock implements EventPhotosApi {}

class _Translations extends Mock implements TranslationsService {}

EventPhoto _photo({
  DateTime? createdAt,
  String guestId = 'guest-1',
  String? ownerName = 'Ana',
  String? sharedByUserId,
  String? sharedByName,
  bool shared = false,
}) {
  return EventPhoto(
    photoId: 'photo-1',
    guestId: guestId,
    createdAt: createdAt,
    uploadedAt: null,
    status: 'ready',
    originalUrl: null,
    mediumUrl: null,
    smallUrl: null,
    shared: shared,
    ownerName: ownerName,
    sharedByUserId: sharedByUserId,
    sharedByName: sharedByName,
    likedByMe: false,
  );
}

Future<void> _pumpViewer(
  WidgetTester tester, {
  required EventPhoto photo,
  String language = 'es',
}) async {
  final api = _PhotosApi();
  when(() => api.setIdToken(any())).thenReturn(null);
  when(() => api.list(eventId: 'event-1', limit: 24, filter: 'all'))
      .thenAnswer((_) async => ListPhotosPage(
            items: [photo],
            nextToken: null,
          ));

  final gallery = PhotosGalleryController(api: api)
    ..setIdToken('token')
    ..prepare(eventId: 'event-1');
  await gallery.refresh(eventId: 'event-1');
  addTearDown(gallery.dispose);

  final translations = _Translations();
  when(() => translations.getCurrentLanguage()).thenReturn(language);
  when(() => translations.ensurePageTranslations(
        page: any(named: 'page'),
        requiredKeys: any(named: 'requiredKeys'),
      )).thenAnswer((_) async {});
  when(() => translations.translate(
        any(),
        fallback: any(named: 'fallback'),
      )).thenAnswer(
    (invocation) => invocation.namedArguments[#fallback] as String? ?? '',
  );

  await tester.pumpWidget(
    MultiProvider(
      providers: [
        ChangeNotifierProvider<PhotosGalleryController>.value(value: gallery),
        ChangeNotifierProvider<TranslationsService>.value(
          value: translations,
        ),
      ],
      child: const MaterialApp(
        home: PhotoViewerPage(eventId: 'event-1', initialIndex: 0),
      ),
    ),
  );
  await tester.pump();
}

void main() {
  testWidgets('shows capture date and a distinct sharer under the author',
      (tester) async {
    final capturedAt = DateTime.utc(2026, 12, 11, 10, 41);
    await _pumpViewer(
      tester,
      photo: _photo(
        createdAt: capturedAt,
        guestId: 'internal',
        ownerName: 'Fotografía oficial',
        sharedByUserId: 'ones-master',
        sharedByName: 'Ones',
        shared: true,
      ),
    );

    final localCapture = capturedAt.toLocal();
    expect(find.text('Fotografía oficial'), findsOneWidget);
    expect(find.text('Compartida por Ones'), findsOneWidget);
    expect(
      find.text(
        '${formatDateLocalized(localCapture, 'es')} · '
        '${formatTimeOfDayLocalized(localCapture, 'es')}',
      ),
      findsOneWidget,
    );
  });

  testWidgets('omits capture time and duplicate sharer when unavailable',
      (tester) async {
    await _pumpViewer(
      tester,
      photo: _photo(
        guestId: 'guest-1',
        ownerName: 'Ana',
        sharedByUserId: 'guest-1',
        sharedByName: 'Ana',
        shared: true,
      ),
    );

    expect(find.text('Ana'), findsOneWidget);
    expect(find.text('Compartida por Ana'), findsNothing);
    expect(find.byIcon(Icons.schedule), findsNothing);
  });
}
