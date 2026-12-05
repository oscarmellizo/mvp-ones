package com.ones.api.domain.masterevents;

import java.time.Instant;
import java.util.Objects;

public record MasterAuditEntry(
        String auditId,
        String masterEventId,
        String cloneEventId,
        String requestId,
        String actorId,
        String actorEmail,
        String entityType,
        String entityId,
        String action,
        String previousState,
        String newState,
        String bibNumber,
        String result,
        Instant occurredAt,
        String photoId
) {

    public MasterAuditEntry(
            String auditId,
            String masterEventId,
            String cloneEventId,
            String requestId,
            String actorId,
            String actorEmail,
            String entityType,
            String entityId,
            String action,
            String previousState,
            String newState,
            String bibNumber,
            String result,
            Instant occurredAt
    ) {
        this(auditId, masterEventId, cloneEventId, requestId, actorId, actorEmail,
                entityType, entityId, action, previousState, newState, bibNumber, result, occurredAt, null);
    }

    public MasterAuditEntry {
        Objects.requireNonNull(auditId);
        Objects.requireNonNull(masterEventId);
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(entityType);
        Objects.requireNonNull(entityId);
        Objects.requireNonNull(action);
        Objects.requireNonNull(result);
        Objects.requireNonNull(occurredAt);
    }
}
