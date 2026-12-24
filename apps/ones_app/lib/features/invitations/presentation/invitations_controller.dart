import 'package:flutter/foundation.dart';
import 'package:ones_api_client/ones_api_client.dart' as api;
import 'package:shared_preferences/shared_preferences.dart';

import '../adapters/api/invitations_api_repository.dart';
import '../../collections/adapters/api/collections_api_repository.dart';
import '../../collections/domain/collection_invitation.dart';
import '../../professional_profiles/adapters/api/professional_profiles_api.dart';

class InvitationsController extends ChangeNotifier {
  final InvitationsApiRepository repository;
  final CollectionsApiRepository? collectionsRepository;
  final ProfessionalProfilesApi? professionalProfilesApi;

  String? _idToken;

  bool _loading = false;
  Object? _error;

  List<api.Invitation> _items = const [];
  List<CollectionInvitation> _collectionItems = const [];
  List<Map<String, dynamic>> _professionalItems = const [];
  String? _collectionNextToken;
  bool _collectionHasMore = false;
  Object? _collectionError;
  Object? _professionalError;

  static const _seenKey = 'ones.invitations.seenEventIds';
  static const _seenCollectionKey =
      'ones.invitations.seenCollectionInvitationIds';
  static const _seenProfessionalKey =
      'ones.invitations.seenProfessionalAssociationIds';
  Set<String> _seenEventIds = const {};
  Set<String> _seenCollectionInvitationIds = const {};
  Set<String> _seenProfessionalAssociationIds = const {};
  bool _seenLoaded = false;

  InvitationsController({
    required this.repository,
    this.collectionsRepository,
    this.professionalProfilesApi,
  });

  bool get loading => _loading;
  Object? get error => _error;
  List<api.Invitation> get items => _items;
  List<CollectionInvitation> get collectionItems => _collectionItems;
  List<Map<String, dynamic>> get professionalItems => _professionalItems;
  Object? get collectionError => _collectionError;
  Object? get professionalError => _professionalError;
  bool get collectionHasMore => _collectionHasMore;

  int get unreadCount {
    final eventCount = _items
        .where((i) => i.status == api.InvitationStatusEnum.invited)
        .where((i) => !_seenEventIds.contains(i.eventId))
        .length;
    final collectionCount = _collectionItems
        .where((i) => !_seenCollectionInvitationIds.contains(i.seenId))
        .length;
    final professionalCount = _professionalItems
        .where((item) => !_seenProfessionalAssociationIds.contains(
              _professionalSeenId(item),
            ))
        .length;
    final count = eventCount + collectionCount + professionalCount;
    return _collectionHasMore && count < 100 ? 100 : count;
  }

  void setIdToken(String? token) {
    if (_idToken == token) {
      repository.setIdToken(token);
      collectionsRepository?.setIdToken(token);
      professionalProfilesApi?.setIdToken(token);
      return;
    }
    _idToken = token;
    repository.setIdToken(token);
    collectionsRepository?.setIdToken(token);
    professionalProfilesApi?.setIdToken(token);
    _items = const [];
    _collectionItems = const [];
    _professionalItems = const [];
    _collectionNextToken = null;
    _collectionHasMore = false;
    _collectionError = null;
    _professionalError = null;
    _error = null;
    notifyListeners();
  }

  api.Invitation? invitationForEvent(String eventId) {
    for (final i in _items) {
      if (i.eventId == eventId) return i;
    }
    return null;
  }

  Future<void> refresh() async {
    if (_idToken == null || _idToken!.isEmpty) return;
    _setLoading(true);
    try {
      _error = null;
      await _ensureSeenLoaded();
      Object? eventError;
      Object? collectionError;
      Object? professionalError;
      final collections = collectionsRepository;

      Future<void> loadEventInvitations() async {
        try {
          _items = await repository.list();
        } catch (error) {
          eventError = error;
        }
      }

      Future<void> loadCollectionInvitations() async {
        if (collections == null) {
          _collectionItems = const [];
          _collectionNextToken = null;
          _collectionHasMore = false;
          return;
        }
        try {
          final page = await collections.pendingInvitations(limit: 100);
          _collectionItems = page.items;
          _collectionNextToken = page.nextToken;
          _collectionHasMore =
              page.nextToken != null && page.nextToken!.isNotEmpty;
        } catch (error) {
          collectionError = error;
          if (kDebugMode) {
            debugPrint('collection_invitations_list_failed: $error');
          }
        }
      }

      Future<void> loadProfessionalNotifications() async {
        final api = professionalProfilesApi;
        if (api == null) {
          _professionalItems = const [];
          return;
        }
        try {
          _professionalItems = await api.listProfessionalNotifications();
        } catch (error) {
          professionalError = error;
          if (kDebugMode) {
            debugPrint('professional_notifications_list_failed: $error');
          }
        }
      }

      _collectionError = null;
      _professionalError = null;
      await Future.wait([
        loadEventInvitations(),
        loadCollectionInvitations(),
        loadProfessionalNotifications(),
      ]);
      _error = eventError;
      _collectionError = collectionError;
      _professionalError = professionalError;
    } catch (e) {
      _error = e;
    } finally {
      _setLoading(false);
    }
  }

