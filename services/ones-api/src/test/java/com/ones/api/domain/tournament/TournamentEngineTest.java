package com.ones.api.domain.tournament;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ones.api.domain.tournament.TournamentModels.Match;
import com.ones.api.domain.tournament.TournamentModels.MatchPhase;
import com.ones.api.domain.tournament.TournamentModels.MatchScore;
import com.ones.api.domain.tournament.TournamentModels.MatchStatus;
import com.ones.api.domain.tournament.TournamentModels.PredictionPeriod;
import com.ones.api.domain.tournament.TournamentModels.Team;
import com.ones.api.domain.tournament.TournamentModels.TournamentState;
import com.ones.api.domain.tournament.TournamentModels.UserPrediction;

class TournamentEngineTest {

    private final List<Team> teams = List.of(
            new Team("a", "A", List.of()),
            new Team("b", "B", List.of()),
            new Team("c", "C", List.of()),
            new Team("d", "D", List.of()));

    @Test
    void projectedStandingsAutomaticallyAssignFinalAndThirdPlaceSlots() {
        TournamentState state = initialState(TournamentEngine.createRoundRobinMatches(teams));
        Map<String, MatchScore> forecasts = Map.of(
                "rr-1", new MatchScore(2, 0),
                "rr-2", new MatchScore(2, 0),
                "rr-3", new MatchScore(2, 0),
                "rr-4", new MatchScore(1, 0),
                "rr-5", new MatchScore(1, 0),
                "rr-6", new MatchScore(1, 0));

        var projection = TournamentEngine.projectedStandings(state, forecasts);

        assertTrue(projection.complete());
        assertEquals(List.of("a", "b", "c", "d"),
                projection.standings().stream().map(row -> row.teamId()).toList());
        assertEquals("a", projection.finalHomeTeamId());
        assertEquals("b", projection.finalAwayTeamId());
        assertEquals("c", projection.thirdHomeTeamId());
        assertEquals("d", projection.thirdAwayTeamId());
    }

    @Test
    void matchScoringUsesExclusiveTenFiveThreeTwoZeroTiers() {
        assertEquals(10, TournamentEngine.scoreMatch(new MatchScore(3, 1), 3, 1));
        assertEquals(5, TournamentEngine.scoreMatch(new MatchScore(3, 0), 3, 1));
        assertEquals(5, TournamentEngine.scoreMatch(new MatchScore(2, 1), 3, 1));
        assertEquals(3, TournamentEngine.scoreMatch(new MatchScore(4, 2), 3, 1));
        assertEquals(2, TournamentEngine.scoreMatch(new MatchScore(3, 4), 3, 1));
        assertEquals(2, TournamentEngine.scoreMatch(new MatchScore(0, 1), 3, 1));
        assertEquals(0, TournamentEngine.scoreMatch(new MatchScore(0, 2), 3, 1));
        assertEquals(5, TournamentEngine.scoreMatch(new MatchScore(3, 2), 3, 1));
        assertEquals(10, TournamentEngine.scoreMatch(new MatchScore(2, 2), 2, 2));
        assertEquals(2, TournamentEngine.scoreMatch(new MatchScore(2, 1), 2, 2));
        assertEquals(0, TournamentEngine.scoreMatch(new MatchScore(1, 1), 2, 2));
        assertEquals(0, TournamentEngine.scoreMatch(new MatchScore(null, 1), 2, 1));
    }

