import 'package:built_collection/built_collection.dart';
import 'package:dio/dio.dart';
import 'package:ones_api_client/ones_api_client.dart' as api;

import '../../../../core/config/app_config.dart';
import '../../../../core/http/ones_api_factory.dart';
import '../../domain/event.dart';
import '../../domain/event_exceptions.dart';
import '../../domain/events_repository.dart';
import '../../domain/master_event_discovery.dart';
import '../../domain/master_events_repository.dart';

class EventsApiRepository implements EventsRepository, MasterEventsRepository {
  final api.DefaultApi Function(String? idToken) _defaultApi;
  final OnesApiFactory _apiFactory;
  final Dio? _testDio;

  String? _idToken;

  EventsApiRepository(OnesApiFactory apiFactory)
      : _defaultApi =
            ((idToken) => apiFactory.create(idToken: idToken).getDefaultApi()),
        _apiFactory = apiFactory,
        _testDio = null;

  EventsApiRepository.forTesting(
      api.DefaultApi Function(String? idToken) defaultApiFactory)
      : _defaultApi = defaultApiFactory,
        _apiFactory = OnesApiFactory(
          const AppConfig(
            env: 'test',
            apiBaseUrl: 'http://localhost:0',
            googleWebClientId: '',
            photosWsUrl: null,
          ),
        ),
        _testDio = null;

  EventsApiRepository.forTestingWithDio(Dio dio)
      : _defaultApi = _unavailableDefaultApi,
        _apiFactory = OnesApiFactory(
          const AppConfig(
            env: 'test',
            apiBaseUrl: 'http://localhost:0',
            googleWebClientId: '',
            photosWsUrl: null,
          ),
        ),
        _testDio = dio;

  static api.DefaultApi _unavailableDefaultApi(String? _) {
    throw StateError('Default API is not configured');
  }

  void setIdToken(String? token) {
    _idToken = token;
  }

