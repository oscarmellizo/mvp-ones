import 'package:flutter_test/flutter_test.dart';
import 'package:ones_app/features/tournament/presentation/prediction_feedback.dart';

void main() {
  group('PredictionFeedback', () {
    test('keeps blank and incomplete forecasts distinct from a 0-0 score', () {
      final missing = PredictionFeedback.evaluate(
        predictedHome: null,
        predictedAway: null,
        actualHome: 0,
        actualAway: 0,
        matchFinished: true,
      );
      final incomplete = PredictionFeedback.evaluate(
        predictedHome: 0,
        predictedAway: null,
        actualHome: 0,
        actualAway: 0,
        matchFinished: true,
      );
      final explicitZero = PredictionFeedback.evaluate(
        predictedHome: 0,
        predictedAway: 0,
        actualHome: 0,
        actualAway: 0,
        matchFinished: true,
      );

      expect(missing.type, PredictionFeedbackType.missing);
      expect(incomplete.type, PredictionFeedbackType.incomplete);
      expect(explicitZero.type, PredictionFeedbackType.exact);
      expect(missing.pointsAwarded, 0);
      expect(incomplete.pointsAwarded, 0);
      expect(explicitZero.pointsAwarded, 10);
    });

    test('waits for the official result before showing accuracy', () {
      final feedback = PredictionFeedback.evaluate(
        predictedHome: 2,
        predictedAway: 1,
        actualHome: 2,
        actualAway: 1,
        matchFinished: false,
      );

      expect(feedback.type, PredictionFeedbackType.waiting);
      expect(feedback.homeScoreCorrect, isNull);
      expect(feedback.awayScoreCorrect, isNull);
      expect(feedback.pointsAwarded, isNull);
    });

    test('marks exact and winner plus goal hits separately', () {
      final exact = PredictionFeedback.evaluate(
        predictedHome: 2,
        predictedAway: 1,
        actualHome: 2,
        actualAway: 1,
        matchFinished: true,
      );
      final partial = PredictionFeedback.evaluate(
        predictedHome: 2,
        predictedAway: 0,
        actualHome: 2,
        actualAway: 1,
        matchFinished: true,
      );

      expect(exact.type, PredictionFeedbackType.exact);
      expect(exact.pointsAwarded, 10);
      expect(partial.type, PredictionFeedbackType.winnerAndGoals);
      expect(partial.homeScoreCorrect, isTrue);
      expect(partial.awayScoreCorrect, isFalse);
      expect(partial.pointsAwarded, 5);
    });

    test('awards two points for only matching away goals', () {
      final partial = PredictionFeedback.evaluate(
        predictedHome: 0,
        predictedAway: 1,
        actualHome: 2,
        actualAway: 1,
        matchFinished: true,
      );

      expect(partial.type, PredictionFeedbackType.goalsOnly);
      expect(partial.homeScoreCorrect, isFalse);
      expect(partial.awayScoreCorrect, isTrue);
      expect(partial.pointsAwarded, 2);
    });

    test('awards three points for only predicting the winner', () {
      final feedback = PredictionFeedback.evaluate(
        predictedHome: 4,
        predictedAway: 2,
        actualHome: 3,
        actualAway: 1,
        matchFinished: true,
      );

      expect(feedback.type, PredictionFeedbackType.winnerOnly);
      expect(feedback.homeScoreCorrect, isFalse);
      expect(feedback.awayScoreCorrect, isFalse);
      expect(feedback.pointsAwarded, 3);
    });

    test('does not award the winner-only tier for a correctly predicted draw',
        () {
      final feedback = PredictionFeedback.evaluate(
        predictedHome: 3,
        predictedAway: 3,
        actualHome: 1,
        actualAway: 1,
        matchFinished: true,
      );

      expect(feedback.type, PredictionFeedbackType.correctDrawNoPoints);
      expect(feedback.pointsAwarded, 0);
    });

    test('awards only two points for a goal hit in a drawn match', () {
      final feedback = PredictionFeedback.evaluate(
        predictedHome: 1,
        predictedAway: 2,
        actualHome: 1,
        actualAway: 1,
        matchFinished: true,
      );

      expect(feedback.type, PredictionFeedbackType.goalsOnly);
      expect(feedback.homeScoreCorrect, isTrue);
      expect(feedback.awayScoreCorrect, isFalse);
      expect(feedback.pointsAwarded, 2);
    });

    test('marks a wrong outcome and a mismatched knockout fixture', () {
      final missed = PredictionFeedback.evaluate(
        predictedHome: 0,
        predictedAway: 2,
        actualHome: 2,
        actualAway: 1,
        matchFinished: true,
      );
      final fixtureMismatch = PredictionFeedback.evaluate(
        predictedHome: 2,
        predictedAway: 1,
        actualHome: 2,
        actualAway: 1,
        matchFinished: true,
        fixtureMatches: false,
      );

      expect(missed.type, PredictionFeedbackType.missed);
      expect(missed.pointsAwarded, 0);
      expect(fixtureMismatch.type, PredictionFeedbackType.fixtureMismatch);
      expect(fixtureMismatch.homeScoreCorrect, isNull);
      expect(fixtureMismatch.awayScoreCorrect, isNull);
      expect(fixtureMismatch.pointsAwarded, isNull);
    });
  });
}
