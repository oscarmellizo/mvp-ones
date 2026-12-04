package com.ones.api.application.tournament;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.ones.api.adapters.outbound.dynamodb.DynamoDbTournamentRepository;
import com.ones.api.application.tournament.ports.TournamentScoringQueue;
import com.ones.api.domain.tournament.TournamentModels.Match;
import com.ones.api.domain.tournament.TournamentModels.MatchPhase;
import com.ones.api.domain.tournament.TournamentModels.MatchStatus;
import com.ones.api.domain.tournament.TournamentModels.PredictionPeriod;
import com.ones.api.domain.tournament.TournamentModels.PredictionStatus;
import com.ones.api.domain.tournament.TournamentModels.TournamentState;

class TournamentServiceMatchControlTest {

    private static final String EVENT_ID = "event-1";
    private static final String OWNER_ID = "owner-1";
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void rejectsActualResultsWhileEitherPredictionPeriodIsOpen() {
        DynamoDbTournamentRepository repository = mock(DynamoDbTournamentRepository.class);
        TournamentScoringQueue queue = mock(TournamentScoringQueue.class);
        TournamentService service = service(repository, queue);
        TournamentState state = state(
                List.of(match("rr-1", MatchPhase.ROUND_ROBIN, "team-1", "team-2",
                        MatchStatus.IN_PROGRESS, null, null, null)),
                period(PredictionStatus.CLOSED),
                period(PredictionStatus.OPEN));
        when(repository.findState(EVENT_ID)).thenReturn(Optional.of(state));

        TournamentConflictException error = assertThrows(
                TournamentConflictException.class,
                () -> service.finishMatch(EVENT_ID, OWNER_ID, "rr-1", 2, 1, null));

        assertTrue(error.getMessage().contains("Close prediction periods"));
        verify(repository, never()).saveState(any(TournamentState.class), anyLong());
        verify(queue, never()).enqueue(EVENT_ID);
    }

    @Test
    void resetClearsScoreAndQueuesDistributedRecalculation() {
        DynamoDbTournamentRepository repository = mock(DynamoDbTournamentRepository.class);
        TournamentScoringQueue queue = mock(TournamentScoringQueue.class);
        TournamentService service = service(repository, queue);
        Match finalMatch = match(
                "final", MatchPhase.FINAL, "team-1", "team-2",
                MatchStatus.FINISHED, 2, 1, null);
        TournamentState state = state(List.of(finalMatch), period(PredictionStatus.CLOSED),
                period(PredictionStatus.CLOSED));
        when(repository.findState(EVENT_ID)).thenReturn(Optional.of(state));
        when(repository.saveState(any(TournamentState.class), eq(state.version()))).thenReturn(true);

        TournamentState result = service.resetMatch(EVENT_ID, OWNER_ID, "final", false);

        Match reset = findMatch(result, "final");
        assertEquals(MatchStatus.PENDING, reset.status());
        assertEquals("team-1", reset.homeTeamId());
        assertEquals("team-2", reset.awayTeamId());
        assertNull(reset.homeGoals());
        assertNull(reset.awayGoals());
        assertNull(reset.penaltyWinnerTeamId());
        verify(queue).enqueue(EVENT_ID);
    }

