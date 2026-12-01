import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/collections/adapters/api/collections_api_repository.dart';
import 'package:ones_app/features/collections/domain/collection.dart';

void main() {
  test('loads collection members with bounded cursor pagination', () async {
    RequestOptions? request;
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events/api'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          request = options;
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              data: {
                'items': [
                  {
                    'memberKey': 'USER#member-1',
                    'userId': 'member-1',
                    'email': 'member@example.com',
                    'preferredName': 'Preferred Member',
                    'status': 'ACCEPTED',
                  },
                ],
                'nextToken': 'member-cursor',
                'owner': {
                  'userId': 'owner-1',
                  'email': 'owner@example.com',
                  'preferredName': 'Preferred Owner',
                },
              },
            ),
          );
        },
      ),
    );
    final repository = CollectionsApiRepository.forTesting((_) => dio);

    final page = await repository.membersPage(
      'collection-1',
      limit: 50,
      nextToken: 'previous-cursor',
    );

    expect(request?.path, '/v1/collections/collection-1/members');
    expect(request?.method, 'GET');
    expect(request?.queryParameters['limit'], 50);
    expect(request?.queryParameters['nextToken'], 'previous-cursor');
    expect(page.items.single.userId, 'member-1');
    expect(page.items.single.preferredName, 'Preferred Member');
    expect(page.owner?.preferredName, 'Preferred Owner');
    expect(page.owner?.email, 'owner@example.com');
    expect(page.nextToken, 'member-cursor');
  });

  test('loads pending collection invitations from the bell endpoint', () async {
    RequestOptions? request;
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events/api'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          request = options;
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              data: {
                'items': [
                  {
                    'collectionId': 'collection-1',
                    'collectionName': 'Familia',
                    'invitedByUserId': 'owner-1',
                    'createdAt': '2026-11-28T10:00:00Z',
                  },
                ],
                'nextToken': 'cursor-1',
              },
            ),
          );
        },
      ),
    );
    final repository = CollectionsApiRepository.forTesting((token) {
      expect(token, 'test-id-token');
      return dio;
    })
      ..setIdToken('test-id-token');

    final page = await repository.pendingInvitations(limit: 100);

    expect(request?.path, '/v1/collections/invitations');
    expect(request?.method, 'GET');
    expect(request?.queryParameters['limit'], 100);
    expect(request?.extra['secure'], isNotEmpty);
    expect(page.items.single.collectionId, 'collection-1');
    expect(page.items.single.collectionName, 'Familia');
    expect(page.nextToken, 'cursor-1');
  });

  test('loads a bounded home page with favorite and signed cover data',
      () async {
    RequestOptions? request;
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events/api'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          request = options;
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              data: {
                'items': [
                  {
                    'id': 'collection-1',
                    'ownerId': 'owner-1',
                    'name': 'Mascotas',
                    'type': 'PETS',
                    'coverKey': 'colecciones/collection-1/cover/cover.png',
                    'coverUrl': 'https://signed.example/cover',
                    'coverExpiresAt': '2026-12-01T10:00:00Z',
                    'createdAt': '2026-11-28T10:00:00Z',
                    'updatedAt': '2026-11-28T10:00:00Z',
                    'joinEnabled': false,
                    'isFavorite': true,
                  },
                ],
                'nextToken': 'next-page',
              },
            ),
          );
        },
      ),
    );
    final repository = CollectionsApiRepository.forTesting((_) => dio);

    final page =
        await repository.listPage(limit: 25, nextToken: 'previous-page');

    expect(request?.path, '/v1/collections/pages');
    expect(request?.queryParameters, {
      'limit': 25,
      'nextToken': 'previous-page',
    });
    expect(page.items.single.type, CollectionType.pets);
    expect(page.items.single.isFavorite, isTrue);
    expect(page.items.single.coverUrl, 'https://signed.example/cover');
    expect(page.nextToken, 'next-page');
  });

  test('favorite state uses idempotent favorite endpoints', () async {
    final requests = <RequestOptions>[];
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events/api'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          requests.add(options);
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              statusCode: 204,
            ),
          );
        },
      ),
    );
    final repository = CollectionsApiRepository.forTesting((_) => dio);

    await repository.setFavorite('collection-1', true);
    await repository.setFavorite('collection-1', false);

    expect(requests.map((request) => request.method), ['PUT', 'DELETE']);
    expect(requests.map((request) => request.path), [
      '/v1/collections/collection-1/favorite',
      '/v1/collections/collection-1/favorite'
    ]);
  });
}
