import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:dio/dio.dart';
import 'package:ones_api_client/ones_api_client.dart';
import 'package:provider/provider.dart';

import 'package:ones_app/core/i18n/translations_service.dart';
import 'package:ones_app/features/events/presentation/widgets/event_detail_tabs.dart';
import 'package:ones_app/features/events/presentation/widgets/event_detail_header.dart';
import 'package:ones_app/features/invitations/adapters/api/invitations_api_repository.dart';
import 'package:ones_app/features/invitations/presentation/invitations_controller.dart';
import 'package:ones_app/features/secret_santa/adapters/secret_santa_api_repository.dart';
import 'package:ones_app/features/secret_santa/presentation/secret_santa_tab_page.dart';
import 'package:ones_app/features/secret_santa/presentation/secret_santa_ui_messages.dart';

class _FakeTranslationsService extends TranslationsService {
  _FakeTranslationsService()
      : super(OnesApiClient(basePathOverride: 'http://localhost:0'));

  @override
  String translate(String key, {String? fallback}) {
    return fallback ?? key;
  }

  @override
  Future<void> ensurePageTranslations({
    required String page,
    required Set<String> requiredKeys,
  }) async {}
}

void main() {
  testWidgets('Event header separates title from actions on mobile', (
    WidgetTester tester,
  ) async {
    tester.view.physicalSize = const Size(360, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final invitations = InvitationsController(
      repository: InvitationsApiRepository.forTesting(
        (_) => OnesApiClient(basePathOverride: 'http://localhost:0')
            .getDefaultApi(),
      ),
    );
    addTearDown(invitations.dispose);

    await tester.pumpWidget(
      MultiProvider(
        providers: [
          ChangeNotifierProvider<TranslationsService>.value(
            value: _FakeTranslationsService(),
          ),
          ChangeNotifierProvider<InvitationsController>.value(
            value: invitations,
          ),
        ],
        child: MaterialApp(
          home: Scaffold(
            body: EventDetailHeader(
              title: 'Evento de celebracion familiar con nombre largo',
              subtitle: '30/11/2026 - Fiesta Mexicana',
              onBack: () {},
              onBell: () {},
            ),
          ),
        ),
      ),
    );

    expect(
      find.text('Evento de celebracion familiar con nombre largo'),
      findsOneWidget,
    );
    expect(find.text('30/11/2026 - Fiesta Mexicana'), findsOneWidget);
    expect(find.byTooltip('Ayuda'), findsOneWidget);
    expect(find.byTooltip('Invitaciones'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('Secret Santa details remain clear on a phone-sized screen', (
    WidgetTester tester,
  ) async {
    tester.view.physicalSize = const Size(360, 800);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);

    final dio = Dio()
      ..interceptors.add(
        InterceptorsWrapper(
          onRequest: (options, handler) {
            handler.resolve(
              Response(
                requestOptions: options,
                data: {
                  'game': {
                    'status': 'DRAWN',
                    'minBudget': '80000',
                    'currency': 'COP',
                    'deliveryDate': '2026-11-30',
                    'deliveryTime': '18:00:00',
                    'deliveryTimeZone': 'America/Bogota',
                    'deliveryLocation': 'Fiesta Mexicana',
                    'drawVersion': 1,
                  },
                  'selected': true,
                  'showConditions': true,
                  'myResult': {
                    'preferredName': 'Andrea',
                    'realName': 'Andrea Pérez',
                  },
                },
              ),
            );
          },
        ),
      );
    final repository = SecretSantaApiRepository.forTesting((_) => dio);

    await tester.pumpWidget(
      MultiProvider(
        providers: [
          ChangeNotifierProvider<TranslationsService>.value(
            value: _FakeTranslationsService(),
          ),
          Provider<SecretSantaApiRepository>.value(value: repository),
        ],
        child: const MaterialApp(
          home: Scaffold(
            body: SecretSantaTabPage(
              eventId: 'event-1',
              ownerId: 'owner-1',
              currentUserId: 'member-1',
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('80.000 COP'), findsOneWidget);
    expect(find.text('30/11/2026'), findsOneWidget);
    expect(find.text('18:00'), findsOneWidget);
    expect(find.text('Fiesta Mexicana'), findsOneWidget);
    expect(find.text('Tu amigo secreto es'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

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

  testWidgets('professional tabs are inserted before existing complements', (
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
              showPhotographer: true,
              showOrganizer: true,
              showTournament: true,
              showSecretSanta: true,
              tournamentIndex: 4,
              secretSantaIndex: 5,
              onChanged: (index) => changedTo = index,
            ),
          ),
        ),
      ),
    );

    expect(find.text('Fotógrafo'), findsOneWidget);
    expect(find.text('Organizador'), findsOneWidget);
    await tester.tap(find.text('Organizador'));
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
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 2,
        tournamentEnabled: true,
        secretSantaEnabled: true,
        photographerEnabled: true,
        organizerEnabled: true,
      ),
      isFalse,
    );
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 3,
        tournamentEnabled: true,
        secretSantaEnabled: true,
        photographerEnabled: true,
        organizerEnabled: true,
      ),
      isFalse,
    );
    expect(
      shouldShowEventPhotoActions(
        tabIndex: 4,
        tournamentEnabled: true,
        secretSantaEnabled: true,
        photographerEnabled: true,
        organizerEnabled: true,
      ),
      isFalse,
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
