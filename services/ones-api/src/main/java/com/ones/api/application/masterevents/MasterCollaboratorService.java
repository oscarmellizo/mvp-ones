package com.ones.api.application.masterevents;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.invitations.Invitation;
import com.ones.api.domain.users.User;

@Service
public class MasterCollaboratorService {

    private static final Logger log = LoggerFactory.getLogger(MasterCollaboratorService.class);
    private final EventsRepository eventsRepository;
    private final UsersRepository usersRepository;
    private final MasterCollaboratorsRepository collaboratorsRepository;
    private final InvitationsRepository invitationsRepository;
    private final Clock clock;

    public MasterCollaboratorService(
            EventsRepository eventsRepository,
            UsersRepository usersRepository,
            MasterCollaboratorsRepository collaboratorsRepository,
            InvitationsRepository invitationsRepository,
            Clock clock
    ) {
        this.eventsRepository = eventsRepository;
        this.usersRepository = usersRepository;
        this.collaboratorsRepository = collaboratorsRepository;
        this.invitationsRepository = invitationsRepository;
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
        return assignPhotographer(master, target, actorId, actorEmail);
    }

    public Photographer assignPhotographerByEmail(
            String actorId,
            String actorEmail,
            String eventId,
            String targetEmail
    ) {
        Event master = requireMaster(eventId);
        String normalizedEmail = requireEmail(targetEmail);
        User target = usersRepository.findByEmailIndexed(normalizedEmail)
                .orElseThrow(() -> new MasterEventValidationException("No Ones user exists with that email"));
        MasterCollaboratorsRepository.Collaborator assigned =
                assignPhotographer(master, target, actorId, actorEmail);
        return photographer(assigned, target);
    }

    public List<Photographer> listPhotographers(String eventId, int limit) {
        Event master = requireMaster(eventId);
        List<MasterCollaboratorsRepository.Collaborator> collaborators =
                collaboratorsRepository.listByMasterEventId(master.getEventId(), limit);
        Set<String> userIds = collaborators.stream()
                .map(MasterCollaboratorsRepository.Collaborator::userId)
                .collect(Collectors.toSet());
        Map<String, User> usersById = usersRepository.findByIds(userIds).stream()
                .collect(Collectors.toMap(User::getUserId, user -> user, (first, ignored) -> first));

        return collaborators.stream()
                .map(collaborator -> photographer(collaborator, usersById.get(collaborator.userId())))
                .toList();
    }

    private MasterCollaboratorsRepository.Collaborator assignPhotographer(
            Event master,
            User target,
            String actorId,
            String actorEmail
    ) {
        if (target.getStatus() != null && !User.STATUS_ACTIVE.equalsIgnoreCase(target.getStatus())) {
            throw new MasterEventValidationException("Target user is not active");
        }
        var assignedAt = clock.instant();
        String targetEmail = requireEmail(target.getEmail());
        Invitation guestMembership = acceptedGuestMembership(master, target, targetEmail, assignedAt);
        MasterAuditEntry audit = collaboratorAudit(
                master.getEventId(), target.getUserId(), actorId, actorEmail, "MASTER_PHOTOGRAPHER_ASSIGNED",
                null, "PHOTOGRAPHER", assignedAt);
        collaboratorsRepository.assignPhotographer(
                master.getEventId(), target.getUserId(), assignedAt, audit, guestMembership);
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
        String guestEmail = usersRepository.findById(normalizedUserId)
                .map(User::getEmail)
                .filter(email -> email != null && !email.isBlank())
                .map(MasterCollaboratorService::normalizeEmail)
                .orElse(null);
        MasterAuditEntry audit = collaboratorAudit(
                master.getEventId(), normalizedUserId, actorId, actorEmail, "MASTER_PHOTOGRAPHER_REVOKED",
                "PHOTOGRAPHER", null, now);
        collaboratorsRepository.revoke(master.getEventId(), normalizedUserId, audit, guestEmail);
        log.info("Master collaborator revoked actorId={} masterEventId={} targetUserId={}",
                actorId, master.getEventId(), normalizedUserId);
    }

    private Invitation acceptedGuestMembership(Event master, User target, String email, Instant assignedAt) {
        Invitation existing = invitationsRepository
                .findByInviteeEmailAndEventId(email, master.getEventId())
                .orElse(null);
        Instant createdAt = existing == null ? assignedAt : existing.getCreatedAt();
        return new Invitation(
                master.getEventId(),
                email,
                target.getUserId(),
                master.getOwnerId(),
                Invitation.Status.accepted,
                createdAt,
                assignedAt,
                master.getTitle(),
                master.getLocation(),
                master.getStartAt(),
                master.getEndAt()
        );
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

    private static String requireEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new MasterEventValidationException("Photographer email is required");
        }
        String normalized = normalizeEmail(email);
        if (normalized.length() > 254 || !normalized.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new MasterEventValidationException("Photographer email is invalid");
        }
        return normalized;
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static Photographer photographer(
            MasterCollaboratorsRepository.Collaborator collaborator,
            User user
    ) {
        return new Photographer(
                collaborator.eventId(),
                collaborator.userId(),
                collaborator.role(),
                collaborator.assignedAt(),
                user != null ? user.getEmail() : null,
                user != null ? user.getPreferredName() : null
        );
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

    public record Photographer(
            String eventId,
            String userId,
            String role,
            Instant assignedAt,
            String email,
            String displayName
    ) {
    }
}