  @override
  Future<EventQrInfo> getEventQr(String eventId) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final res = await dio.get(
      '/v1/events/$eventId/qr',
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
      throw StateError('Invalid event QR response');
    }
    return EventQrInfo(
      urlLarge:
          (data['urlLarge'] as String?) ?? (data['urlLatest'] as String?) ?? '',
      urlSmall: data['urlSmall'] as String?,
      urlLatest:
          (data['urlLatest'] as String?) ?? (data['urlLarge'] as String? ?? ''),
      hash: data['hash'] as String?,
    );
  }

  @override
  Future<EventQrInfo> ensureEventQr(String eventId) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final res = await dio.post(
      '/v1/events/$eventId/qr',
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
      throw StateError('Invalid ensure event QR response');
    }
    return EventQrInfo(
      urlLarge:
          (data['urlLarge'] as String?) ?? (data['urlLatest'] as String?) ?? '',
      urlSmall: data['urlSmall'] as String?,
      urlLatest:
          (data['urlLatest'] as String?) ?? (data['urlLarge'] as String? ?? ''),
      hash: data['hash'] as String?,
    );
  }

  @override
  Future<List<Event>> listEvents() async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.get(
      '/v1/events',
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
    if (response.data is! List) {
      throw StateError('Invalid events response');
    }
    return (response.data as List)
        .whereType<Map<String, dynamic>>()
        .map(_mapEventJson)
        .toList(growable: false);
  }

  @override
  Future<MasterEventsPage> listMasterEvents({
    int limit = 20,
    String? cursor,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.get(
      '/v1/discovery/master-events',
      queryParameters: {
        'type': 'RACE',
        'limit': limit,
        if (cursor != null) 'cursor': cursor,
      },
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master Events Discovery response');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    final rawItems = data['items'];
    if (rawItems is! List) {
      throw StateError('Invalid Master Events Discovery items');
    }
    return MasterEventsPage(
      items: rawItems
          .whereType<Map>()
          .map((item) => MasterEventDiscoveryItem.fromJson(
                Map<String, dynamic>.from(item),
              ))
          .toList(growable: false),
      nextCursor: data['nextCursor'] as String?,
    );
  }

  @override
  Future<String> createMasterClone(
    String masterEventId, {
    required String idempotencyKey,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.post(
      '/v1/discovery/master-events/${Uri.encodeComponent(masterEventId)}/clones',
      data: const <String, dynamic>{},
      options: Options(
        headers: {'Idempotency-Key': idempotencyKey},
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
    if (response.data is! Map) {
      throw StateError('Invalid Master Event clone response');
    }
    final eventId = (response.data as Map)['eventId'];
    if (eventId is! String || eventId.isEmpty) {
      throw StateError('Master Event clone response has no eventId');
    }
    return eventId;
  }

  @override
  Future<MasterEventConfiguration> updateMasterEvent({
    required String eventId,
    required bool published,
    required String packageName,
    required String packagePrice,
    required String packageCurrency,
    required int bibNumberMin,
    required int bibNumberMax,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.put(
      '/v1/admin/master-events/${Uri.encodeComponent(eventId)}',
      data: {
        'published': published,
        'packageName': packageName,
        'packagePrice': packagePrice,
        'packageCurrency': packageCurrency,
        'bibNumberMin': bibNumberMin,
        'bibNumberMax': bibNumberMax,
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
    if (response.data is! Map) {
      throw StateError('Invalid Master Event configuration response');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    final closeAt = DateTime.tryParse(data['salesCloseAt'] as String? ?? '');
    return MasterEventConfiguration(
      eventId: data['eventId'] as String? ?? eventId,
      published: data['published'] as bool? ?? false,
      revision: data['revision'] as int? ?? 0,
      salesCloseAt: closeAt,
      packageName: data['packageName'] as String? ?? packageName,
      packagePrice: data['packagePrice'] as String? ?? packagePrice,
      packageCurrency: data['packageCurrency'] as String? ?? packageCurrency,
      bibNumberMin: data['bibNumberMin'] as int,
      bibNumberMax: data['bibNumberMax'] as int,
    );
  }

  @override
  Future<MasterPackageRequest> createMasterPackageRequest({
    required String cloneEventId,
    required List<String> bibNumbers,
    required String idempotencyKey,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.post(
      '/v1/events/${Uri.encodeComponent(cloneEventId)}/master-package-requests',
      data: {'bibNumbers': bibNumbers},
      options: _secureOptions(headers: {'Idempotency-Key': idempotencyKey}),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master package request response');
    }
    return MasterPackageRequest.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  @override
  Future<MasterPackageRequestsPage> listMasterPackageRequests(
    String cloneEventId, {
    int limit = 20,
    String? cursor,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.get(
      '/v1/events/${Uri.encodeComponent(cloneEventId)}/master-package-requests',
      queryParameters: {
        'limit': limit,
        if (cursor != null) 'cursor': cursor,
      },
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master package requests page');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    return MasterPackageRequestsPage(
      items: (data['items'] as List<dynamic>)
          .whereType<Map>()
          .map((item) => MasterPackageRequest.fromJson(
                Map<String, dynamic>.from(item),
              ))
          .toList(growable: false),
      nextCursor: data['nextCursor'] as String?,
    );
  }

  @override
  Future<MasterPackageRequest> updateMasterPackageRequestBibs({
    required String cloneEventId,
    required String requestId,
    required int revision,
    required List<String> bibNumbers,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.put(
      '/v1/events/${Uri.encodeComponent(cloneEventId)}/master-package-requests/${Uri.encodeComponent(requestId)}/bibs',
      data: {'revision': revision, 'bibNumbers': bibNumbers},
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid updated Master package request response');
    }
    return MasterPackageRequest.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  @override
  Future<MasterPackageRequestsPage> listAdminMasterPackageRequests(
    String masterEventId, {
    String status = 'PENDING',
    int limit = 20,
    String? cursor,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.get(
      '/v1/admin/master-events/${Uri.encodeComponent(masterEventId)}/package-requests',
      queryParameters: {
        'status': status,
        'limit': limit,
        if (cursor != null) 'cursor': cursor,
      },
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid admin Master package request page');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    return MasterPackageRequestsPage(
      items: (data['items'] as List<dynamic>)
          .whereType<Map>()
          .map((item) => MasterPackageRequest.fromJson(
                Map<String, dynamic>.from(item),
              ))
          .toList(growable: false),
      nextCursor: data['nextCursor'] as String?,
    );
  }

  @override
  Future<MasterPackageRequest> transitionMasterPackageRequest({
    required String masterEventId,
    required String requestId,
    required int revision,
    required bool approve,
    String? rejectionReason,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final action = approve ? 'approve' : 'reject';
    final response = await dio.post(
      '/v1/admin/master-events/${Uri.encodeComponent(masterEventId)}/package-requests/${Uri.encodeComponent(requestId)}/$action',
      data: {
        'revision': revision,
        if (!approve) 'reason': rejectionReason,
      },
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master package request transition response');
    }
    return MasterPackageRequest.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  @override
  Future<MasterAuditPage> listMasterAudit(
    String masterEventId, {
    String? bibNumber,
    String? actorEmail,
    String? cloneEventId,
    String? requestId,
    String? photoId,
    int limit = 20,
    String? cursor,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.get(
      '/v1/admin/master-events/${Uri.encodeComponent(masterEventId)}/audit',
      queryParameters: {
        'limit': limit,
        if (bibNumber != null) 'bibNumber': bibNumber,
        if (actorEmail != null) 'actorEmail': actorEmail,
        if (cloneEventId != null) 'cloneEventId': cloneEventId,
        if (requestId != null) 'requestId': requestId,
        if (photoId != null) 'photoId': photoId,
        if (cursor != null) 'cursor': cursor,
      },
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master audit page');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    return MasterAuditPage(
      items: (data['items'] as List<dynamic>)
          .whereType<Map>()
          .map((item) => MasterAuditEntry.fromJson(
                Map<String, dynamic>.from(item),
              ))
          .toList(growable: false),
      nextCursor: data['nextCursor'] as String?,
    );
  }

  @override
  Future<MasterBibDetectionsPage> listMasterBibDetections(
    String masterEventId, {
    String status = 'REVIEW_REQUIRED',
    int limit = 50,
    String? cursor,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.get(
      '/v1/admin/master-events/${Uri.encodeComponent(masterEventId)}/detections',
      queryParameters: {
        'status': status,
        'limit': limit,
        if (cursor != null) 'cursor': cursor,
      },
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master detection page');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    return MasterBibDetectionsPage(
      items: (data['items'] as List<dynamic>)
          .whereType<Map>()
          .map((item) => MasterBibDetection.fromJson(
                Map<String, dynamic>.from(item),
              ))
          .toList(growable: false),
      nextCursor: data['nextCursor'] as String?,
    );
  }

  @override
  Future<MasterBibDetection> reviewMasterBibDetection({
    required String masterEventId,
    required String detectionId,
    required int revision,
    required String bibNumber,
    required String status,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.put(
      '/v1/admin/master-events/${Uri.encodeComponent(masterEventId)}/detections/${Uri.encodeComponent(detectionId)}/review',
      data: {'revision': revision, 'bibNumber': bibNumber, 'status': status},
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master detection review response');
    }
    return MasterBibDetection.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  @override
  Future<MasterPhotoBackfillPage> enqueueMasterPhotoBackfill(
    String masterEventId, {
    int limit = 100,
    String? cursor,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.post(
      '/v1/admin/master-events/${Uri.encodeComponent(masterEventId)}/photo-analysis/backfill',
      queryParameters: {
        'limit': limit,
        if (cursor != null) 'cursor': cursor,
      },
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master photo backfill response');
    }
    final data = Map<String, dynamic>.from(response.data as Map);
    return MasterPhotoBackfillPage(
      enqueued: data['enqueued'] as int? ?? 0,
      nextCursor: data['nextCursor'] as String?,
    );
  }

  @override
  Future<List<MasterCollaborator>> listMasterCollaborators(
    String eventId, {
    int limit = 100,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.get(
      '/v1/admin/master-events/${Uri.encodeComponent(eventId)}/collaborators',
      queryParameters: {'limit': limit},
      options: _secureOptions(),
    );
    if (response.data is! List) {
      throw StateError('Invalid Master Event collaborators response');
    }
    return (response.data as List)
        .whereType<Map>()
        .map((item) => MasterCollaborator.fromJson(
              Map<String, dynamic>.from(item),
            ))
        .toList(growable: false);
  }

  @override
  Future<MasterCollaborator> assignMasterPhotographer({
    required String eventId,
    required String userId,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    final response = await dio.put(
      '/v1/admin/master-events/${Uri.encodeComponent(eventId)}/collaborators/${Uri.encodeComponent(userId)}',
      options: _secureOptions(),
    );
    if (response.data is! Map) {
      throw StateError('Invalid Master collaborator response');
    }
    return MasterCollaborator.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  @override
  Future<void> revokeMasterPhotographer({
    required String eventId,
    required String userId,
  }) async {
    final dio = _testDio ?? _apiFactory.create(idToken: _idToken).dio;
    await dio.delete(
      '/v1/admin/master-events/${Uri.encodeComponent(eventId)}/collaborators/${Uri.encodeComponent(userId)}',
      options: _secureOptions(),
    );
  }

  Options _secureOptions({Map<String, dynamic>? headers}) => Options(
        headers: headers,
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

  @override
  Future<Event> getEvent(String id) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final res = await dio.get(
      '/v1/events/$id',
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
      final ct = res.headers.value('content-type');
      final status = res.statusCode;
      String preview = '';
      if (data is String) {
        preview = data.length > 280 ? data.substring(0, 280) : data;
      } else if (data != null) {
        preview = data.toString();
        preview = preview.length > 280 ? preview.substring(0, 280) : preview;
      }

      throw StateError(
        'Invalid get event response (status=$status content-type=$ct body=$preview)',
      );
    }
    return _mapEventJson(data);
  }

  @override
  Future<EventInviteLink> getInviteLink(String eventId) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final res = await dio.get(
      '/v1/events/$eventId/invite-link',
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
      throw StateError('Invalid invite link response');
    }
    return EventInviteLink(
      url: (data['url'] as String?) ?? '',
      enabled: (data['enabled'] as bool?) ?? true,
    );
  }

  @override
  Future<EventInviteLink> setInviteLinkEnabled(
      String eventId, bool enabled) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final res = await dio.put(
      '/v1/events/$eventId/invite-link',
      data: <String, dynamic>{
        'enabled': enabled,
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
      throw StateError('Invalid set invite link response');
    }
    return EventInviteLink(
      url: (data['url'] as String?) ?? '',
      enabled: (data['enabled'] as bool?) ?? true,
    );
  }

  @override
  Future<EventInviteLinkPreview> previewInviteLink(
      String eventId, String sig) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final res = await dio.get(
      '/v1/events/$eventId/invite-link/preview',
      queryParameters: {
        'sig': sig,
      },
    );
    final data = res.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Invalid invite link preview response');
    }
    return EventInviteLinkPreview(
      id: data['id'] as String,
      title: data['title'] as String,
      objective: data['objective'] as String,
      location: data['location'] as String,
      startAt: DateTime.parse(data['startAt'] as String),
      endAt: DateTime.parse(data['endAt'] as String),
      coverKey: data['coverKey'] as String?,
    );
  }

  @override
  Future<void> acceptInviteLink(String eventId, String sig) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    await dio.post(
      '/v1/events/$eventId/invite-link/accept',
      queryParameters: {
        'sig': sig,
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

  @override
  Future<List<EventGuest>> listEventGuests(String eventId) async {
    print(
        '🔍 listEventGuests: eventId=$eventId, Token available=${_idToken != null && _idToken!.isNotEmpty}');
    if (_idToken == null || _idToken!.isEmpty) {
      print('❌ listEventGuests: No token available, returning empty list');
      return const <EventGuest>[];
    }

    try {
      final token = await _ensureFreshToken();
      print(
          '🔍 listEventGuests: Calling API with token=${token != null && token.isNotEmpty}');
      final response = await _defaultApi(token).listEventGuests(id: eventId);
      final BuiltList<api.Guest>? items = response.data;
      final count = items?.length ?? 0;
      print('✅ listEventGuests: API returned $count guests');
      return (items?.toList() ?? const <api.Guest>[])
          .map(
            (g) => EventGuest(
              userId: null,
              email: g.email,
              displayName: g.displayName,
              role: g.role.name,
              status: g.status.name,
            ),
          )
          .toList();
    } catch (e) {
      if (e is DioException && e.response?.statusCode == 401) {
        print('❌ listEventGuests 401 body: ${e.response?.data}');
      }
      print('❌ listEventGuests failed for eventId=$eventId: $e');
      // Return empty list instead of throwing to prevent app crashes
      return const <EventGuest>[];
    }
  }

  Future<String?> _ensureFreshToken() async {
    try {
      final fresh = await _apiFactory.refreshToken();
      if (fresh != null && fresh.isNotEmpty) {
        print('🔄 Token refreshed, using fresh token');
        return fresh;
      }
    } catch (e) {
      print('⚠️ Token refresh failed: $e');
    }
    return _idToken;
  }

  @override
  Future<List<EventGuest>> listEventGuestsV2(String eventId) async {
    return _listEventGuestsV2WithRetry(eventId, maxRetries: 2);
  }

  Future<List<EventGuest>> _listEventGuestsV2WithRetry(String eventId,
      {int maxRetries = 2, int attempt = 0}) async {
    print(
        '🔍 listEventGuestsV2: Attempt ${attempt + 1}/$maxRetries, Token available=${_idToken != null && _idToken!.isNotEmpty}');

    if (_idToken == null || _idToken!.isEmpty) {
      print(
          '❌ listEventGuestsV2: No token available, falling back to listEventGuests');
      return listEventGuests(eventId);
    }

    try {
      final token = await _ensureFreshToken();
      final response = await _defaultApi(token).listEventGuestsV2(id: eventId);
      final BuiltList<api.GuestV2>? items = response.data;
      final guestCount = items?.length ?? 0;
      print(
          '✅ listEventGuestsV2: Successfully loaded $guestCount guests on attempt ${attempt + 1}');
      return (items?.toList() ?? const <api.GuestV2>[])
          .map(
            (g) => EventGuest(
              userId: g.userId,
              email: g.email,
              displayName: g.displayName,
              role: g.role.name,
              status: g.status.name,
            ),
          )
          .toList(growable: false);
    } catch (e) {
      if (e is DioException && e.response?.statusCode == 401) {
        print('⚠️ listEventGuestsV2 401 body: ${e.response?.data}');
      }
      print('⚠️ listEventGuestsV2 failed on attempt ${attempt + 1}: $e');

      // Retry on 401 errors (might be timing issues with token)
      if (attempt < maxRetries && e.toString().contains('401')) {
        print('🔄 listEventGuestsV2: Retrying after 500ms delay...');
        await Future.delayed(const Duration(milliseconds: 500));
        return _listEventGuestsV2WithRetry(eventId,
            maxRetries: maxRetries, attempt: attempt + 1);
      }

      print(
          '⚠️ listEventGuestsV2: Max retries reached, falling back to listEventGuests');
      return listEventGuests(eventId);
    }
  }

  @override
  Future<List<EventGuest>> inviteEventGuests(
      String eventId, List<String> inviteeEmails) async {
    final req = api.InviteEventGuestsRequest(
      (b) => b..inviteeEmails.replace(inviteeEmails),
    );
    final response = await _defaultApi(_idToken)
        .inviteEventGuests(id: eventId, inviteEventGuestsRequest: req);
    final BuiltList<api.Guest>? items = response.data;
    return (items?.toList() ?? const <api.Guest>[])
        .map(
          (g) => EventGuest(
            userId: null,
            email: g.email,
            displayName: g.displayName,
            role: g.role.name,
            status: g.status.name,
          ),
        )
        .toList();
  }

  @override
  Future<Event> joinEventByCode(String code) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final res = await dio.post(
      '/v1/events/join-by-code',
      data: <String, dynamic>{'code': code},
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
      throw StateError('Invalid join-by-code response');
    }
    return _mapEventJson(data);
  }

  @override
  Future<Event> createEvent(
    String title,
    String objective,
    String location,
    DateTime startAt,
    DateTime endAt,
    String? coverReservationId,
    List<String> inviteeEmails,
    bool allowGuestInvites,
    List<String> frameIds, {
    bool includeTournament = false,
    bool includeSecretSanta = false,
    String? masterType,
  }) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final payload = <String, dynamic>{
      'title': title,
      'objective': objective,
      'location': location,
      'startAt': startAt.toUtc().toIso8601String(),
      'endAt': endAt.toUtc().toIso8601String(),
      'coverReservationId': coverReservationId,
      'inviteeEmails': inviteeEmails,
      'allowGuestInvites': allowGuestInvites,
      'frameIds': frameIds,
      'includeTournament': includeTournament,
      'includeSecretSanta': includeSecretSanta,
      if (masterType != null) 'masterType': masterType,
    };

    final response = await dio.post(
      '/v1/events',
      data: payload,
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
    final data = response.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Invalid create event response');
    }

    return _mapEventJson(data);
  }

  @override
  Future<Event> updateEvent({
    required String eventId,
    required String title,
    required String objective,
    required String location,
    required DateTime startAt,
    required DateTime endAt,
    required bool allowGuestInvites,
    required List<String> frameIds,
    String? coverReservationId,
  }) async {
    final dio = _apiFactory.create(idToken: _idToken).dio;
    final payload = <String, dynamic>{
      'title': title,
      'objective': objective,
      'location': location,
      'startAt': startAt.toUtc().toIso8601String(),
      'endAt': endAt.toUtc().toIso8601String(),
      'coverReservationId': coverReservationId,
      'allowGuestInvites': allowGuestInvites,
      'frameIds': frameIds,
    };

    final response = await dio.put(
      '/v1/events/$eventId',
      data: payload,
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
    final data = response.data;
    if (data is! Map<String, dynamic>) {
      throw StateError('Invalid update event response');
    }
    return _mapEventJson(data);
  }

  @override
  Future<void> deleteEvent(String eventId) async {
    try {
      await _apiFactory.create(idToken: _idToken).dio.delete(
            '/v1/events/$eventId',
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
    } on DioException catch (e) {
      if (e.response?.statusCode == 404) {
        throw EventNotFoundException(eventId);
      }
      if (e.response?.statusCode == 403) {
        throw EventForbiddenException(eventId);
      }
      if (e.response?.statusCode == 409) {
        throw EventHasGuestPhotosException(eventId);
      }
      rethrow;
    }
  }

  static Event _mapEventJson(Map<String, dynamic> data) {
    return Event(
      id: data['id'] as String,
      ownerId: data['ownerId'] as String,
      createdAt: DateTime.parse(data['createdAt'] as String),
      title: data['title'] as String,
      objective: data['objective'] as String,
      location: data['location'] as String,
      startAt: DateTime.parse(data['startAt'] as String),
      endAt: DateTime.parse(data['endAt'] as String),
      coverKey: data['coverKey'] as String?,
      allowGuestInvites: (data['allowGuestInvites'] as bool?) ?? true,
      inviteLinkEnabled: (data['inviteLinkEnabled'] as bool?) ?? true,
      frameIds: (data['frameIds'] as List?)
              ?.map((e) => e.toString())
              .toList(growable: false) ??
          const <String>[],
      eventCode: data['eventCode'] as String?,
      mode: data['mode'] as String? ?? 'NORMAL',
      masterType: data['masterType'] as String?,
      masterEventId: data['masterEventId'] as String?,
      masterRevision: data['masterRevision'] as int?,
      masterPublished: (data['masterPublished'] as bool?) ?? false,
      salesCloseAt: data['salesCloseAt'] is String
          ? DateTime.tryParse(data['salesCloseAt'] as String)
          : null,
      packageName: data['packageName'] as String?,
      packagePrice: data['packagePrice'] as String?,
      packageCurrency: data['packageCurrency'] as String?,
      bibNumberMin: data['bibNumberMin'] as int?,
      bibNumberMax: data['bibNumberMax'] as int?,
    );
  }
}
