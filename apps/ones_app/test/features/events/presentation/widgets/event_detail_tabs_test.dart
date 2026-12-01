import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:dio/dio.dart';
import 'package:ones_api_client/ones_api_client.dart';
import 'package:provider/provider.dart';

import 'package:ones_app/core/i18n/translations_service.dart';
import 'package:ones_app/features/events/presentation/widgets/event_detail_tabs.dart';
import 'package:ones_app/features/secret_santa/presentation/secret_santa_ui_messages.dart';

class _FakeTranslationsService extends TranslationsService {
  _FakeTranslationsService()
      : super(OnesApiClient(basePathOverride: 'http://localhost:0'));

  @override
  String translate(String key, {String? fallback}) {
    return fallback ?? key;
  }
}

void main() {
  testWidgets('EventDetailTabs renders and triggers onChanged', (
    WidgetTester tester,
  ) async {
    int? changedTo;

    await tester.pumpWidget(
      ChangeNotifierProvider<TranslationsService>.value(
        value: _FakeTranslationsService(),
        child: MaterialApp(
          home: Scaffold(
            body: EventDetailTabs(
              index: 0,
              onChanged: (i) {
                changedTo = i;
              },
            ),
          ),
        ),
      ),
    );

    expect(find.text('Gallery'), findsOneWidget);
    expect(find.text('Details'), findsOneWidget);

    await tester.tap(find.text('Details'));
    await tester.pump();

    expect(changedTo, 1);
  });

  testWidgets('keeps complement indices stable when both are active', (
    WidgetTester tester,
  ) async {
    int? changedTo;

    await tester.pumpWidget(
      ChangeNotifierProvider<TranslationsService>.value(
        value: _FakeTranslationsService(),
        child: MaterialApp(
          home: Scaffold(
            body: EventDetailTabs(
              index: 0,
              showTournament: true,
              showSecretSanta: true,
              secretSantaIndex: 3,
              onChanged: (index) => changedTo = index,
            ),
          ),
        ),
      ),
    );

    expect(find.text('Torneo'), findsOneWidget);
    expect(find.text('Amigo Secreto'), findsOneWidget);
    await tester.tap(find.text('Amigo Secreto'));
    await tester.pump();
    expect(changedTo, 3);
  });

  test('photo actions are hidden on enabled complement tabs only', () {
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 2,
        tournamentEnabled: true,
        secretSantaEnabled: true,
      ),
      isFalse,
    );
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 3,
        tournamentEnabled: true,
        secretSantaEnabled: true,
      ),
      isFalse,
    );
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 2,
        tournamentEnabled: false,
        secretSantaEnabled: true,
      ),
      isFalse,
    );
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 0,
        tournamentEnabled: true,
        secretSantaEnabled: true,
      ),
      isTrue,
    );
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 1,
        tournamentEnabled: true,
        secretSantaEnabled: true,
      ),
      isTrue,
    );
  });

  test('Secret Santa draw failures are explained in Spanish', () {
    final request = RequestOptions(path: '/draw');
    final error = DioException(
      requestOptions: request,
      response: Response(
        requestOptions: request,
        statusCode: 409,
        data: {'message': 'Every selected member must have an email address'},
      ),
    );

    expect(
      secretSantaDrawErrorMessage(error),
      'Todos los participantes seleccionados deben tener correo.',
    );
    expect(
      secretSantaSpanishFallbacks['secret_santa.conditions'],
      'Condiciones del intercambio',
    );
    expect(
      secretSantaSpanishFallbacks['secret_santa.result_heading'],
      'Tu amigo secreto es',
    );
    expect(
      secretSantaSpanishFallbacks['secret_santa.result_privacy_note'],
      'Este resultado es privado. Guárdalo en secreto hasta el intercambio.',
    );
    final permissionError = DioException(
      requestOptions: request,
      response: Response(
        requestOptions: request,
        statusCode: 500,
        data: {
          'message':
              'AccessDeniedException: not authorized to perform BatchWriteItem',
        },
      ),
    );
    expect(
      secretSantaSelectionErrorMessage(permissionError),
      'El servidor no tiene permiso para guardar esta selección. Contacta al equipo de Ones; no cambies los participantes.',
    );
  });
}
