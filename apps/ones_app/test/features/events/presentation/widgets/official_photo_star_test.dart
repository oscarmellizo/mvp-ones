import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/events/presentation/widgets/official_photo_star.dart';

void main() {
  testWidgets('shows a small gold star only for official photos',
      (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Row(
          children: [
            OfficialPhotoStar(ownerName: 'Fotografía oficial'),
            OfficialPhotoStar(ownerName: 'Ana'),
          ],
        ),
      ),
    );

    final star = tester.widget<Icon>(find.byIcon(Icons.star));
    expect(find.byIcon(Icons.star), findsOneWidget);
    expect(star.color, const Color(0xFFFFD700));
    expect(star.size, 16);
    expect(find.bySemanticsLabel('Fotografía oficial'), findsOneWidget);
  });

  testWidgets('labels professional uploads without changing official fallback',
      (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Row(
          children: [
            OfficialPhotoStar(
              ownerName: 'Fotografía oficial',
              photoOrigin: 'PROFESSIONAL',
            ),
            OfficialPhotoStar(ownerName: 'Luis', photoOrigin: 'STANDARD'),
          ],
        ),
      ),
    );

    expect(find.text('Foto profesional'), findsOneWidget);
    expect(find.byTooltip('Foto profesional'), findsOneWidget);
    expect(find.byIcon(Icons.star), findsOneWidget);
  });
}
