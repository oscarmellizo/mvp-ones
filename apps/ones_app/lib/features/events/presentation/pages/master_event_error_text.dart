import 'package:dio/dio.dart';

String masterEventErrorText(Object error) {
  if (error is! DioException) return error.toString();

  final status = error.response?.statusCode;
  final data = error.response?.data;
  if (data is Map) {
    final code = data['error'] ?? data['code'];
    final message = data['message'];
    final requestId = data['awsRequestId'] ??
        data['requestId'] ??
        error.response?.headers.value('X-Ones-Request-Id');
    return [
      if (status != null) 'HTTP $status',
      if (code is String && code.isNotEmpty) code,
      if (message is String && message.isNotEmpty) message,
      if (requestId is String && requestId.isNotEmpty) 'Referencia $requestId',
    ].join(' · ');
  }
  return status == null ? 'Error de red' : 'HTTP $status';
}
