import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/events/adapters/api/events_api_repository.dart';

void main() {
  test('listEvents maps Master metadata from the event API', () async {
    final dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) => handler.resolve(
          Response(
            requestOptions: options,
            statusCode: 200,
            data: [
              {
                'id': 'e1',
                'ownerId': 'u1',
                'createdAt': '2025-01-01T00:00:00Z',
                'title': 'Carrera',
                'objective': 'Carrera atlética',
                'location': 'Bogotá',
                'startAt': '2025-01-01T10:00:00Z',
                'endAt': '2025-01-01T12:00:00Z',
                'mode': 'MASTER',
                'masterType': 'RACE',
                'masterRevision': 1,
                'bibNumberMin': 100,
                'bibNumberMax': 999,
              },
            ],
          ),
        ),
      ),
    );

    final repo = EventsApiRepository.forTestingWithDio(dio);
    final events = await repo.listEvents();

    expect(events, hasLength(1));
    expect(events.first.id, 'e1');
    expect(events.first.isMaster, isTrue);
    expect(events.first.masterType, 'RACE');
    expect(events.first.bibNumberMin, 100);
    expect(events.first.bibNumberMax, 999);
  });

  test('listMasterEvents maps a public cursor page', () async {
    final dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) => handler.resolve(
          Response(
            requestOptions: options,
            statusCode: 200,
            data: {
              'items': [
                {
                  'eventId': 'master-1',
                  'type': 'RACE',
                  'title': 'Carrera de la ciudad',
                  'description': 'Carrera atlética',
                  'location': 'Bogotá',
                  'startAt': '2026-05-01T10:00:00Z',
                  'endAt': '2026-05-01T14:00:00Z',
                  'packageName': 'Paquete de carrera',
                  'packagePrice': '25000.125',
                  'packageCurrency': 'COP',
                  'salesCloseAt': null,
                },
              ],
              'nextCursor': 'next-page',
            },
          ),
        ),
      ),
    );

    final page = await EventsApiRepository.forTestingWithDio(
      dio,
    ).listMasterEvents(limit: 10);

    expect(page.items, hasLength(1));
    expect(page.items.first.eventId, 'master-1');
    expect(page.items.first.packagePrice, '25000.125');
    expect(page.items.first.salesCloseAt, isNull);
    expect(page.nextCursor, 'next-page');
  });

  test('createMasterClone sends the idempotency key', () async {
    final dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          expect(options.headers['Idempotency-Key'], 'stable-request-key');
          expect(options.path, '/v1/discovery/master-events/master-1/clones');
          handler.resolve(
            Response(
              requestOptions: options,
              statusCode: 201,
              data: {'eventId': 'clone-1'},
            ),
          );
        },
      ),
    );

    final eventId = await EventsApiRepository.forTestingWithDio(
      dio,
    ).createMasterClone('master-1', idempotencyKey: 'stable-request-key');

    expect(eventId, 'clone-1');
  });

  test(
    'updateMasterEvent sends exact price and publication settings',
    () async {
      final dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'));
      dio.interceptors.add(
        InterceptorsWrapper(
          onRequest: (options, handler) {
            expect(options.method, 'PUT');
            expect(options.path, '/v1/admin/master-events/master-1');
            expect(options.data['packagePrice'], '25000.125');
            expect(options.data['published'], isTrue);
            expect(options.data['bibNumberMin'], 1);
            expect(options.data['bibNumberMax'], 999999);
            handler.resolve(
              Response(
                requestOptions: options,
                statusCode: 200,
                data: {
                  'eventId': 'master-1',
                  'published': true,
                  'revision': 2,
                  'salesCloseAt': '2026-05-31T00:00:00Z',
                  'packageName': 'Paquete',
                  'packagePrice': '25000.125',
                  'packageCurrency': 'COP',
                  'bibNumberMin': 1,
                  'bibNumberMax': 999999,
                },
              ),
            );
          },
        ),
      );

      final result = await EventsApiRepository.forTestingWithDio(dio)
          .updateMasterEvent(
            eventId: 'master-1',
            published: true,
            packageName: 'Paquete',
            packagePrice: '25000.125',
            packageCurrency: 'COP',
            bibNumberMin: 1,
            bibNumberMax: 999999,
          );

      expect(result.revision, 2);
      expect(result.packagePrice, '25000.125');
    },
  );

  test(
    'owner bib edits use optimistic revision on the clone request route',
    () async {
      final dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'));
      dio.interceptors.add(
        InterceptorsWrapper(
          onRequest: (options, handler) {
            expect(options.method, 'PUT');
            expect(
              options.path,
              '/v1/events/clone-1/master-package-requests/request-1/bibs',
            );
            expect(options.data, {
              'revision': 2,
              'bibNumbers': ['00123'],
            });
            handler.resolve(
              Response(
                requestOptions: options,
                statusCode: 200,
                data: {
                  'requestId': 'request-1',
                  'masterEventId': 'master-1',
                  'cloneEventId': 'clone-1',
                  'requesterId': 'owner-1',
                  'bibNumbers': ['123'],
                  'status': 'PENDING',
                  'packageName': 'Paquete',
                  'packagePrice': '125.50',
                  'packageCurrency': 'COP',
                  'createdAt': '2026-05-01T00:00:00Z',
                  'updatedAt': '2026-05-02T00:00:00Z',
                  'revision': 3,
                },
              ),
            );
          },
        ),
      );

      final result = await EventsApiRepository.forTestingWithDio(dio)
          .updateMasterPackageRequestBibs(
            cloneEventId: 'clone-1',
            requestId: 'request-1',
            revision: 2,
            bibNumbers: const ['00123'],
          );

      expect(result.revision, 3);
      expect(result.bibNumbers, ['123']);
    },
  );

  test('bib review sends a revision and approved normalized bib', () async {
    final dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          expect(options.method, 'PUT');
          expect(
            options.path,
            '/v1/admin/master-events/master-1/detections/detect-1/review',
          );
          expect(options.data, {
            'revision': 1,
            'bibNumber': '1234',
            'status': 'MATCHABLE',
          });
          handler.resolve(
            Response(
              requestOptions: options,
              statusCode: 200,
              data: {
                'detectionId': 'detect-1',
                'masterEventId': 'master-1',
                'photoId': 'photo-1',
                'bibNumber': '1234',
                'detectedBib': '1234',
                'confidence': 94.5,
                'status': 'MATCHABLE',
                'capturedAt': '2026-05-01T00:00:00Z',
                'revision': 2,
              },
            ),
          );
        },
      ),
    );

    final result = await EventsApiRepository.forTestingWithDio(dio)
        .reviewMasterBibDetection(
          masterEventId: 'master-1',
          detectionId: 'detect-1',
          revision: 1,
          bibNumber: '1234',
          status: 'MATCHABLE',
        );

    expect(result.status, 'MATCHABLE');
    expect(result.revision, 2);
  });
}
