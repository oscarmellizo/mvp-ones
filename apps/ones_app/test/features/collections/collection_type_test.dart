import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/collections/domain/collection.dart';

void main() {
  test('new collection categories round-trip through the API type', () {
    for (final type in const [
      CollectionType.pets,
      CollectionType.travel,
      CollectionType.home,
    ]) {
      expect(CollectionType.fromApi(type.apiValue), type);
      expect(type.label('es'), isNotEmpty);
      expect(type.label('en'), isNotEmpty);
      expect(type.iconName, isNotEmpty);
    }
  });
}
