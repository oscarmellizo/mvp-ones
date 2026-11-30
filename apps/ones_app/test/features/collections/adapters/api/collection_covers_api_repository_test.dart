import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/collections/adapters/api/collection_covers_api_repository.dart';

void main() {
  test('AI generation sends collection metadata and parses its preview',
      () async {
    RequestOptions? request;
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          request = options;
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              data: {
                'coverId': 'cover-1',
                'previewUrl': 'https://s3.example/preview',
                'expiresAt': '2026-11-29T12:15:00Z',
              },
            ),
          );
        },
      ),
    );
    final repository = CollectionCoversApiRepository.forTesting((token) {
      expect(token, 'test-id-token');
      return dio;
    })
      ..setIdToken('test-id-token');

    final preview = await repository.generate(
      name: 'Familia',
      type: 'FAMILY',
      description: 'Recuerdos juntos',
    );

    expect(request?.path, '/v1/collections/covers/generate');
    expect(request?.method, 'POST');
    expect(request?.headers['Authorization'], 'Bearer test-id-token');
    expect(request?.data, {
      'name': 'Familia',
      'type': 'FAMILY',
      'description': 'Recuerdos juntos',
    });
    expect(preview.coverId, 'cover-1');
    expect(preview.previewUrl, 'https://s3.example/preview');
  });

  test('clearing the token does not reuse an old bearer header', () async {
    final authorizationHeaders = <String?>[];
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          authorizationHeaders.add(options.headers['Authorization'] as String?);
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              data: {
                'coverId': 'cover-1',
                'previewUrl': 'https://s3.example/preview',
              },
            ),
          );
        },
      ),
    );
    final repository = CollectionCoversApiRepository.forTesting((_) => dio)
      ..setIdToken('test-id-token');

    await repository.generate(name: 'Familia', type: 'FAMILY');
    repository.setIdToken(null);
    await repository.generate(name: 'Familia', type: 'FAMILY');

    expect(authorizationHeaders, ['Bearer test-id-token', null]);
  });

  test('presign upload reads the URL field returned by the backend', () async {
    RequestOptions? request;
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          request = options;
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              data: {
                'uploadUrl': 'https://s3.example/upload?signature=secret',
                'uploadKey':
                    'tmp/collections/covers/uploads/collection-1/cover.png',
                'expiresAt': '2026-11-29T12:15:00Z',
              },
            ),
          );
        },
      ),
    );
    final repository = CollectionCoversApiRepository.forTesting((token) {
      expect(token, 'test-id-token');
      return dio;
    })
      ..setIdToken('test-id-token');

    final upload = await repository.presignUpload(
      collectionId: 'collection-1',
      contentType: 'image/png',
    );

    expect(request?.path, '/v1/collections/collection-1/cover/uploads:presign');
    expect(request?.headers['Authorization'], 'Bearer test-id-token');
    expect(request?.data, {'contentType': 'image/png'});
    expect(upload.uploadUrl, 'https://s3.example/upload?signature=secret');
    expect(upload.uploadKey,
        'tmp/collections/covers/uploads/collection-1/cover.png');
  });

  test('cover errors expose HTTP status for diagnosis', () {
    final error = DioException(
      requestOptions: RequestOptions(path: '/v1/collections/covers/generate'),
      response: Response<dynamic>(
        requestOptions: RequestOptions(path: '/v1/collections/covers/generate'),
        statusCode: 404,
      ),
    );

    expect(
      collectionCoverFailureMessage(error, 'No se pudo completar.'),
      'No se pudo completar. (HTTP 404).',
    );
  });

  test('cover errors preserve the safe API code and message', () {
    const path = '/v1/collections/covers/generate';
    final error = DioException(
      requestOptions: RequestOptions(path: path),
      response: Response<dynamic>(
        requestOptions: RequestOptions(path: path),
        statusCode: 500,
        data: {
          'code': 'AI_CONFIGURATION_ERROR',
          'message': 'OpenAI key is not configured',
        },
      ),
    );

    expect(
      collectionCoverFailureMessage(error, 'No pudimos generar.'),
      'No pudimos generar. (HTTP 500: AI_CONFIGURATION_ERROR: OpenAI key is not configured).',
    );
  });

  test('existing collection photo is sent as the cover source', () async {
    RequestOptions? request;
    final dio = Dio(BaseOptions(baseUrl: 'https://appdev.ones.events'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          request = options;
          handler.resolve(
            Response<dynamic>(
              requestOptions: options,
              data: {
                'url': 'https://s3.example/final-cover',
                'expiresAt': '2026-11-29T12:15:00Z',
              },
            ),
          );
        },
      ),
    );
    final repository = CollectionCoversApiRepository.forTesting((_) => dio)
      ..setIdToken('test-id-token');

    final cover = await repository.setFromPhoto(
      collectionId: 'collection-1',
      photoId: 'photo-1',
    );

    expect(request?.path, '/v1/collections/collection-1/cover');
    expect(request?.method, 'PUT');
    expect(request?.headers['Authorization'], 'Bearer test-id-token');
    expect(request?.data, {'source': 'photo', 'photoId': 'photo-1'});
    expect(cover.url, 'https://s3.example/final-cover');
  });
}
