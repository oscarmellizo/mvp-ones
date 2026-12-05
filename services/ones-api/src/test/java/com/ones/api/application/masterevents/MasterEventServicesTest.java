package com.ones.api.application.masterevents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.domain.events.Event;

class MasterEventServicesTest {

    @Test
    void configurationUsesExactDecimalAndOptimisticRevision() {
        InMemoryEventsRepository repository = new InMemoryEventsRepository();
        Event master = event("master-1", "ones-admin", Event.MasterEventType.RACE, null, 1L,
                false, null, null, null, null);
        repository.save(master);
        Clock clock = Clock.fixed(Instant.parse("2026-05-03T00:00:00Z"), ZoneOffset.UTC);

        Event updated = new MasterEventConfigurationService(repository, clock)
                .update("master-1", true, "Kit oficial", "25000.125", "COP", 1, 5000);

        assertTrue(updated.isMasterPublished());
        assertEquals(2L, updated.getMasterRevision());
        assertEquals(null, updated.getSalesCloseAt());
        assertEquals("25000.125", updated.getPackagePrice());
        assertEquals("COP", updated.getPackageCurrency());
        assertEquals(1, updated.getBibNumberMin());
        assertEquals(5000, updated.getBibNumberMax());
        assertTrue(repository.updateWasConditional);
    }

    @Test
    void allowsPublicationAfterTheRaceWithoutAnAutomaticSalesClose() {
        InMemoryEventsRepository repository = new InMemoryEventsRepository();
        Event master = event("master-2", "ones-admin", Event.MasterEventType.RACE, null, 1L,
                false, null, null, null, null);
        repository.save(master);
        Clock clock = Clock.fixed(Instant.parse("2026-08-01T00:00:00Z"), ZoneOffset.UTC);

        Event published = new MasterEventConfigurationService(repository, clock)
                .update("master-2", true, "Paquete", "100", "COP", 1, 1000);
        assertTrue(published.isMasterPublished());
        assertEquals(null, published.getSalesCloseAt());
    }

    @Test
    void rejectsInvalidBibRangeBeforePersistingConfiguration() {
        InMemoryEventsRepository repository = new InMemoryEventsRepository();
        repository.save(event("master-range", "ones-admin", Event.MasterEventType.RACE, null, 1L,
                false, null, null, null, null));
        Clock clock = Clock.fixed(Instant.parse("2026-05-03T00:00:00Z"), ZoneOffset.UTC);

        assertThrows(MasterEventValidationException.class, () ->
                new MasterEventConfigurationService(repository, clock)
                        .update("master-range", true, "Kit", "100", "COP", 500, 499));
        assertFalse(repository.findById("master-range").orElseThrow().isMasterPublished());
    }

    @Test
    void cloneIsPrivateAndIdempotentForSameOwnerAndKey() {
        InMemoryEventsRepository repository = new InMemoryEventsRepository();
        Event master = event("master-3", "ones-admin", Event.MasterEventType.RACE, null, 4L,
                true, Instant.parse("2026-07-01T00:00:00Z"), "Paquete", "100", "COP");
        repository.save(master);
        Clock clock = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC);
        CloneMasterEventService service = new CloneMasterEventService(repository, clock);

        Event first = service.createClone("participant-1", "master-3", "stable-key-123");
        Event retry = service.createClone("participant-1", "master-3", "stable-key-123");

        assertEquals(first.getEventId(), retry.getEventId());
        assertEquals(Event.Mode.CLONE, first.getMode());
        assertEquals("master-3", first.getMasterEventId());
        assertEquals(4L, first.getMasterRevision());
        assertEquals("participant-1", first.getOwnerId());
        assertTrue(first.getFrameIds().isEmpty());
        assertEquals(1, repository.events.values().stream().filter(e -> e.getMode() == Event.Mode.CLONE).count());
    }

    @Test
    void allowsCloneAfterTheRaceWhileStillPublished() {
        InMemoryEventsRepository repository = new InMemoryEventsRepository();
        repository.save(event("master-4", "ones-admin", Event.MasterEventType.RACE, null, 1L,
                true, null, "Paquete", "100", "COP"));
        Clock clock = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC);

        Event clone = new CloneMasterEventService(repository, clock)
                .createClone("participant-1", "master-4", "stable-key-456");
        assertEquals(Event.Mode.CLONE, clone.getMode());
    }

    private static Event event(
            String id,
            String owner,
            Event.MasterEventType type,
            String masterEventId,
            Long revision,
            boolean published,
            Instant salesCloseAt,
            String packageName,
            String packagePrice,
            String packageCurrency
    ) {
        return new Event(id, owner, Instant.parse("2026-01-01T00:00:00Z"),
                "Carrera", "Carrera atlética", "Bogotá",
                Instant.parse("2026-05-01T00:00:00Z"), Instant.parse("2026-05-02T00:00:00Z"),
                "covers/master.jpg", false, false, List.of("private-frame"), id + "-code",
                type, masterEventId, revision, published, salesCloseAt,
                packageName, packagePrice, packageCurrency);
    }

    private static final class InMemoryEventsRepository implements EventsRepository {
        private final Map<String, Event> events = new HashMap<>();
        private boolean updateWasConditional;

        @Override
        public Event save(Event event) {
            events.put(event.getEventId(), event);
            return event;
        }

        @Override
        public boolean createIfAbsent(Event event) {
            if (events.containsKey(event.getEventId())) return false;
            events.put(event.getEventId(), event);
            return true;
        }

        @Override
        public boolean updateMasterConfiguration(Event event, long expectedRevision) {
            Event existing = events.get(event.getEventId());
            updateWasConditional = existing != null && existing.getMasterRevision() == expectedRevision;
            if (!updateWasConditional) return false;
            events.put(event.getEventId(), event);
            return true;
        }

        @Override
        public Optional<Event> findById(String eventId) {
            return Optional.ofNullable(events.get(eventId));
        }

        @Override
        public Optional<Event> findByEventCode(String eventCode) {
            return events.values().stream().filter(e -> eventCode.equals(e.getEventCode())).findFirst();
        }

        @Override
        public List<Event> findByIds(List<String> eventIds) {
            return eventIds.stream().map(events::get).filter(java.util.Objects::nonNull).toList();
        }

        @Override
        public List<Event> listByOwnerId(String ownerId, int limit) {
            return events.values().stream().filter(e -> ownerId.equals(e.getOwnerId())).limit(limit).toList();
        }

        @Override
        public long countByOwnerId(String ownerId) {
            return events.values().stream().filter(e -> ownerId.equals(e.getOwnerId())).count();
        }

        @Override
        public void deleteById(String eventId) {
            events.remove(eventId);
        }
    }
}
