import 'package:dio/dio.dart';

import '../../../../core/http/ones_api_factory.dart';

class CollectionCoverPreview {
  final String coverId;
  final String previewUrl;

  const CollectionCoverPreview(this.coverId, this.previewUrl);
}

class CollectionCoverUpload {
  final String uploadUrl;
  final String uploadKey;

  const CollectionCoverUpload(this.uploadUrl, this.uploadKey);
}

class CollectionCoverUrl {
  final String url;

  const CollectionCoverUrl(this.url);
}

class CollectionCoversApiRepository {
  final Dio Function(String? idToken) _dioFactory;
  String? _idToken;

  CollectionCoversApiRepository(OnesApiFactory apiFactory)
      : _dioFactory = ((token) => apiFactory.create(idToken: token).dio);

  CollectionCoversApiRepository.forTesting(this._dioFactory);

  void setIdToken(String? token) => _idToken = token;

  Future<CollectionCoverPreview> generate({
    required String name,
    required String type,
    String? description,
  }) async {
    final response = await _secureDio().post(
      '/v1/collections/covers/generate',
      data: {
        'name': name,
        'type': type,
        if (description != null && description.trim().isNotEmpty)
          'description': description.trim(),
      },
    );
    final data = Map<String, dynamic>.from(response.data as Map);
    return CollectionCoverPreview(
      data['coverId'] as String,
      data['previewUrl'] as String,
    );
  }

  Future<String> accept(String coverId) async {
    final response = await _secureDio().post(
      '/v1/collections/covers/${Uri.encodeComponent(coverId)}/accept',
    );
    return (response.data as Map)['reservationId'] as String;
  }

  Future<void> cancel(String coverId) async {
    await _secureDio().post(
      '/v1/collections/covers/${Uri.encodeComponent(coverId)}/cancel',
    );
  }

  Future<CollectionCoverUpload> presignUpload({
    required String collectionId,
    required String contentType,
  }) async {
    final response = await _secureDio().post(
      '/v1/collections/${Uri.encodeComponent(collectionId)}/cover/uploads:presign',
      data: {'contentType': contentType},
    );
    final data = Map<String, dynamic>.from(response.data as Map);
    return CollectionCoverUpload(
      data['uploadUrl'] as String,
      data['uploadKey'] as String,
    );
  }

  Future<CollectionCoverUrl> setFromUpload({
    required String collectionId,
    required String uploadKey,
  }) =>
      _setCover(collectionId, {
        'source': 'upload',
        'uploadKey': uploadKey,
      });

  Future<CollectionCoverUrl> setFromReservation({
    required String collectionId,
    required String reservationId,
  }) =>
      _setCover(collectionId, {
        'source': 'reservation',
        'reservationId': reservationId,
      });

  Future<CollectionCoverUrl> setFromPhoto({
    required String collectionId,
    required String photoId,
  }) =>
      _setCover(collectionId, {
        'source': 'photo',
        'photoId': photoId,
      });

  Future<CollectionCoverUrl> getCoverUrl(String collectionId) async {
    final response = await _secureDio().get(
      '/v1/collections/${Uri.encodeComponent(collectionId)}/cover-url',
    );
    return CollectionCoverUrl(
      (response.data as Map)['url'] as String,
    );
  }

  Future<CollectionCoverUrl> _setCover(
    String collectionId,
    Map<String, dynamic> data,
  ) async {
    final response = await _secureDio().put(
      '/v1/collections/${Uri.encodeComponent(collectionId)}/cover',
      data: data,
    );
    return CollectionCoverUrl(
      (response.data as Map)['url'] as String,
    );
  }

  Dio _secureDio() {
    final dio = _dioFactory(_idToken);
    final token = _idToken;
    if (token != null && token.isNotEmpty) {
      dio.options.headers['Authorization'] = 'Bearer $token';
    } else {
      dio.options.headers.removeWhere(
        (key, _) => key.toLowerCase() == 'authorization',
      );
    }
    return dio;
  }
}

String collectionCoverFailureMessage(Object error, String fallback) {
  if (error is DioException) {
    final statusCode = error.response?.statusCode;
    if (statusCode != null) {
      final responseData = error.response?.data;
      String? detail;
      if (responseData is Map) {
        final code = responseData['code'] ?? responseData['error'];
        final message = responseData['message'];
        final text = message is String ? message.trim() : '';
        detail = [
          if (code is String && code.trim().isNotEmpty) code.trim(),
          if (text.isNotEmpty)
            text.length > 180 ? text.substring(0, 180) : text,
        ].join(': ');
      } else if (responseData is String && responseData.trim().isNotEmpty) {
        final text = responseData.trim();
        detail = text.length > 180 ? text.substring(0, 180) : text;
      }
      return '$fallback (HTTP $statusCode${detail == null ? '' : ': $detail'}).';
    }
    if (error.type == DioExceptionType.connectionTimeout ||
        error.type == DioExceptionType.sendTimeout ||
        error.type == DioExceptionType.receiveTimeout) {
      return '$fallback Se agotó el tiempo de espera.';
    }
  }
  return fallback;
}
