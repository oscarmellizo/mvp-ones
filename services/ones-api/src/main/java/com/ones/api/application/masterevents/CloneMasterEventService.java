package com.ones.api.application.masterevents;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.stereotype.Service;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.domain.events.Event;

@Service
public class CloneMasterEventService {

    private final EventsRepository eventsRepository;
    private final Clock clock;

    public CloneMasterEventService(EventsRepository eventsRepository, Clock clock) {
        this.eventsRepository = eventsRepository;
        this.clock = clock;
    }

    public Event createClone(String ownerId, String masterEventId, String idempotencyKey) {
        if (ownerId == null || ownerId.isBlank()) {
            throw new MasterEventValidationException("Authenticated owner is required");
        }
        String key = idempotencyKey == null ? "" : idempotencyKey.trim();
        if (key.length() < 8 || key.length() > 128) {
            throw new MasterEventValidationException("Idempotency-Key must contain 8 to 128 characters");
        }

        Event master = eventsRepository.findById(masterEventId)
                .orElseThrow(() -> new MasterEventNotFoundException(masterEventId));
        if (master.getMode() != Event.Mode.MASTER || !master.isMasterPublished()) {
            throw new MasterEventNotFoundException(masterEventId);
        }
        if (master.getSalesCloseAt() == null || !clock.instant().isBefore(master.getSalesCloseAt())) {
            throw new MasterEventConflictException("The Master Event is no longer available for cloning");
        }

        String cloneId = UUID.nameUUIDFromBytes(
                (ownerId.trim() + "\n" + masterEventId + "\n" + key).getBytes(StandardCharsets.UTF_8)
        ).toString();
        Event existingClone = eventsRepository.findById(cloneId).orElse(null);
        if (existingClone != null) {
            if (existingClone.getOwnerId().equals(ownerId)
                    && masterEventId.equals(existingClone.getMasterEventId())) {
                return existingClone;
            }
            throw new MasterEventConflictException("Idempotency key conflicts with an existing event");
        }

        Event clone = new Event(
                cloneId,
                ownerId.trim(),
                clock.instant(),
                master.getTitle(),
                master.getObjective(),
                master.getLocation(),
                master.getStartAt(),
                master.getEndAt(),
                master.getCoverKey(),
                true,
                true,
                List.of(),
                generateUniqueEventCode(),
                null,
                master.getEventId(),
                master.getMasterRevision(),
                false,
                null,
                null,
                null,
                null
        );
        if (eventsRepository.createIfAbsent(clone)) return clone;
        Event concurrentlyCreated = eventsRepository.findById(cloneId).orElseThrow(
                () -> new MasterEventConflictException("Clone creation is being reconciled; retry with the same key"));
        if (concurrentlyCreated.getOwnerId().equals(ownerId)
                && masterEventId.equals(concurrentlyCreated.getMasterEventId())) {
            return concurrentlyCreated;
        }
        throw new MasterEventConflictException("Idempotency key conflicts with an existing event");
    }

    private String generateUniqueEventCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String code = String.format("%06d", ThreadLocalRandom.current().nextInt(100_000, 1_000_000));
            if (eventsRepository.findByEventCode(code).isEmpty()) return code;
        }
        throw new IllegalStateException("Unable to generate unique event code");
    }
}
