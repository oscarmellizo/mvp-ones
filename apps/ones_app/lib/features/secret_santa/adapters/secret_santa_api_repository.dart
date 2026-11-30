import 'package:dio/dio.dart';
import 'package:uuid/uuid.dart';

import '../../../core/http/ones_api_factory.dart';

class SecretSantaApiRepository {
  final Dio Function(String? idToken) _dioFactory;
  String? _idToken;

  SecretSantaApiRepository(OnesApiFactory apiFactory)
      : _dioFactory = ((idToken) => apiFactory.create(idToken: idToken).dio);

  SecretSantaApiRepository.forTesting(this._dioFactory);

  void setIdToken(String? token) => _idToken = token;

  Future<Map<String, dynamic>> state(String eventId) async {
    final response = await _dio().get('/v1/events/$eventId/secret-santa');
    return Map<String, dynamic>.from(response.data as Map);
  }

  Future<List<Map<String, dynamic>>> eligible(String eventId) async {
    final response =
        await _dio().get('/v1/events/$eventId/secret-santa/eligible');
    return (response.data as List)
        .whereType<Map>()
        .map((row) => Map<String, dynamic>.from(row))
        .toList(growable: false);
  }

  Future<Map<String, dynamic>> configure(
    String eventId, {
    required String minBudget,
    required String currency,
    required String deliveryDate,
    required String deliveryTime,
    required String deliveryTimeZone,
    required String deliveryLocation,
  }) async {
    final response = await _dio()
        .put('/v1/events/$eventId/secret-santa/configuration', data: {
      'minBudget': minBudget,
      'currency': currency,
      'deliveryDate': deliveryDate,
      'deliveryTime': deliveryTime,
      'deliveryTimeZone': deliveryTimeZone,
      'deliveryLocation': deliveryLocation,
    });
    return Map<String, dynamic>.from(response.data as Map);
  }

  Future<Map<String, dynamic>> saveSelection(
      String eventId, List<String> userIds) async {
    final response = await _dio().put(
        '/v1/events/$eventId/secret-santa/selection',
        data: {'userIds': userIds});
    return Map<String, dynamic>.from(response.data as Map);
  }

  Future<Map<String, dynamic>> draw(String eventId) async {
    final response = await _dio().post(
      '/v1/events/$eventId/secret-santa/draw',
      options: Options(headers: {'Idempotency-Key': const Uuid().v4()}),
    );
    return Map<String, dynamic>.from(response.data as Map);
  }

  Future<Map<String, dynamic>> cancel(String eventId) async {
    final response =
        await _dio().post('/v1/events/$eventId/secret-santa/cancel');
    return Map<String, dynamic>.from(response.data as Map);
  }

  Future<Map<String, dynamic>> reopen(String eventId) async {
    final response =
        await _dio().post('/v1/events/$eventId/secret-santa/reopen');
    return Map<String, dynamic>.from(response.data as Map);
  }

  Dio _dio() {
    final dio = _dioFactory(_idToken);
    dio.options.extra['secure'] = const [
      {
        'type': 'http',
        'scheme': 'bearer',
        'name': 'bearerAuth',
      }
    ];
    return dio;
  }
}
