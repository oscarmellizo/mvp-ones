import 'dart:typed_data';

import 'package:dio/dio.dart';

import '../../../../core/http/ones_api_factory.dart';

class ProfessionalProfilesApi {
  final OnesApiFactory _apiFactory;
  String? _idToken;

  ProfessionalProfilesApi(this._apiFactory);

  void setIdToken(String? token) => _idToken = token;

  Dio get _dio => _apiFactory.create(idToken: _idToken).dio;

  Options get _authorized => Options(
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

  Future<List<Map<String, dynamic>>> listPersonalProfiles() async {
    final response = await _dio.get(
      '/v1/users/me/professional-profiles',
      options: _authorized,
    );
    return _mapList(response.data);
  }

  Future<Map<String, dynamic>> savePersonalProfile(
    String role,
    Map<String, dynamic> profile,
  ) async {
    final response = await _dio.put(
      '/v1/users/me/professional-profiles/$role',
      data: profile,
      options: _authorized,
    );
    return _map(response.data);
  }

  Future<OrganizationsPage> listMyOrganizations({String? nextToken}) async {
    final response = await _dio.get(
      '/v1/organizations/me',
      queryParameters: {
        'limit': 100,
        if (nextToken != null) 'nextToken': nextToken,
      },
      options: _authorized,
    );
    final data = _map(response.data);
    return OrganizationsPage(
      items: _mapList(data['items']),
      nextToken: data['nextToken'] as String?,
    );
  }

  Future<Map<String, dynamic>> createOrganization(String displayName) async {
    final response = await _dio.post(
      '/v1/organizations',
      data: {'displayName': displayName},
      options: _authorized,
    );
    return _map(response.data);
  }

  Future<Map<String, dynamic>> saveOrganizationProfile(
    String organizationId,
    String role,
    Map<String, dynamic> profile,
  ) async {
    final response = await _dio.put(
      '/v1/organizations/${Uri.encodeComponent(organizationId)}'
      '/professional-profiles/$role',
      data: profile,
      options: _authorized,
    );
    return _map(response.data);
  }

  Future<ProfessionalProfileImageUpload> presignProfileImage({
    required String ownerType,
    required String ownerId,
    required String role,
    required String filename,
    required String contentType,
    required int sizeBytes,
  }) async {
    final response = await _dio.post(
      '/v1/professional-profile-images/presign',
      data: {
        'ownerType': ownerType,
        'ownerId': ownerId,
        'role': role,
        'filename': filename,
        'contentType': contentType,
        'sizeBytes': sizeBytes,
      },
      options: _authorized,
    );
    final data = _map(response.data);
    return ProfessionalProfileImageUpload(
      imageKey: data['imageKey'] as String? ?? '',
      uploadUrl: data['uploadUrl'] as String? ?? '',
    );
  }

  Future<void> uploadProfileImage({
    required String uploadUrl,
    required Uint8List bytes,
    required String contentType,
  }) async {
    await Dio().put(
      uploadUrl,
      data: bytes,
      options: Options(headers: {'Content-Type': contentType}),
    );
  }

  Future<List<Map<String, dynamic>>> listEventProfessionals(
      String eventId) async {
    final response = await _dio.get(
      '/v1/events/${Uri.encodeComponent(eventId)}/professionals',
      options: _authorized,
    );
    return _mapList(response.data);
  }

  Future<ProviderChoicesPage> lookupProviders(String eventId, String email,
      {String? nextToken}) async {
    final response = await _dio.get(
      '/v1/events/${Uri.encodeComponent(eventId)}/professionals/lookup',
      queryParameters: {
        'email': email,
        'limit': 100,
        if (nextToken != null) 'nextToken': nextToken,
      },
      options: _authorized,
    );
    final data = _map(response.data);
    return ProviderChoicesPage(
      items: _mapList(data['items']),
      nextToken: data['nextToken'] as String?,
    );
  }

  Future<Map<String, dynamic>> addEventProfessional({
    required String eventId,
    required String email,
    required String ownerType,
    required String ownerId,
    required String role,
  }) async {
    final response = await _dio.post(
      '/v1/events/${Uri.encodeComponent(eventId)}/professionals',
      data: {
        'email': email,
        'ownerType': ownerType,
        'ownerId': ownerId,
        'role': role,
      },
      options: _authorized,
    );
    return _map(response.data);
  }

  Future<void> removeEventProfessional(
      String eventId, String associationKey) async {
    await _dio.delete(
      '/v1/events/${Uri.encodeComponent(eventId)}/professionals/'
      '${Uri.encodeComponent(associationKey)}',
      options: _authorized,
    );
  }

  Future<List<Map<String, dynamic>>> listProfessionalNotifications() async {
    final response = await _dio.get(
      '/v1/users/me/professional-notifications',
      options: _authorized,
    );
    return _mapList(response.data);
  }

  Future<OrganizationMembersPage> listOrganizationMembers(
    String organizationId, {
    String? nextToken,
  }) async {
    final response = await _dio.get(
      '/v1/organizations/${Uri.encodeComponent(organizationId)}/members',
      queryParameters: {
        'limit': 100,
        if (nextToken != null) 'nextToken': nextToken,
      },
      options: _authorized,
    );
    final data = _map(response.data);
    return OrganizationMembersPage(
      items: _mapList(data['items']),
      nextToken: data['nextToken'] as String?,
    );
  }

  Future<void> addOrganizationMember(
      String organizationId, String email) async {
    await _dio.post(
      '/v1/organizations/${Uri.encodeComponent(organizationId)}/members',
      data: {'email': email},
      options: _authorized,
    );
  }

  Future<void> removeOrganizationMember(
      String organizationId, String userId) async {
    await _dio.delete(
      '/v1/organizations/${Uri.encodeComponent(organizationId)}/members/'
      '${Uri.encodeComponent(userId)}',
      options: _authorized,
    );
  }

  static Map<String, dynamic> _map(dynamic value) =>
      value is Map ? Map<String, dynamic>.from(value) : <String, dynamic>{};

  static List<Map<String, dynamic>> _mapList(dynamic value) => value is List
      ? value
          .whereType<Map>()
          .map((item) => Map<String, dynamic>.from(item))
          .toList(growable: false)
      : const [];
}

class OrganizationsPage {
  final List<Map<String, dynamic>> items;
  final String? nextToken;

  const OrganizationsPage({required this.items, required this.nextToken});
}

class ProfessionalProfileImageUpload {
  final String imageKey;
  final String uploadUrl;

  const ProfessionalProfileImageUpload({
    required this.imageKey,
    required this.uploadUrl,
  });
}

class OrganizationMembersPage {
  final List<Map<String, dynamic>> items;
  final String? nextToken;

  const OrganizationMembersPage({
    required this.items,
    required this.nextToken,
  });
}

class ProviderChoicesPage {
  final List<Map<String, dynamic>> items;
  final String? nextToken;

  const ProviderChoicesPage({required this.items, required this.nextToken});
}
