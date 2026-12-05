package com.ones.api.adapters.outbound.dynamodb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ones.api.domain.events.Event;

class DynamoDbEventsRepositoryTest {

    @Test
    void preservesEventCodeWhenMappingToAndFromDynamoDb() {
        Event original = new Event(
                "event-123",
                "owner-1",
                Instant.parse("2025-01-01T00:00:00Z"),
                "Birthday",
                "celebration",
                "San Jose",
                Instant.parse("2025-01-02T18:00:00Z"),
                Instant.parse("2025-01-02T22:00:00Z"),
                null,
                true,
                true,
                List.of("frame-1"),
                "123456");

        DynamoEventItem item = DynamoDbEventsRepository.toItem(original);
        Event restored = DynamoDbEventsRepository.toDomain(item);

        assertEquals("123456", item.getEventCode());
        assertEquals("123456", restored.getEventCode());
    }

    @Test
    void roundTripsMasterAndCloneRelationshipFields() {
        Event original = new Event(
                "clone-123", "owner-1", Instant.parse("2025-01-01T00:00:00Z"),
                "Race", "race", "Bogotá", Instant.parse("2025-02-01T12:00:00Z"),
                Instant.parse("2025-02-01T18:00:00Z"), null, false, true, List.of(),
                "123457", null, "master-123", 4L);

        Event restored = DynamoDbEventsRepository.toDomain(DynamoDbEventsRepository.toItem(original));

        assertEquals(Event.Mode.CLONE, restored.getMode());
        assertEquals("master-123", restored.getMasterEventId());
        assertEquals(4L, restored.getMasterRevision());
    }

    @Test
    void masterPublicationAndPackageFieldsSurvivePersistenceMapping() {
        Event master = new Event(
                "master-race-1", "admin-1", Instant.parse("2026-01-01T00:00:00Z"),
                "City Race", "Official race", "Bogotá",
                Instant.parse("2026-05-01T00:00:00Z"), Instant.parse("2026-05-02T00:00:00Z"),
                null, false, false, List.of(), "234567",
                Event.MasterEventType.RACE, null, 2L, true,
                null, "Race Pack", "25000.125", "COP", 101, 8500);

        DynamoEventItem item = DynamoDbEventsRepository.toItem(master);
        Event restored = DynamoDbEventsRepository.toDomain(item);

        assertEquals(Event.Mode.MASTER, restored.getMode());
        assertEquals(2L, restored.getMasterRevision());
        assertEquals("Race Pack", restored.getPackageName());
        assertTrue(restored.isMasterPublished());
        assertEquals("25000.125", restored.getPackagePrice());
        assertEquals("COP", restored.getPackageCurrency());
        assertEquals(master.getSalesCloseAt(), restored.getSalesCloseAt());
        assertEquals(101, restored.getBibNumberMin());
        assertEquals(8500, restored.getBibNumberMax());
    }
}
