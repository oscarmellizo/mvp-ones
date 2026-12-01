import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/collections/adapters/api/collections_api_repository.dart';
import 'package:ones_app/features/collections/domain/collection.dart';
import 'package:ones_app/features/collections/presentation/collections_controller.dart';

void main() {
  test('favorite toggle rolls back its optimistic state when the API fails',
      () async {
    final controller = CollectionsController(_FailingFavoriteRepository());
    final collection = OnesCollection(
      id: 'collection-1',
      ownerId: 'owner-1',
      name: 'Mascotas',
      description: null,
      type: CollectionType.pets,
      coverKey: null,
      purpose: null,
      createdAt: DateTime.utc(2026),
      updatedAt: DateTime.utc(2026),
      joinEnabled: false,
    );

    await expectLater(
      controller.toggleFavorite(collection),
      throwsA(isA<StateError>()),
    );

    expect(controller.favorites, isEmpty);
  });
}

class _FailingFavoriteRepository extends CollectionsApiRepository {
  _FailingFavoriteRepository() : super.forTesting((_) => Dio());

  @override
  Future<void> setFavorite(String collectionId, bool favorite) async {
    throw StateError('offline');
  }
}
