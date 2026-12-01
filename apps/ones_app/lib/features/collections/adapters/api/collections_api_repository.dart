import 'package:dio/dio.dart';
import 'package:flutter_timezone/flutter_timezone.dart';

import '../../../../core/http/ones_api_factory.dart';
import '../../domain/collection.dart';
import '../../domain/collection_invitation.dart';

class CollectionsApiRepository {
  final Dio Function(String? idToken) _dioFactory;
  String? _idToken;

  CollectionsApiRepository(OnesApiFactory apiFactory)
      : _dioFactory = ((token) => apiFactory.create(idToken: token).dio);

  CollectionsApiRepository.forTesting(this._dioFactory);

  void setIdToken(String? token) => _idToken = token;

  Future<void> ensureLife() async {
    await _secureDio().post('/v1/collections/ensure-life');
  }

  Future<void> syncTimeZone() async {
    final timeZone = await FlutterTimezone.getLocalTimezone();
    await _secureDio().put(
      '/v1/users/time-zone',
      data: {'timeZone': timeZone.identifier},
    );
  }

  Future<List<OnesCollection>> list() async {
    final response = await _secureDio().get('/v1/collections');
    return (response.data as List)
        .whereType<Map>()
        .map((item) => OnesCollection.fromJson(Map<String, dynamic>.from(item)))
        .toList(growable: false);
  }

  Future<CollectionListPage> listPage({
    int limit = 50,
    String? nextToken,
  }) async {
    final response = await _secureDio().get(
      '/v1/collections/pages',
      queryParameters: {
        'limit': limit,
        if (nextToken != null && nextToken.isNotEmpty) 'nextToken': nextToken,
      },
    );
    return CollectionListPage.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  Future<CollectionListPage> favoritesPage({
    int limit = 50,
    String? nextToken,
  }) async {
    final response = await _secureDio().get(
      '/v1/collections/favorites',
      queryParameters: {
        'limit': limit,
        if (nextToken != null && nextToken.isNotEmpty) 'nextToken': nextToken,
      },
    );
    return CollectionListPage.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  Future<void> setFavorite(String collectionId, bool favorite) async {
    final path =
        '/v1/collections/${Uri.encodeComponent(collectionId)}/favorite';
    if (favorite) {
      await _secureDio().put(path);
    } else {
      await _secureDio().delete(path);
    }
  }

  Future<OnesCollection> create({
    required String name,
    required String type,
    String? description,
    String? coverKey,
    List<String> inviteeEmails = const [],
  }) async {
    final response = await _secureDio().post(
      '/v1/collections',
      data: {
        'name': name,
        'type': type,
        if (description != null && description.trim().isNotEmpty)
          'description': description.trim(),
        if (coverKey != null && coverKey.trim().isNotEmpty)
          'coverKey': coverKey.trim(),
        if (inviteeEmails.isNotEmpty) 'inviteeEmails': inviteeEmails,
      },
    );
    return OnesCollection.fromJson(
        Map<String, dynamic>.from(response.data as Map));
  }

  Future<List<CollectionMember>> members(String collectionId) async {
    final response =
        await _secureDio().get('/v1/collections/$collectionId/members');
    final data = response.data as Map;
    return (data['items'] as List)
        .whereType<Map>()
        .map((item) =>
            CollectionMember.fromJson(Map<String, dynamic>.from(item)))
        .toList(growable: false);
  }

  Future<CollectionMembersPage> membersPage(
    String collectionId, {
    int limit = 50,
    String? nextToken,
  }) async {
    final response = await _secureDio().get(
      '/v1/collections/$collectionId/members',
      queryParameters: {
        'limit': limit,
        if (nextToken != null && nextToken.isNotEmpty) 'nextToken': nextToken,
      },
    );
    final data = Map<String, dynamic>.from(response.data as Map);
    final owner = data['owner'];
    return CollectionMembersPage(
      items: (data['items'] as List? ?? const [])
          .whereType<Map>()
          .map((item) =>
              CollectionMember.fromJson(Map<String, dynamic>.from(item)))
          .toList(growable: false),
      nextToken: data['nextToken'] as String?,
      owner: owner is Map
          ? CollectionOwnerProfile.fromJson(Map<String, dynamic>.from(owner))
          : null,
    );
  }

  Future<CollectionInvitationsPage> pendingInvitations({
    int limit = 100,
    String? nextToken,
  }) async {
    final response = await _secureDio().get(
      '/v1/collections/invitations',
      queryParameters: {
        'limit': limit,
        if (nextToken != null && nextToken.isNotEmpty) 'nextToken': nextToken,
      },
    );
    final data = Map<String, dynamic>.from(response.data as Map);
    return CollectionInvitationsPage(
      items: (data['items'] as List? ?? const [])
          .whereType<Map>()
          .map((item) =>
              CollectionInvitation.fromJson(Map<String, dynamic>.from(item)))
          .toList(growable: false),
      nextToken: data['nextToken'] as String?,
    );
  }

  Future<void> respondToIncomingInvitation({
    required String collectionId,
    required String action,
  }) async {
    if (action != 'accept' && action != 'reject') {
      throw ArgumentError.value(action, 'action', 'Expected accept or reject');
    }
    await _secureDio().post(
      '/v1/collections/invitations/${Uri.encodeComponent(collectionId)}/respond',
      data: {'action': action},
    );
  }

  Future<List<CollectionMember>> invite(
      String collectionId, List<String> inviteeEmails) async {
    final response = await _secureDio().post(
      '/v1/collections/$collectionId/invitees',
      data: {'inviteeEmails': inviteeEmails},
    );
    return (response.data as List)
        .whereType<Map>()
        .map((item) =>
            CollectionMember.fromJson(Map<String, dynamic>.from(item)))
        .toList(growable: false);
  }

  Future<String> rotateJoinQr(String collectionId) async {
    final response =
        await _secureDio().post('/v1/collections/$collectionId/join-qr/rotate');
    return (response.data as Map)['url'] as String;
  }

  Future<String?> setJoinQr(String collectionId, bool enabled) async {
    final response = await _secureDio().put(
      '/v1/collections/$collectionId/join-qr',
      data: {'enabled': enabled},
    );
    return (response.data as Map)['url'] as String?;
  }

  Future<void> joinByQr({
    required String collectionId,
    required String token,
  }) async {
    await _secureDio().post(
      '/v1/collections/join-qr/join',
      data: {'collectionId': collectionId, 'token': token},
    );
  }

  Future<CollectionMember> respondToInvitation(String token) async {
    final response = await _secureDio().post(
      '/v1/collections/invitations/respond',
      data: {'token': token},
    );
    return CollectionMember.fromJson(
        Map<String, dynamic>.from(response.data as Map));
  }

  Future<void> leave(String collectionId) async {
    await _secureDio().post('/v1/collections/$collectionId/members/leave');
  }

  Future<void> delete(String collectionId) async {
    await _secureDio()
        .delete('/v1/collections/${Uri.encodeComponent(collectionId)}');
  }

  Future<void> removeMember(String collectionId, String memberKey) async {
    await _secureDio().delete(
      '/v1/collections/$collectionId/members/${Uri.encodeComponent(memberKey)}',
    );
  }

  Future<void> transferOwnership(String collectionId, String newOwnerId) async {
    await _secureDio().put(
      '/v1/collections/$collectionId/owner',
      data: {'newOwnerId': newOwnerId},
    );
  }

  Dio _secureDio() {
    final dio = _dioFactory(_idToken);
    dio.options.extra['secure'] = const [
      {'type': 'http', 'scheme': 'bearer', 'name': 'bearerAuth'}
    ];
    return dio;
  }
}