  Future<void> markAllSeen() async {
    await _ensureSeenLoaded();
    final next = <String>{..._seenEventIds};
    final nextCollections = <String>{..._seenCollectionInvitationIds};
    final nextProfessional = <String>{..._seenProfessionalAssociationIds};
    for (final i in _items) {
      next.add(i.eventId);
    }
    for (final invitation in _collectionItems) {
      nextCollections.add(invitation.seenId);
    }
    for (final item in _professionalItems) {
      nextProfessional.add(_professionalSeenId(item));
    }
    final eventsChanged = !setEquals(next, _seenEventIds);
    final collectionsChanged =
        !setEquals(nextCollections, _seenCollectionInvitationIds);
    final professionalsChanged =
        !setEquals(nextProfessional, _seenProfessionalAssociationIds);
    if (!eventsChanged && !collectionsChanged && !professionalsChanged) return;
    _seenEventIds = next;
    _seenCollectionInvitationIds = nextCollections;
    _seenProfessionalAssociationIds = nextProfessional;
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setStringList(_seenKey, next.toList(growable: false));
      await prefs.setStringList(
        _seenCollectionKey,
        nextCollections.toList(growable: false),
      );
      await prefs.setStringList(
        _seenProfessionalKey,
        nextProfessional.toList(growable: false),
      );
    } catch (_) {
      // If SharedPreferences is not available (e.g. some Flutter web setups),
      // keep the in-memory seen set so the app doesn't crash.
    }
    notifyListeners();
  }

  Future<void> _ensureSeenLoaded() async {
    if (_seenLoaded) return;
    try {
      final prefs = await SharedPreferences.getInstance();
      final list = prefs.getStringList(_seenKey) ?? const <String>[];
      _seenEventIds = list.toSet();
      final collectionList =
          prefs.getStringList(_seenCollectionKey) ?? const <String>[];
      _seenCollectionInvitationIds = collectionList.toSet();
      final professionalList =
          prefs.getStringList(_seenProfessionalKey) ?? const <String>[];
      _seenProfessionalAssociationIds = professionalList.toSet();
    } catch (_) {
      _seenEventIds = const {};
      _seenCollectionInvitationIds = const {};
      _seenProfessionalAssociationIds = const {};
    } finally {
      _seenLoaded = true;
    }
  }

  static String _professionalSeenId(Map<String, dynamic> item) {
    final eventId = item['eventId'] as String? ?? '';
    final associationKey = item['associationKey'] as String? ?? '';
    return '$eventId#$associationKey';
  }

  Future<void> accept(String eventId) async {
    _setLoading(true);
    try {
      _error = null;
      await repository.accept(eventId);
      _items =
          _items.where((i) => i.eventId != eventId).toList(growable: false);
      if (_seenEventIds.contains(eventId)) {
        _seenEventIds = {..._seenEventIds}..remove(eventId);
      }
    } catch (e) {
      _error = e;
      rethrow;
    } finally {
      _setLoading(false);
    }
  }

  Future<void> reject(String eventId) async {
    _setLoading(true);
    try {
      _error = null;
      await repository.reject(eventId);
      _items =
          _items.where((i) => i.eventId != eventId).toList(growable: false);
      if (_seenEventIds.contains(eventId)) {
        _seenEventIds = {..._seenEventIds}..remove(eventId);
      }
    } catch (e) {
      _error = e;
      rethrow;
    } finally {
      _setLoading(false);
    }
  }

  Future<void> loadMoreCollectionInvitations() async {
    final collections = collectionsRepository;
    final cursor = _collectionNextToken;
    if (_loading ||
        collections == null ||
        cursor == null ||
        cursor.isEmpty ||
        _idToken == null ||
        _idToken!.isEmpty) {
      return;
    }
    _setLoading(true);
    try {
      final page = await collections.pendingInvitations(
        limit: 100,
        nextToken: cursor,
      );
      final byId = <String, CollectionInvitation>{
        for (final item in _collectionItems) item.seenId: item,
        for (final item in page.items) item.seenId: item,
      };
      _collectionItems = byId.values.toList(growable: false);
      _collectionNextToken = page.nextToken;
      _collectionHasMore = page.nextToken != null && page.nextToken!.isNotEmpty;
      _collectionError = null;
    } catch (error) {
      _collectionError = error;
      rethrow;
    } finally {
      _setLoading(false);
    }
  }

  Future<void> acceptCollection(String collectionId) =>
      _respondToCollection(collectionId, 'accept');

  Future<void> rejectCollection(String collectionId) =>
      _respondToCollection(collectionId, 'reject');

  Future<void> _respondToCollection(String collectionId, String action) async {
    final collections = collectionsRepository;
    if (collections == null) {
      throw StateError('Collection invitations are unavailable');
    }
    _setLoading(true);
    try {
      _collectionError = null;
      final responded = _collectionItems
          .where((invitation) => invitation.collectionId == collectionId)
          .firstOrNull;
      await collections.respondToIncomingInvitation(
        collectionId: collectionId,
        action: action,
      );
      _collectionItems = _collectionItems
          .where((invitation) => invitation.collectionId != collectionId)
          .toList(growable: false);
      if (responded != null) {
        _seenCollectionInvitationIds = {
          ..._seenCollectionInvitationIds,
          responded.seenId,
        };
      }
      await _persistSeenCollections();
    } catch (error) {
      _collectionError = error;
      rethrow;
    } finally {
      _setLoading(false);
    }
  }

  Future<void> _persistSeenCollections() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setStringList(
        _seenCollectionKey,
        _seenCollectionInvitationIds.toList(growable: false),
      );
    } catch (_) {
      // Keep the in-memory state if browser storage is unavailable.
    }
  }

  void _setLoading(bool value) {
    _loading = value;
    notifyListeners();
  }
}
