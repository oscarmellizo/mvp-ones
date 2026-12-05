package com.ones.api.application.masterevents;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.users.User;

@Service
public class MasterCollaboratorService {

    private static final Logger log = LoggerFactory.getLogger(MasterCollaboratorService.class);
    private final EventsRepository eventsRepository;
    private final UsersRepository usersRepository;
    private final MasterCollaboratorsRepository collaboratorsRepository;
    private final Clock clock;

    public MasterCollaboratorService(
            EventsRepository eventsRepository,
            UsersRepository usersRepository,
            MasterCollaboratorsRepository collaboratorsRepository,
            Clock clock
    ) {
        this.eventsRepository = eventsRepository;
        this.usersRepository = usersRepository;
        this.collaboratorsRepository = collaboratorsRepository;
        this.clock = clock;
    }

    public MasterCollaboratorsRepository.Collaborator assignPhotographer(
            String actorId,
            String eventId,
            String targetUserId
    ) {
        return assignPhotographer(actorId, null, eventId, targetUserId);
    }

    public MasterCollaboratorsRepository.Collaborator assignPhotographer(
            String actorId,
            String actorEmail,
            String eventId,
            String targetUserId
    ) {
        Event master = requireMaster(eventId);
        String normalizedUserId = requireUserId(targetUserId);
        User target = usersRepository.findById(normalizedUserId)
                .orElseThrow(() -> new MasterEventValidationException("Target user does not exist"));
        if (target.getStatus() != null && !User.STATUS_ACTIVE.equals(target.getStatus())) {
            throw new MasterEventValidationException("Target user is not active");
        }
        var assignedAt = clock.instant();
        MasterAuditEntry audit = collaboratorAudit(
                master.getEventId(), target.getUserId(), actorId, actorEmail, "MASTER_PHOTOGRAPHER_ASSIGNED",
                null, "PHOTOGRAPHER", assignedAt);
        collaboratorsRepository.assignPhotographer(master.getEventId(), target.getUserId(), assignedAt, audit);
        log.info("Master collaborator assigned actorId={} masterEventId={} targetUserId={} role=PHOTOGRAPHER",
                actorId, master.getEventId(), target.getUserId());
        return new MasterCollaboratorsRepository.Collaborator(
                master.getEventId(), target.getUserId(), "PHOTOGRAPHER", assignedAt);
    }

    public void revokePhotographer(String actorId, String eventId, String targetUserId) {
        revokePhotographer(actorId, null, eventId, targetUserId);
    }

    public void revokePhotographer(String actorId, String actorEmail, String eventId, String targetUserId) {
        Event master = requireMaster(eventId);
        String normalizedUserId = requireUserId(targetUserId);
        Instant now = clock.instant();
        MasterAuditEntry audit = collaboratorAudit(
                master.getEventId(), normalizedUserId, actorId, actorEmail, "MASTER_PHOTOGRAPHER_REVOKED",
                "PHOTOGRAPHER", null, now);
        collaboratorsRepository.revoke(master.getEventId(), normalizedUserId, audit);
        log.info("Master collaborator revoked actorId={} masterEventId={} targetUserId={}",
                actorId, master.getEventId(), normalizedUserId);
    }

    public List<MasterCollaboratorsRepository.Collaborator> list(String eventId, int limit) {
        Event master = requireMaster(eventId);
        return collaboratorsRepository.listByMasterEventId(master.getEventId(), limit);
    }

    private Event requireMaster(String eventId) {
        Event event = eventsRepository.findById(eventId)
                .orElseThrow(() -> new MasterEventNotFoundException(eventId));
        if (event.getMode() != Event.Mode.MASTER) {
            throw new MasterEventValidationException("Event is not a Master Event");
        }
        return event;
    }

    private static String requireUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new MasterEventValidationException("Target user ID is required");
        }
        return userId.trim();
    }

    private static MasterAuditEntry collaboratorAudit(
            String masterEventId,
            String targetUserId,
            String actorId,
            String actorEmail,
            String action,
            String previousState,
            String newState,
            Instant now
    ) {
        String auditId = java.util.UUID.nameUUIDFromBytes(
                (masterEventId + "\n" + targetUserId + "\n" + action + "\n" + now)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return new MasterAuditEntry(
                auditId, masterEventId, null, null, actorId, actorEmail,
                "COLLABORATOR", targetUserId, action, previousState, newState, null, "SUCCESS", now);
    }
}
