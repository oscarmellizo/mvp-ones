import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/photos/adapters/api/event_photos_api.dart';

void main() {
  test('uses multipart batch endpoints and parses bounded result pages',
      () async {
    final requests = <RequestOptions>[];
    final dio = Dio(BaseOptions(baseUrl: 'https://api.example.test'));
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (options, handler) {
          requests.add(options);
          final path = options.path;
          final data = path.endsWith('/photo-batches')
              ? {
                  'batchId': 'batch-1',
                  'uploadId': 'upload-1',
                  'objectKey': 'staging.zip',
                  'partSizeBytes': 10000000,
                  'partCount': 1,
                }
              : path.endsWith('/parts/1/presign')
                  ? {'partNumber': 1, 'url': 'https://s3.example.test/part'}
                  : path.endsWith('/complete')
                      ? {
                          'batchId': 'batch-1',
                          'status': 'QUEUED',
                          'acceptedCount': 0,
                          'skippedCount': 0,
                          'failedCount': 0,
                          'totalEntries': 0,
                        }
                      : path.endsWith('/entries')
                          ? {
                              'items': [
                                {
                                  'entryKey': 'entry-1',
                                  'photoId': 'photo-1',
                                  'originalFilename': 'one.jpg',
                                  'status': 'SKIPPED',
                                  'reason': 'Unsupported image',
                                }
                              ],
                              'nextToken': 'cursor-2',
                            }
                          : {
                              'batchId': 'batch-1',
                              'status': 'COMPLETED',
                              'acceptedCount': 1,
                              'skippedCount': 1,
                              'failedCount': 0,
                              'totalEntries': 2,
                            };
          handler.resolve(
            Response(
              requestOptions: options,
              statusCode: path.endsWith('/photo-batches') ? 202 : 200,
              data: data,
            ),
          );
        },
      ),
    );
    final api = EventPhotosApi.forTesting((_) => dio)..setIdToken('token-1');

    final session = await api.startPhotoBatch(
      eventId: 'event-1',
      filename: 'photos.zip',
      compressedSizeBytes: 100,
    );
    final presigned = await api.presignPhotoBatchPart(
      eventId: 'event-1',
      batchId: session.batchId,
      partNumber: 1,
    );
    final completed = await api.completePhotoBatch(
      eventId: 'event-1',
      batchId: session.batchId,
      parts: const [PhotoBatchUploadedPart(partNumber: 1, etag: 'etag-1')],
    );
    final status = await api.getPhotoBatchStatus(
      eventId: 'event-1',
      batchId: session.batchId,
    );
    final entries = await api.listPhotoBatchEntries(
      eventId: 'event-1',
      batchId: session.batchId,
      nextToken: 'cursor-1',
      limit: 500,
    );

    expect(session.partCount, 1);
    expect(presigned.url, 'https://s3.example.test/part');
    expect(completed.status, 'QUEUED');
    expect(status.isTerminal, isTrue);
    expect(entries.items.single.reason, 'Unsupported image');
    expect(entries.nextToken, 'cursor-2');
    expect(requests.first.data, {
      'filename': 'photos.zip',
      'compressedSizeBytes': 100,
    });
    expect(requests.first.extra['secure'], isNotEmpty);
    expect(requests.last.queryParameters['limit'], 100);
    expect(requests.last.queryParameters['nextToken'], 'cursor-1');
  });
}