    @Test
    void resettingGroupMatchRequiresConfirmationAndClearsKnockoutFixtures() {
        DynamoDbTournamentRepository repository = mock(DynamoDbTournamentRepository.class);
        TournamentScoringQueue queue = mock(TournamentScoringQueue.class);
        TournamentService service = service(repository, queue);
        TournamentState state = state(
                List.of(
                        match("rr-1", MatchPhase.ROUND_ROBIN, "team-1", "team-2",
                                MatchStatus.FINISHED, 2, 1, null),
                        match("final", MatchPhase.FINAL, "team-1", "team-3",
                                MatchStatus.FINISHED, 1, 0, null),
                        match("third", MatchPhase.THIRD_PLACE, "team-2", "team-4",
                                MatchStatus.IN_PROGRESS, null, null, null)),
                period(PredictionStatus.CLOSED),
                period(PredictionStatus.CLOSED));
        when(repository.findState(EVENT_ID)).thenReturn(Optional.of(state));
        when(repository.saveState(any(TournamentState.class), eq(state.version()))).thenReturn(true);

        assertThrows(
                TournamentConflictException.class,
                () -> service.resetMatch(EVENT_ID, OWNER_ID, "rr-1", false));
        verify(repository, never()).saveState(any(TournamentState.class), anyLong());

        ArgumentCaptor<TournamentState> stateCaptor = ArgumentCaptor.forClass(TournamentState.class);
        TournamentState result = service.resetMatch(EVENT_ID, OWNER_ID, "rr-1", true);
        verify(repository).saveState(stateCaptor.capture(), eq(state.version()));

        assertSame(result, stateCaptor.getValue());
        assertEquals(MatchStatus.PENDING, findMatch(result, "rr-1").status());
        assertNull(findMatch(result, "rr-1").homeGoals());
        for (String id : List.of("final", "third")) {
            Match reset = findMatch(result, id);
            assertEquals(MatchStatus.PENDING, reset.status());
            assertNull(reset.homeTeamId());
            assertNull(reset.awayTeamId());
            assertNull(reset.homeGoals());
            assertNull(reset.awayGoals());
            assertNull(reset.penaltyWinnerTeamId());
        }
        verify(queue).enqueue(EVENT_ID);
    }

    @Test
    void retryingResetOfPendingMatchQueuesScoringWithoutAnotherStateWrite() {
        DynamoDbTournamentRepository repository = mock(DynamoDbTournamentRepository.class);
        TournamentScoringQueue queue = mock(TournamentScoringQueue.class);
        TournamentService service = service(repository, queue);
        TournamentState state = state(
                List.of(match("final", MatchPhase.FINAL, "team-1", "team-2",
                        MatchStatus.PENDING, null, null, null)),
                period(PredictionStatus.CLOSED),
                period(PredictionStatus.CLOSED));
        when(repository.findState(EVENT_ID)).thenReturn(Optional.of(state));

        TournamentState result = service.resetMatch(EVENT_ID, OWNER_ID, "final", false);

        assertSame(state, result);
        verify(repository, never()).saveState(any(TournamentState.class), anyLong());
        verify(queue, times(1)).enqueue(EVENT_ID);
    }

    @Test
    void resetRemainsRestrictedToTournamentManagers() {
        DynamoDbTournamentRepository repository = mock(DynamoDbTournamentRepository.class);
        TournamentScoringQueue queue = mock(TournamentScoringQueue.class);
        TournamentService service = service(repository, queue);
        TournamentState state = state(
                List.of(match("final", MatchPhase.FINAL, "team-1", "team-2",
                        MatchStatus.FINISHED, 1, 0, null)),
                period(PredictionStatus.CLOSED),
                period(PredictionStatus.CLOSED));
        when(repository.findState(EVENT_ID)).thenReturn(Optional.of(state));

        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> service.resetMatch(EVENT_ID, "participant-1", "final", false));

        verify(repository, never()).saveState(any(TournamentState.class), anyLong());
        verify(queue, never()).enqueue(EVENT_ID);
    }

    private static TournamentService service(
            DynamoDbTournamentRepository repository,
            TournamentScoringQueue queue
    ) {
        return new TournamentService(repository, queue, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static TournamentState state(
            List<Match> matches,
            PredictionPeriod groupPeriod,
            PredictionPeriod knockoutPeriod
    ) {
        return new TournamentState(
                EVENT_ID,
                OWNER_ID,
                "Torneo",
                List.of(),
                matches,
                List.of(),
                List.of(),
                List.of(),
                groupPeriod,
                knockoutPeriod,
                true,
                7,
                NOW);
    }

    private static PredictionPeriod period(PredictionStatus status) {
        return new PredictionPeriod(status, NOW, OWNER_ID, null, null);
    }

    private static Match match(
            String id,
            MatchPhase phase,
            String homeTeamId,
            String awayTeamId,
            MatchStatus status,
            Integer homeGoals,
            Integer awayGoals,
            String penaltyWinnerTeamId
    ) {
        return new Match(
                id, phase, homeTeamId, awayTeamId, null, status,
                homeGoals, awayGoals, penaltyWinnerTeamId);
    }

    private static Match findMatch(TournamentState state, String id) {
        return state.matches().stream().filter(match -> match.id().equals(id)).findFirst().orElseThrow();
    }
}
