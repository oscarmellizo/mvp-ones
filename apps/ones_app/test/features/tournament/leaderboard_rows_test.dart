import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/tournament/presentation/leaderboard_rows.dart';

void main() {
  group('buildTournamentRankingRows', () {
    test('reads new category counts and uses them as fallback rank criteria',
        () {
      final rows = buildTournamentRankingRows(
        leaderboard: [
          {
            'userId': 'two-points',
            'displayName': 'Second',
            'points': 6,
            'exactCount': 0,
            'fivePointCount': 0,
            'threePointCount': 0,
            'twoPointCount': 3,
          },
          {
            'userId': 'three-points',
            'displayName': 'First',
            'points': 6,
            'exactCount': 0,
            'fivePointCount': 0,
            'threePointCount': 2,
            'twoPointCount': 0,
          },
        ],
        participants: const [],
        participantsLoaded: false,
      );

      expect(rows.map((row) => row.userId), ['three-points', 'two-points']);
      expect(rows.first.threePointCount, 2);
      expect(rows.first.twoPointCount, 0);
      expect(rows.last.threePointCount, 0);
      expect(rows.last.twoPointCount, 3);
    });

    test('defaults new category counts for legacy leaderboard payloads', () {
      final rows = buildTournamentRankingRows(
        leaderboard: const [
          {
            'userId': 'legacy',
            'displayName': 'Legacy',
            'points': 10,
            'exactCount': 1,
            'fivePointCount': 0,
          },
        ],
        participants: const [],
        participantsLoaded: false,
      );

      expect(rows.single.threePointCount, 0);
      expect(rows.single.twoPointCount, 0);
    });

    test('uses preferred names and collapses duplicate invite identities', () {
      final rows = buildTournamentRankingRows(
        leaderboard: [
          {
            'userId': 'universe-current',
            'displayName': 'Universo Explicado',
            'points': 18,
            'exactCount': 1,
            'fivePointCount': 3,
            'place': 2,
          },
          {
            'userId': 'universe-legacy',
            'displayName': 'Universo Explicado',
            'points': 0,
            'exactCount': 0,
            'fivePointCount': 0,
            'place': 4,
          },
        ],
        participants: [
          {
            'userId': 'owner',
            'email': 'owner@example.com',
            'displayName': 'Oscar',
            'role': 'owner',
            'status': 'owner',
          },
          {
            'userId': 'universe-current',
            'email': 'universe@example.com',
            'displayName': 'Nombre preferido',
            'role': 'guest',
            'status': 'accepted',
          },
          {
            'userId': 'universe-legacy',
            'email': 'universe@example.com',
            'displayName': 'Nombre preferido',
            'role': 'guest',
            'status': 'accepted',
          },
          {
            'userId': 'pending',
            'email': 'pending@example.com',
            'displayName': 'Invitado pendiente',
            'role': 'guest',
            'status': 'invited',
          },
        ],
        participantsLoaded: true,
      );

      expect(rows, hasLength(2));
      expect(rows.first.userId, 'universe-current');
      expect(rows.first.displayName, 'Nombre preferido');
      expect(rows.first.points, 18);
      expect(rows.first.place, 2);
      expect(rows.last.userId, 'owner');
      expect(rows.last.hasPrediction, isFalse);
      expect(rows.map((row) => row.userId), isNot(contains('pending')));
    });

    test('deduplicates repeated score rows for the same participant', () {
      final rows = buildTournamentRankingRows(
        leaderboard: [
          {
            'userId': 'member',
            'displayName': 'Stale name',
            'points': 18,
            'exactCount': 1,
            'fivePointCount': 3,
            'place': 1,
          },
          {
            'userId': 'member',
            'displayName': 'Stale name',
            'points': 0,
            'exactCount': 0,
            'fivePointCount': 0,
            'place': 4,
          },
        ],
        participants: [
          {
            'userId': 'member',
            'email': 'member@example.com',
            'displayName': 'Preferred name',
            'role': 'guest',
            'status': 'accepted',
          },
        ],
        participantsLoaded: true,
      );

      expect(rows, hasLength(1));
      expect(rows.single.displayName, 'Preferred name');
      expect(rows.single.points, 18);
    });

    test('keeps different guests with the same preferred name distinct', () {
      final rows = buildTournamentRankingRows(
        leaderboard: const [],
        participants: [
          {
            'userId': 'guest-1',
            'email': 'one@example.com',
            'displayName': 'Alex',
            'role': 'guest',
            'status': 'accepted',
          },
          {
            'userId': 'guest-2',
            'email': 'two@example.com',
            'displayName': 'Alex',
            'role': 'guest',
            'status': 'accepted',
          },
        ],
        participantsLoaded: true,
      );

      expect(rows, hasLength(2));
      expect(rows.map((row) => row.email).toSet(), {
        'one@example.com',
        'two@example.com',
      });
      expect(rows.every((row) => !row.hasPrediction), isTrue);
    });

    test(
      'falls back to unique scored users when the member list is unavailable',
      () {
        final rows = buildTournamentRankingRows(
          leaderboard: [
            {
              'userId': 'member',
              'displayName': 'Stored name',
              'points': 18,
              'exactCount': 1,
              'fivePointCount': 3,
              'place': 1,
            },
            {
              'userId': 'member',
              'displayName': 'Stored name',
              'points': 0,
              'exactCount': 0,
              'fivePointCount': 0,
              'place': 4,
            },
          ],
          participants: const [],
          participantsLoaded: false,
        );

        expect(rows, hasLength(1));
        expect(rows.single.displayName, 'Stored name');
        expect(rows.single.points, 18);
      },
    );
  });
}