    @Test
    void scorePredictionAggregatesEachScoringTierOnce() {
        List<Match> finished = TournamentEngine.createRoundRobinMatches(teams).stream()
                .limit(5)
                .map(match -> new Match(
                        match.id(), match.phase(), match.homeTeamId(), match.awayTeamId(),
                        match.scheduledAt(), MatchStatus.FINISHED, 3, 1, null))
                .toList();
        TournamentState state = initialState(finished);
        Map<String, MatchScore> forecasts = Map.of(
                "rr-1", new MatchScore(3, 1),
                "rr-2", new MatchScore(3, 0),
                "rr-3", new MatchScore(4, 2),
                "rr-4", new MatchScore(3, 4),
                "rr-5", new MatchScore(0, 2));
        UserPrediction prediction = new UserPrediction(
                "event", "user", "User", forecasts, null, null,
                0, 0, 0, 0, 0, 1, 1, Instant.EPOCH);

        UserPrediction scored = TournamentEngine.scorePrediction(state, prediction, state.version());

        assertEquals(20, scored.points());
        assertEquals(1, scored.exactCount());
        assertEquals(1, scored.fivePointCount());
        assertEquals(1, scored.threePointCount());
        assertEquals(1, scored.twoPointCount());
    }

    @Test
    void leaderboardUsesTheConfirmedSecondaryOrderAndSharesFullTies() {
        List<UserPrediction> predictions = List.of(
                prediction("exact", 10, 1, 0, 0, 0),
                prediction("two-fives", 10, 0, 2, 0, 0),
                prediction("five-three-two", 10, 0, 1, 1, 1),
                prediction("three-hits", 6, 0, 0, 2, 0),
                prediction("same-three-hits", 6, 0, 0, 2, 0),
                prediction("two-hits", 6, 0, 0, 0, 3));

        var leaderboard = TournamentEngine.leaderboard(predictions);

        assertEquals(List.of("exact", "two-fives", "five-three-two",
                        "same-three-hits", "three-hits", "two-hits"),
                leaderboard.stream().map(row -> row.userId()).toList());
        assertEquals(4, leaderboard.get(3).place());
        assertEquals(4, leaderboard.get(4).place());
        assertEquals(6, leaderboard.get(5).place());
    }

    @Test
    void actualKnockoutSlotsRequireAllSixFinishedGroupMatches() {
        List<Match> group = TournamentEngine.createRoundRobinMatches(teams).stream()
                .map(match -> new Match(
                        match.id(), match.phase(), match.homeTeamId(), match.awayTeamId(),
                        null, MatchStatus.FINISHED, 1, 0, null))
                .toList();
        TournamentState state = initialState(group);

        List<Match> assigned = TournamentEngine.assignKnockoutTeams(state);
        Match finalMatch = assigned.stream().filter(m -> m.phase() == MatchPhase.FINAL).findFirst().orElseThrow();
        Match thirdPlace = assigned.stream().filter(m -> m.phase() == MatchPhase.THIRD_PLACE)
                .findFirst().orElseThrow();

        assertEquals(12, TournamentEngine.actualStandings(state).stream()
                .mapToInt(row -> row.played()).sum());
        assertEquals("a", finalMatch.homeTeamId());
        assertEquals("b", finalMatch.awayTeamId());
        assertEquals("c", thirdPlace.homeTeamId());
        assertEquals("d", thirdPlace.awayTeamId());
    }

    private static TournamentState initialState(List<Match> groupMatches) {
        List<Match> matches = new ArrayList<>(groupMatches);
        matches.add(new Match(
                "final", MatchPhase.FINAL, null, null, null, MatchStatus.PENDING, null, null, null));
        matches.add(new Match(
                "third-place", MatchPhase.THIRD_PLACE, null, null, null, MatchStatus.PENDING, null, null, null));
        return new TournamentState(
                "event", "owner", "Torneo", List.of(
                        new Team("a", "A", List.of()),
                        new Team("b", "B", List.of()),
                        new Team("c", "C", List.of()),
                        new Team("d", "D", List.of())),
                matches, List.of(), List.of(), List.of(),
                PredictionPeriod.notStarted(), PredictionPeriod.notStarted(),
                true, 1, Instant.EPOCH);
    }

    private static UserPrediction prediction(
            String userId,
            int points,
            int exact,
            int fives,
            int threes,
            int twos
    ) {
        return new UserPrediction(
                "event", userId, userId, Map.of(), null, null,
                points, exact, fives, threes, twos, 1, 1, Instant.EPOCH);
    }
}
