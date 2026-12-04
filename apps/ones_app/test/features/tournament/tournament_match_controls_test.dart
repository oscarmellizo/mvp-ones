import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:ones_api_client/ones_api_client.dart';
import 'package:ones_app/core/i18n/translations_service.dart';
import 'package:ones_app/features/tournament/adapters/api/tournament_api_repository.dart';
import 'package:ones_app/features/tournament/presentation/tournament_tab_page.dart';
import 'package:provider/provider.dart';

class _FakeTranslationsService extends TranslationsService {
  _FakeTranslationsService()
      : super(OnesApiClient(basePathOverride: 'http://localhost:0'));

  @override
  String translate(String key, {String? fallback}) => fallback ?? key;
}

class _FakeTournamentApiRepository extends Fake
    implements TournamentApiRepository {
  _FakeTournamentApiRepository(this.view);

  final Map<String, dynamic> view;
  String? resetMatchId;
  bool? confirmedKnockoutReset;

  @override
  Future<Map<String, dynamic>> get(String eventId) async => view;

  @override
  Future<List<Map<String, dynamic>>> eventMembers(String eventId) async =>
      const [];

  @override
  Future<void> startMatch(String eventId, String matchId) async {
    final matches =
        (view['tournament'] as Map<String, dynamic>)['matches'] as List;
    matches.cast<Map<String, dynamic>>().firstWhere(
          (item) => item['id'] == matchId,
        )['status'] = 'IN_PROGRESS';
  }

  @override
  Future<void> resetMatch(
    String eventId,
    String matchId, {
    bool confirmKnockoutReset = false,
  }) async {
    resetMatchId = matchId;
    confirmedKnockoutReset = confirmKnockoutReset;
    final matches =
        (view['tournament'] as Map<String, dynamic>)['matches'] as List;
    final match = matches.cast<Map<String, dynamic>>().firstWhere(
          (item) => item['id'] == matchId,
        );
    match
      ..['status'] = 'PENDING'
      ..['homeGoals'] = null
      ..['awayGoals'] = null
      ..['penaltyWinnerTeamId'] = null;
  }
}

void main() {
  testWidgets('hides result entry while prediction registration is open', (
    tester,
  ) async {
    final api = _FakeTournamentApiRepository(
      _view(matchStatus: 'IN_PROGRESS', groupStatus: 'OPEN'),
    );
    final translations = _FakeTranslationsService();
    addTearDown(translations.dispose);

    await tester.pumpWidget(_app(api, translations));
    await tester.pumpAndSettle();

    expect(
      find.text(
        'Cierra la inscripción de pronósticos para cargar o corregir resultados reales.',
      ),
      findsOneWidget,
    );
    expect(find.text('Finalizar partido'), findsNothing);
    expect(find.text('Corregir resultado'), findsNothing);
    expect(find.text('Reiniciar partido'), findsOneWidget);
  });

  testWidgets('resets a finished match and preserves assigned teams', (
    tester,
  ) async {
    final api = _FakeTournamentApiRepository(
      _view(matchStatus: 'FINISHED', groupStatus: 'CLOSED'),
    );
    final translations = _FakeTranslationsService();
    addTearDown(translations.dispose);

    await tester.pumpWidget(_app(api, translations));
    await tester.pumpAndSettle();

    final resetButton = find.text('Reiniciar partido');
    await tester.ensureVisible(resetButton);
    await tester.tap(resetButton);
    await tester.pumpAndSettle();
    expect(find.byType(AlertDialog), findsOneWidget);

    await tester.tap(find.text('Reiniciar'));
    await tester.pumpAndSettle();

    expect(api.resetMatchId, 'final');
    expect(api.confirmedKnockoutReset, isFalse);
    expect(find.text('Reiniciar partido'), findsNothing);
    expect(find.text('Iniciar partido'), findsOneWidget);

    final startButton = find.text('Iniciar partido');
    await tester.ensureVisible(startButton);
    await tester.tap(startButton);
    await tester.pumpAndSettle();

    final scoreFields = tester
        .widgetList<TextField>(find.byType(TextField))
        .where((field) => field.keyboardType == TextInputType.number)
        .toList();
    expect(scoreFields, hasLength(2));
    expect(
        scoreFields.every((field) => field.controller!.text.isEmpty), isTrue);
  });
}

Widget _app(
  TournamentApiRepository api,
  TranslationsService translations,
) {
  return MultiProvider(
    providers: [
      Provider<TournamentApiRepository>.value(value: api),
      ChangeNotifierProvider<TranslationsService>.value(value: translations),
    ],
    child: const MaterialApp(
      home: Scaffold(
        body: TournamentTabPage(eventId: 'event-1'),
      ),
    ),
  );
}

Map<String, dynamic> _view({
  required String matchStatus,
  required String groupStatus,
}) {
  return {
    'owner': true,
    'delegate': false,
    'forecastsRevealed': false,
    'myPrediction': <String, dynamic>{},
    'tournament': {
      'configured': true,
      'teams': [
        {'id': 'team-1', 'name': 'Equipo 1'},
        {'id': 'team-2', 'name': 'Equipo 2'},
      ],
      'matches': [
        {
          'id': 'final',
          'phase': 'FINAL',
          'homeTeamId': 'team-1',
          'awayTeamId': 'team-2',
          'status': matchStatus,
          'homeGoals': matchStatus == 'FINISHED' ? 2 : null,
          'awayGoals': matchStatus == 'FINISHED' ? 1 : null,
          'penaltyWinnerTeamId': null,
        },
      ],
      'groupPredictionPeriod': {'status': groupStatus},
      'knockoutPredictionPeriod': {'status': groupStatus},
      'delegateUserIds': <String>[],
      'delegateEmails': <String>[],
      'manualTieOrder': <String>[],
    },
  };
}
