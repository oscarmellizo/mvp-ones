import 'dart:io';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';

import '../../../../core/http/ones_api_factory.dart';
import '../../domain/event_photo.dart';

class ListPhotosPage {
  final List<EventPhoto> items;
  final String? nextToken;

  const ListPhotosPage({required this.items, required this.nextToken});
}

class SocialShareLink {
  final String shortUrl;
  final String? expiresAt;

  const SocialShareLink({required this.shortUrl, required this.expiresAt});
}

class EventPhotosApi {
  final Dio Function(String? idToken) _dioFactory;
  String? _idToken;

  EventPhotosApi(OnesApiFactory apiFactory)
      : _dioFactory = ((idToken) => apiFactory.create(idToken: idToken).dio);

  @visibleForTesting
  EventPhotosApi.forTesting(Dio Function(String? idToken) dioFactory)
      : _dioFactory = dioFactory;

  void setIdToken(String? token) {
    _idToken = token;
  }

  String _photosPath(String ownerRef, [String suffix = '']) {
    if (ownerRef.startsWith('COLLECTION#')) {
      final collectionId = ownerRef.substring('COLLECTION#'.length);
      return '/v1/collections/${Uri.encodeComponent(collectionId)}/photos$suffix';
    }
    return '/v1/events/${Uri.encodeComponent(ownerRef)}/photos$suffix';
  }

  Future<void> uploadBytesToPresignedUrl({
    required String putUrl,
    required Uint8List bytes,
    required String contentType,
    void Function(int sent, int total)? onProgress,
  }) async {
    final dio = Dio(
      BaseOptions(
        connectTimeout: const Duration(seconds: 15),
        sendTimeout: const Duration(minutes: 2),
        receiveTimeout: const Duration(minutes: 2),
      ),
    );

    await dio.put(
      putUrl,
      data: bytes,
      options: Options(
        headers: {
          HttpHeaders.contentTypeHeader: contentType,
        },
      ),
      onSendProgress: onProgress,
    );
  }

  Future<bool> like({
    required String eventId,
    required String photoId,
  }) async {
    final res = await _dioFactory(_idToken).put(
      _photosPath(eventId, '/${Uri.encodeComponent(photoId)}/like'),
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );

    final data = res.data;
    if (data is Map) {
      final v = data['liked'];
      if (v is bool) return v;
    }
    return true;
  }

  Future<bool> unlike({
    required String eventId,
    required String photoId,
  }) async {
    final res = await _dioFactory(_idToken).delete(
      _photosPath(eventId, '/${Uri.encodeComponent(photoId)}/like'),
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );

    final data = res.data;
    if (data is Map) {
      final v = data['liked'];
      if (v is bool) return v;
    }
    return false;
  }

  Future<PresignPutResponse> presignPut({
    required String eventId,
    required String photoId,
    required String contentType,
  }) async {
    final res = await _dioFactory(_idToken).post(
      _photosPath(eventId, '/presign'),
      data: {
        'photoId': photoId,
        'contentType': contentType,
      },
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );

    final data = res.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Invalid presign response');
    }

    final putUrl = data['putUrl'];
    final s3KeyOriginal = data['s3KeyOriginal'];
    if (putUrl is! String || putUrl.isEmpty) {
      throw StateError('Missing putUrl');
    }
    if (s3KeyOriginal is! String || s3KeyOriginal.isEmpty) {
      throw StateError('Missing s3KeyOriginal');
    }

