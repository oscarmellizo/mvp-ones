package com.ones.api.application.events.ports;

import java.util.List;
import java.util.Optional;

import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;

public interface EventsRepository {

    Event save(Event event);

    default boolean createIfAbsent(Event event) {
        if (findById(event.getEventId()).isPresent()) return false;
        save(event);
        return true;
    }

    Optional<Event> findById(String eventId);

    Optional<Event> findByEventCode(String eventCode);

    List<Event> findByIds(List<String> eventIds);

    List<Event> listByOwnerId(String ownerId, int limit);

    long countByOwnerId(String ownerId);

    void deleteById(String eventId);

    default boolean updateMasterConfiguration(Event event, long expectedRevision) {
        save(event);
        return true;
    }

    default boolean updateMasterConfiguration(
            Event event,
            long expectedRevision,
            MasterAuditEntry auditEntry
    ) {
        return updateMasterConfiguration(event, expectedRevision);
    }

}
