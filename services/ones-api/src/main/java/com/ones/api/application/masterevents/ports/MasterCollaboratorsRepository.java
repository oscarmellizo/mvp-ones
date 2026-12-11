package com.ones.api.application.masterevents.ports;

import java.time.Instant;
import java.util.List;

import com.ones.api.domain.invitations.Invitation;
import com.ones.api.domain.masterevents.MasterAuditEntry;

public interface MasterCollaboratorsRepository {

    void assignPhotographer(String eventId, String userId, Instant assignedAt);

    default void assignPhotographer(
            String eventId,
            String userId,
            Instant assignedAt,
            MasterAuditEntry auditEntry
    ) {
        assignPhotographer(eventId, userId, assignedAt);
    }

    default void assignPhotographer(
            String eventId,
            String userId,
            Instant assignedAt,
            MasterAuditEntry auditEntry,
            Invitation guestMembership
    ) {
        assignPhotographer(eventId, userId, assignedAt, auditEntry);
    }

    void revoke(String eventId, String userId);

    default void revoke(String eventId, String userId, MasterAuditEntry auditEntry) {
        revoke(eventId, userId);
    }

    default void revoke(
            String eventId,
            String userId,
            MasterAuditEntry auditEntry,
            String guestEmail
    ) {
        revoke(eventId, userId, auditEntry);
    }

    boolean hasPhotographerAccess(String eventId, String userId);

    List<Collaborator> listByMasterEventId(String eventId, int limit);

    List<Collaborator> listByUserId(String userId, int limit);

    record Collaborator(String eventId, String userId, String role, Instant assignedAt) {
    }
}