    return PresignPutResponse(
      photoId: (data['photoId'] as String?) ?? photoId,
      putUrl: putUrl,
      s3KeyOriginal: s3KeyOriginal,
      expiresAt: data['expiresAt'] as String?,
    );
  }

  Future<SocialShareLink> createSocialShareLink({
    required String eventId,
    required String photoId,
    String? variant,
  }) async {
    final res = await _dioFactory(_idToken).post(
      _photosPath(eventId, '/${Uri.encodeComponent(photoId)}/social-share'),
      data: {
        'variant': variant,
      },
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );

    final data = res.data;
    if (data is! Map) {
      throw StateError('Invalid social share response');
    }

    final url = data['url'];
    if (url is! String || url.trim().isEmpty) {
      throw StateError('Missing url');
    }

    return SocialShareLink(
      shortUrl: url.trim(),
      expiresAt: data['expiresAt'] as String?,
    );
  }

  Future<void> sharePhotos({
    required String eventId,
    required List<String> photoIds,
  }) async {
    await _dioFactory(_idToken).post(
      _photosPath(eventId, '/share'),
      data: {
        'photoIds': photoIds,
      },
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );
  }

  Future<void> deletePhotos({
    required String eventId,
    required List<String> photoIds,
  }) async {
    await _dioFactory(_idToken).delete(
      _photosPath(eventId),
      data: {
        'photoIds': photoIds,
      },
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );
  }

  Future<void> unsharePhotos({
    required String eventId,
    required List<String> photoIds,
  }) async {
    await _dioFactory(_idToken).post(
      _photosPath(eventId, '/unshare'),
      data: {
        'photoIds': photoIds,
      },
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );
  }

  Future<void> retryProcessing({
    required String eventId,
    required String photoId,
  }) async {
    await _dioFactory(_idToken).post(
      _photosPath(eventId, '/${Uri.encodeComponent(photoId)}/processing-retry'),
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );
  }

  Future<void> uploadToPresignedUrl({
    required String putUrl,
    required File file,
    required String contentType,
    void Function(int sent, int total)? onProgress,
  }) async {
    final length = await file.length();
    final stream = file.openRead();

    final dio = Dio(
      BaseOptions(
        connectTimeout: const Duration(seconds: 15),
        sendTimeout: const Duration(minutes: 2),
        receiveTimeout: const Duration(minutes: 2),
      ),
    );

    await dio.put(
      putUrl,
      data: stream,
      options: Options(
        headers: {
          HttpHeaders.contentTypeHeader: contentType,
          HttpHeaders.contentLengthHeader: length,
        },
      ),
      onSendProgress: onProgress,
    );
  }

  Future<void> complete({
    required String eventId,
    required String photoId,
    required String s3KeyOriginal,
    required String createdAt,
    String? originalFilename,
    String? metadataCreatedAt,
    String? filenameCreatedAt,
    String? createdAtSource,
    int? deviceUtcOffsetMinutes,
  }) async {
    if (kDebugMode) {
      debugPrint(
        'photos_complete: eventId=$eventId photoId=$photoId createdAt=$createdAt s3KeyOriginal=$s3KeyOriginal',
      );
    }
    await _dioFactory(_idToken).post(
      _photosPath(eventId, '/complete'),
      data: {
        'photoId': photoId,
        's3KeyOriginal': s3KeyOriginal,
        'createdAt': createdAt,
        if (originalFilename != null) 'originalFilename': originalFilename,
        if (metadataCreatedAt != null) 'metadataCreatedAt': metadataCreatedAt,
        if (filenameCreatedAt != null) 'filenameCreatedAt': filenameCreatedAt,
        if (createdAtSource != null) 'createdAtSource': createdAtSource,
        if (deviceUtcOffsetMinutes != null)
          'deviceUtcOffsetMinutes': deviceUtcOffsetMinutes,
      },
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );
  }

  Future<ListPhotosPage> list({
    required String eventId,
    int limit = 9,
    String? nextToken,
    String? scope,
    String? filter,
    List<String>? guestIds,
  }) async {
    final res = await _dioFactory(_idToken).get(
      _photosPath(eventId),
      queryParameters: {
        'limit': limit,
        if (nextToken != null && nextToken.isNotEmpty) 'nextToken': nextToken,
        if (scope != null && scope.isNotEmpty) 'scope': scope,
        if (filter != null && filter.isNotEmpty) 'filter': filter,
        if (guestIds != null && guestIds.isNotEmpty) 'guestIds': guestIds,
      },
      options: Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      ),
    );

    final data = res.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Invalid list photos response');
    }

    final itemsRaw = data['items'];
    final items = <EventPhoto>[];
    if (itemsRaw is List) {
      for (final row in itemsRaw) {
        if (row is Map<String, dynamic>) {
          items.add(_mapPhoto(row));
        }
      }
    }

    final nt = data['nextToken'];
    return ListPhotosPage(
      items: items,
      nextToken: nt is String && nt.isNotEmpty ? nt : null,
    );
  }

  Future<PhotoBatchUploadSession> startPhotoBatch({
    required String eventId,
    required String filename,
    required int compressedSizeBytes,
  }) async {
    final response = await _dioFactory(_idToken).post(
      '/v1/events/${Uri.encodeComponent(eventId)}/photo-batches',
      data: {
        'filename': filename,
        'compressedSizeBytes': compressedSizeBytes,
      },
      options: _authorizedOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid photo batch upload response');
    }
    return PhotoBatchUploadSession.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  Future<PhotoBatchPresignedPart> presignPhotoBatchPart({
    required String eventId,
    required String batchId,
    required int partNumber,
  }) async {
    final response = await _dioFactory(_idToken).get(
      '/v1/events/${Uri.encodeComponent(eventId)}/photo-batches/'
      '${Uri.encodeComponent(batchId)}/parts/$partNumber/presign',
      options: _authorizedOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid photo batch part URL response');
    }
    return PhotoBatchPresignedPart.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  Future<String> uploadPhotoBatchPart({
    required String url,
    required String filePath,
    required int start,
    required int length,
    void Function(int sent, int total)? onProgress,
  }) async {
    final file = await File(filePath).open();
    late final Uint8List bytes;
    try {
      await file.setPosition(start);
      bytes = await file.read(length);
    } finally {
      await file.close();
    }
    if (bytes.length != length) {
      throw StateError('Could not read the complete ZIP part');
    }
    return uploadPhotoBatchPartBytes(
      url: url,
      bytes: bytes,
      onProgress: onProgress,
    );
  }

  Future<String> uploadPhotoBatchPartBytes({
    required String url,
    required Uint8List bytes,
    void Function(int sent, int total)? onProgress,
  }) async {
    final response = await Dio(
      BaseOptions(
        connectTimeout: const Duration(seconds: 30),
        sendTimeout: const Duration(minutes: 5),
        receiveTimeout: const Duration(minutes: 2),
      ),
    ).put(
      url,
      data: bytes,
      options: Options(headers: {
        HttpHeaders.contentTypeHeader: 'application/octet-stream',
      }),
      onSendProgress: onProgress,
    );
    final etag = response.headers.value('etag')?.trim();
    if (etag == null || etag.isEmpty) {
      throw StateError('S3 did not return an ETag for the uploaded ZIP part');
    }
    return etag;
  }

  Future<void> cancelPhotoBatch({
    required String eventId,
    required String batchId,
  }) async {
    await _dioFactory(_idToken).delete(
      '/v1/events/${Uri.encodeComponent(eventId)}/photo-batches/'
      '${Uri.encodeComponent(batchId)}',
      options: _authorizedOptions(),
    );
  }

  Future<PhotoBatchStatus> completePhotoBatch({
    required String eventId,
    required String batchId,
    required List<PhotoBatchUploadedPart> parts,
  }) async {
    final response = await _dioFactory(_idToken).post(
      '/v1/events/${Uri.encodeComponent(eventId)}/photo-batches/'
      '${Uri.encodeComponent(batchId)}/complete',
      data: {'parts': parts.map((part) => part.toJson()).toList()},
      options: _authorizedOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid photo batch status response');
    }
    return PhotoBatchStatus.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  Future<PhotoBatchStatus> getPhotoBatchStatus({
    required String eventId,
    required String batchId,
  }) async {
    final response = await _dioFactory(_idToken).get(
      '/v1/events/${Uri.encodeComponent(eventId)}/photo-batches/'
      '${Uri.encodeComponent(batchId)}',
      options: _authorizedOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid photo batch status response');
    }
    return PhotoBatchStatus.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  Future<PhotoBatchEntriesPage> listPhotoBatchEntries({
    required String eventId,
    required String batchId,
    String? nextToken,
    int limit = 50,
  }) async {
    final response = await _dioFactory(_idToken).get(
      '/v1/events/${Uri.encodeComponent(eventId)}/photo-batches/'
      '${Uri.encodeComponent(batchId)}/entries',
      queryParameters: {
        'limit': limit.clamp(1, 100),
        if (nextToken != null) 'nextToken': nextToken,
      },
      options: _authorizedOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid photo batch entries response');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    final rows = data['items'];
    return PhotoBatchEntriesPage(
      items: rows is List
          ? rows
              .whereType<Map>()
              .map((row) =>
                  PhotoBatchEntry.fromJson(Map<String, dynamic>.from(row)))
              .toList(growable: false)
          : const [],
      nextToken: data['nextToken'] as String?,
    );
  }

  Options _authorizedOptions() => Options(
        extra: {
          'secure': [
            {
              'type': 'http',
              'scheme': 'bearer',
              'name': 'bearerAuth',
            }
          ],
        },
      );

  static EventPhoto _mapPhoto(Map<String, dynamic> row) {
    DateTime? parseDate(dynamic v) {
      if (v is! String || v.isEmpty) return null;
      try {
        return DateTime.parse(v).toUtc();
      } catch (_) {
        return null;
      }
    }

    final photoId = (row['photoId'] as String?) ?? '';
    if (photoId.isEmpty) {
      throw StateError('Missing photoId');
    }

    return EventPhoto(
      photoId: photoId,
      guestId: (row['guestId'] as String?) ?? '',
      createdAt: parseDate(row['createdAt']),
      uploadedAt: parseDate(row['uploadedAt']),
      status: (row['status'] as String?) ?? '',
      originalUrl: row['originalUrl'] as String?,
      mediumUrl: row['mediumUrl'] as String?,
      smallUrl: row['smallUrl'] as String?,
      shared: (row['shared'] as bool?) ?? false,
      ownerName: row['ownerName'] as String?,
      photoOrigin: (row['photoOrigin'] as String?) ??
          ((row['ownerName'] as String?)?.trim() == 'Fotografía oficial'
              ? 'ONES_OFFICIAL'
              : 'STANDARD'),
      sharedByUserId: row['sharedByUserId'] as String?,
      sharedByName: row['sharedByName'] as String?,
      likedByMe: (row['likedByMe'] as bool?) ?? false,
      processingAttempts: (row['processingAttempts'] as num?)?.toInt() ?? 0,
      processingErrorCode: row['processingErrorCode'] as String?,
      processingRetryable: (row['processingRetryable'] as bool?) ?? false,
    );
  }
}

class PresignPutResponse {
  final String photoId;
  final String putUrl;
  final String s3KeyOriginal;
  final String? expiresAt;

  const PresignPutResponse({
    required this.photoId,
    required this.putUrl,
    required this.s3KeyOriginal,
    required this.expiresAt,
  });
}

class PhotoBatchUploadSession {
  final String batchId;
  final String uploadId;
  final String objectKey;
  final int partSizeBytes;
  final int partCount;

  const PhotoBatchUploadSession({
    required this.batchId,
    required this.uploadId,
    required this.objectKey,
    required this.partSizeBytes,
    required this.partCount,
  });

  factory PhotoBatchUploadSession.fromJson(Map<String, dynamic> json) =>
      PhotoBatchUploadSession(
        batchId: json['batchId'] as String? ?? '',
        uploadId: json['uploadId'] as String? ?? '',
        objectKey: json['objectKey'] as String? ?? '',
        partSizeBytes: (json['partSizeBytes'] as num?)?.toInt() ?? 0,
        partCount: (json['partCount'] as num?)?.toInt() ?? 0,
      );
}

class PhotoBatchPresignedPart {
  final int partNumber;
  final String url;

  const PhotoBatchPresignedPart({required this.partNumber, required this.url});

  factory PhotoBatchPresignedPart.fromJson(Map<String, dynamic> json) =>
      PhotoBatchPresignedPart(
        partNumber: (json['partNumber'] as num?)?.toInt() ?? 0,
        url: json['url'] as String? ?? '',
      );
}

class PhotoBatchUploadedPart {
  final int partNumber;
  final String etag;

  const PhotoBatchUploadedPart({required this.partNumber, required this.etag});

  Map<String, dynamic> toJson() => {'partNumber': partNumber, 'etag': etag};
}

class PhotoBatchStatus {
  final String batchId;
  final String status;
  final int acceptedCount;
  final int skippedCount;
  final int failedCount;
  final int totalEntries;
  final String? errorSummary;

  const PhotoBatchStatus({
    required this.batchId,
    required this.status,
    required this.acceptedCount,
    required this.skippedCount,
    required this.failedCount,
    required this.totalEntries,
    required this.errorSummary,
  });

  factory PhotoBatchStatus.fromJson(Map<String, dynamic> json) =>
      PhotoBatchStatus(
        batchId: json['batchId'] as String? ?? '',
        status: json['status'] as String? ?? '',
        acceptedCount: (json['acceptedCount'] as num?)?.toInt() ?? 0,
        skippedCount: (json['skippedCount'] as num?)?.toInt() ?? 0,
        failedCount: (json['failedCount'] as num?)?.toInt() ?? 0,
        totalEntries: (json['totalEntries'] as num?)?.toInt() ?? 0,
        errorSummary: json['errorSummary'] as String?,
      );

  bool get isTerminal =>
      const {'COMPLETED', 'PARTIAL', 'FAILED', 'CANCELLED'}.contains(status);
}

class PhotoBatchEntry {
  final String entryKey;
  final String photoId;
  final String originalFilename;
  final String status;
  final String? reason;

  const PhotoBatchEntry({
    required this.entryKey,
    required this.photoId,
    required this.originalFilename,
    required this.status,
    required this.reason,
  });

  factory PhotoBatchEntry.fromJson(Map<String, dynamic> json) =>
      PhotoBatchEntry(
        entryKey: json['entryKey'] as String? ?? '',
        photoId: json['photoId'] as String? ?? '',
        originalFilename: json['originalFilename'] as String? ?? '',
        status: json['status'] as String? ?? '',
        reason: json['reason'] as String?,
      );
}

class PhotoBatchEntriesPage {
  final List<PhotoBatchEntry> items;
  final String? nextToken;

  const PhotoBatchEntriesPage({required this.items, required this.nextToken});
}
