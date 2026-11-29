import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/collections/adapters/api/collection_covers_api_repository.dart';

void main() {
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
}
