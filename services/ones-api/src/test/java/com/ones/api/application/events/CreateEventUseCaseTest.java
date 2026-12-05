package com.ones.api.application.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.ones.api.application.complements.EventComplementsService;
import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.domain.events.Event;

class CreateEventUseCaseTest {

    @Test
    void createsEventWithOwnerAndTitle() {
        EventsRepository repo = new InMemoryEventsRepository();
        Clock clock = Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneOffset.UTC);
        CreateEventUseCase useCase = new CreateEventUseCase(repo, null, null, clock, null, null, null, null);
        Instant startAt = Instant.parse("2025-01-01T18:00:00Z");
        Instant endAt = Instant.parse("2025-01-01T22:00:00Z");
        Event created = useCase.execute(
                "user-123", "Hello", "birthday", "San Jose, CR", startAt, endAt,
                null, List.of(), true, List.of(), false, false);

        assertNotNull(created.getEventId());
        assertNotNull(created.getEventCode());
        assertTrue(created.getEventCode().matches("\\d{6}"));
        assertEquals("user-123", created.getOwnerId());
        assertEquals("Hello", created.getTitle());
        assertEquals(Instant.parse("2025-01-01T00:00:00Z"), created.getCreatedAt());
        assertEquals("birthday", created.getObjective());
        assertEquals("San Jose, CR", created.getLocation());
        assertEquals(startAt, created.getStartAt());
        assertEquals(endAt, created.getEndAt());
        assertEquals(null, created.getCoverKey());
    }

    @Test
    void initializesTournamentAsPartOfEventCreationWhenRequested() {
        EventsRepository repo = new InMemoryEventsRepository();
        EventComplementsService complements = mock(EventComplementsService.class);
        Clock clock = Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneOffset.UTC);
        CreateEventUseCase useCase =
                new CreateEventUseCase(repo, null, null, clock, null, null, null, complements);

        Event created = useCase.execute(
                "user-123", "Hello", "birthday", "San Jose, CR",
                Instant.parse("2025-01-01T18:00:00Z"),
                Instant.parse("2025-01-01T22:00:00Z"),
                null, List.of(), true, List.of(), true, false);

        verify(complements).setEnabled(created.getEventId(), "user-123", "tournament", true);
    }

    @Test
    void createsMasterEventWithRaceType() {
        EventsRepository repo = new InMemoryEventsRepository();
        Clock clock = Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneOffset.UTC);
        CreateEventUseCase useCase = new CreateEventUseCase(repo, null, null, clock, null, null, null, null);

        Event created = useCase.execute(
                "admin-1", "Carrera", "Carrera atlética", "Bogotá",
                Instant.parse("2025-02-01T12:00:00Z"),
                Instant.parse("2025-02-01T18:00:00Z"),
                null, List.of(), false, List.of(), false, false, Event.MasterEventType.RACE);

        assertEquals(Event.Mode.MASTER, created.getMode());
        assertEquals(Event.MasterEventType.RACE, created.getMasterType());
        assertEquals(1L, created.getMasterRevision());
    }

    private static class InMemoryEventsRepository implements EventsRepository {
        private Event last;

        @Override
        public Event save(Event event) {
            this.last = event;
            return event;
        }

        @Override
        public Optional<Event> findById(String eventId) {
            return Optional.ofNullable(last).filter(e -> e.getEventId().equals(eventId));
        }

        @Override
        public Optional<Event> findByEventCode(String eventCode) {
            return Optional.empty();
        }

        @Override
        public List<Event> findByIds(List<String> eventIds) {
            if (eventIds == null || eventIds.isEmpty() || last == null) {
                return List.of();
            }
            return eventIds.stream().anyMatch(id -> id != null && id.equals(last.getEventId())) ? List.of(last) : List.of();
        }

        @Override
        public java.util.List<Event> listByOwnerId(String ownerId, int limit) {
            return last != null && last.getOwnerId().equals(ownerId) ? java.util.List.of(last) : java.util.List.of();
        }

        @Override
        public long countByOwnerId(String ownerId) {
            return last != null && last.getOwnerId().equals(ownerId) ? 1 : 0;
        }

        @Override
        public void deleteById(String eventId) {
            if (last != null && last.getEventId().equals(eventId)) last = null;
        }
    }

}
