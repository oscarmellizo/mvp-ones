import 'package:flutter/foundation.dart';

import '../adapters/api/collections_api_repository.dart';
import '../domain/collection.dart';

class CollectionsController extends ChangeNotifier {
  final CollectionsApiRepository repository;
  String? _idToken;
  String? _sessionUserId;
  bool _ensuredLife = false;
  bool _timeZoneSynced = false;
  bool _loading = false;
  bool _loadingMore = false;
  Object? _error;
  List<OnesCollection> _collections = const [];
  List<OnesCollection> _favorites = const [];
  String? _nextToken;
  String? _favoritesNextToken;

  CollectionsController(this.repository);

  bool get loading => _loading;
  bool get loadingMore => _loadingMore;
  Object? get error => _error;
  List<OnesCollection> get collections => _collections;
  List<OnesCollection> get favorites => _favorites;
  bool get hasMore => _nextToken != null;
  bool get hasMoreFavorites => _favoritesNextToken != null;

  void setIdToken(String? token, {String? userId}) {
    if (_idToken == token && _sessionUserId == userId) return;
    _idToken = token;
    _sessionUserId = userId;
    _ensuredLife = false;
    _timeZoneSynced = false;
    _collections = const [];
    _favorites = const [];
    _nextToken = null;
    _favoritesNextToken = null;
    _error = null;
    notifyListeners();
  }

  Future<void> refresh() async {
    if (_idToken == null || _idToken!.isEmpty) return;
    _loading = true;
    _error = null;
    notifyListeners();
    try {
      if (!_timeZoneSynced) {
        try {
          await repository.syncTimeZone();
          _timeZoneSynced = true;
        } catch (_) {
          // Time-zone sync is retried on the next refresh without blocking collections.
        }
      }
      if (!_ensuredLife) {
        await repository.ensureLife();
        _ensuredLife = true;
      }
      final pages = await Future.wait([
        repository.listPage(),
        repository.favoritesPage(),
      ]);
      final collectionPage = pages[0];
      final favoritesPage = pages[1];
      _collections = collectionPage.items;
      _favorites = favoritesPage.items
          .map((collection) => collection.copyWithFavorite(true))
          .toList(growable: false);
      _nextToken = collectionPage.nextToken;
      _favoritesNextToken = favoritesPage.nextToken;
    } catch (error) {
      _error = error;
    } finally {
      _loading = false;
      notifyListeners();
    }
  }

  Future<void> loadMore() async {
    final token = _nextToken;
    if (_loadingMore || token == null) return;
    _loadingMore = true;
    notifyListeners();
    try {
      final page = await repository.listPage(nextToken: token);
      final existingIds = _collections.map((item) => item.id).toSet();
      _collections = [
        ..._collections,
        ...page.items.where((item) => !existingIds.contains(item.id)),
      ];
      _nextToken = page.nextToken;
    } catch (error) {
      _error = error;
    } finally {
      _loadingMore = false;
      notifyListeners();
    }
  }

  Future<void> loadMoreFavorites() async {
    final token = _favoritesNextToken;
    if (_loadingMore || token == null) return;
    _loadingMore = true;
    notifyListeners();
    try {
      final page = await repository.favoritesPage(nextToken: token);
      final existingIds = _favorites.map((item) => item.id).toSet();
      _favorites = [
        ..._favorites,
        ...page.items
            .where((item) => !existingIds.contains(item.id))
            .map((item) => item.copyWithFavorite(true)),
      ];
      _favoritesNextToken = page.nextToken;
    } catch (error) {
      _error = error;
    } finally {
      _loadingMore = false;
      notifyListeners();
    }
  }

  Future<void> toggleFavorite(OnesCollection collection) async {
    final nextValue = !collection.isFavorite;
    final previousCollections = _collections;
    final previousFavorites = _favorites;
    _collections = _collections
        .map((item) =>
            item.id == collection.id ? item.copyWithFavorite(nextValue) : item)
        .toList(growable: false);
    if (nextValue) {
      _favorites = [
        collection.copyWithFavorite(true),
        ..._favorites.where((item) => item.id != collection.id),
      ];
    } else {
      _favorites =
          _favorites.where((item) => item.id != collection.id).toList();
    }
    notifyListeners();
    try {
      await repository.setFavorite(collection.id, nextValue);
    } catch (_) {
      _collections = previousCollections;
      _favorites = previousFavorites;
      notifyListeners();
      rethrow;
    }
  }

  Future<OnesCollection> create({
    required String name,
    required CollectionType type,
    String? description,
    List<String> inviteeEmails = const [],
  }) async {
    final collection = await repository.create(
      name: name,
      type: type.apiValue,
      description: description,
      inviteeEmails: inviteeEmails,
    );
    _collections = [collection, ..._collections];
    notifyListeners();
    return collection;
  }

  Future<List<CollectionMember>> members(String collectionId) =>
      repository.members(collectionId);

  Future<CollectionMembersPage> membersPage(
    String collectionId, {
    int limit = 50,
    String? nextToken,
  }) =>
      repository.membersPage(
        collectionId,
        limit: limit,
        nextToken: nextToken,
      );

  Future<List<CollectionMember>> invite(
      String collectionId, List<String> emails) async {
    final members = await repository.invite(collectionId, emails);
    return members;
  }

  Future<String> rotateJoinQr(String collectionId) =>
      repository.rotateJoinQr(collectionId);

  Future<String?> setJoinQr(String collectionId, bool enabled) =>
      repository.setJoinQr(collectionId, enabled);

  Future<void> joinByQr({
    required String collectionId,
    required String token,
  }) async {
    await repository.joinByQr(collectionId: collectionId, token: token);
    await refresh();
  }

  Future<void> leave(String collectionId) async {
    await repository.leave(collectionId);
    _collections = _collections
        .where((collection) => collection.id != collectionId)
        .toList();
    _favorites = _favorites
        .where((collection) => collection.id != collectionId)
        .toList();
    notifyListeners();
  }

  Future<void> delete(String collectionId) async {
    await repository.delete(collectionId);
    _collections = _collections
        .where((collection) => collection.id != collectionId)
        .toList();
    _favorites = _favorites
        .where((collection) => collection.id != collectionId)
        .toList();
    notifyListeners();
  }

  Future<void> removeMember(String collectionId, String memberKey) =>
      repository.removeMember(collectionId, memberKey);

  Future<void> transferOwnership(String collectionId, String newOwnerId) async {
    await repository.transferOwnership(collectionId, newOwnerId);
    await refresh();
  }

  Future<CollectionMember> respondToInvitation(String token) =>
      repository.respondToInvitation(token);
}
