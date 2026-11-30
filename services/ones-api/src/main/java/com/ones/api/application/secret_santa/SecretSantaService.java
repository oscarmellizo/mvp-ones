package com.ones.api.application.secret_santa;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.secret_santa.ports.SecretSantaRepository;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.invitations.Invitation;
import com.ones.api.domain.secret_santa.SecretSantaAssignment;
import com.ones.api.domain.secret_santa.SecretSantaDrawAlgorithm;
import com.ones.api.domain.secret_santa.SecretSantaGame;
import com.ones.api.domain.secret_santa.SecretSantaParticipant;
import com.ones.api.domain.users.User;

@Service
public class SecretSantaService {

    private static final int DRAW_BATCH_SIZE = 200;
    private final SecretSantaRepository repository;
    private final InvitationsRepository invitations;
    private final UsersRepository users;
    private final EventsRepository events;
    private final Clock clock;
    private final SecretSantaEmailService emailService;
    private final SecureRandom secureRandom = new SecureRandom();

    public SecretSantaService(
            SecretSantaRepository repository,
            InvitationsRepository invitations,
            UsersRepository users,
            EventsRepository events,
            Clock clock,
            SecretSantaEmailService emailService
    ) {
        this.repository = repository;
        this.invitations = invitations;
        this.users = users;
        this.events = events;
        this.clock = clock;
        this.emailService = emailService;
    }

    public void initialize(String eventId, String ownerId) {
        if (repository.findGame(eventId).isPresent()) return;
        Event event = events.findById(eventId).orElseThrow(() -> new IllegalArgumentException("Event not found"));
        User owner = users.findById(ownerId).orElse(null);
        String zone = validZone(owner != null ? owner.getTimeZone() : null);
        LocalDate initialDate = zone == null ? null : event.getStartAt().atZone(ZoneId.of(zone)).toLocalDate();
        LocalTime initialTime = zone == null ? null : event.getStartAt().atZone(ZoneId.of(zone)).toLocalTime();
        repository.createGame(new SecretSantaGame(
                eventId, ownerId, SecretSantaGame.Status.OPEN, null, "COP",
                initialDate, initialTime, zone, event.getLocation(),
                null, 0, null, 0, null, null, 1, Instant.now(clock)));
    }

    public SecretSantaGame getGame(String eventId) {
        return repository.findGame(eventId)
                .orElseThrow(() -> new SecretSantaNotFoundException(eventId));
    }

    public List<SecretSantaParticipant> eligibleParticipants(String eventId, String requesterId) {
        SecretSantaGame game = requireOwner(eventId, requesterId);
        return currentMembers(eventId, game.ownerId());
    }

    public SecretSantaGame configure(
            String eventId,
            String requesterId,
            BigDecimal minBudget,
            String currency,
            LocalDate deliveryDate,
            LocalTime deliveryTime,
            String deliveryTimeZone,
            String deliveryLocation
    ) {
        SecretSantaGame current = requireOwner(eventId, requesterId);
        requireOpen(current);
        validateConfiguration(minBudget, currency, deliveryDate, deliveryTime, deliveryTimeZone, deliveryLocation);
        SecretSantaGame next = current.withConfiguration(
                minBudget.stripTrailingZeros(),
                currency.trim().toUpperCase(),
                deliveryDate,
                deliveryTime,
                ZoneId.of(deliveryTimeZone).getId(),
                deliveryLocation.trim(),
                Instant.now(clock));
        saveOrConflict(next, current.version());
        return next;
    }

    public SecretSantaGame saveSelection(String eventId, String requesterId, List<String> userIds) {
        SecretSantaGame current = requireOwner(eventId, requesterId);
        requireOpen(current);
        if (userIds != null && userIds.stream().anyMatch(id -> id == null || id.isBlank())) {
            throw new IllegalArgumentException("Participant IDs must not be blank");
        }
        List<String> ids = userIds == null ? List.of() : userIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(String::trim)
                .toList();
        if (ids.stream().distinct().count() != ids.size()) {
            throw new IllegalArgumentException("Participant IDs must be unique");
        }
        List<SecretSantaParticipant> eligible = currentMembers(eventId, current.ownerId());
        Map<String, SecretSantaParticipant> byId = new HashMap<>();
        eligible.forEach(member -> byId.put(member.userId(), member));
        if (ids.stream().anyMatch(id -> !byId.containsKey(id))) {
            throw new SecretSantaConflictException("Every selected user must be a current event member");
        }
        String generation = UUID.randomUUID().toString();
        Instant now = Instant.now(clock);
        List<SecretSantaParticipant> selected = ids.stream()
                .map(id -> {
                    SecretSantaParticipant p = byId.get(id);
                    return new SecretSantaParticipant(
                            p.userId(), p.displayName(), p.email(), p.role(), p.hasEmail(), now);
                })
                .toList();
        repository.saveSelection(eventId, generation, selected);
        SecretSantaGame next = current.withSelection(generation, selected.size(), now);
        saveOrConflict(next, current.version());
        return next;
    }

    public SecretSantaGame beginDraw(String eventId, String requesterId, String idempotencyKey) {
        SecretSantaGame current = requireOwner(eventId, requesterId);
        String requestedDrawId = drawId(
                eventId,
                idempotencyKey,
                current.status() == SecretSantaGame.Status.DRAWING
                                || current.status() == SecretSantaGame.Status.DRAWN
                        ? current.drawVersion()
                        : current.drawVersion() + 1);
        if ((current.status() == SecretSantaGame.Status.DRAWING
                || current.status() == SecretSantaGame.Status.DRAWN)
                && current.currentDrawId() != null
                && current.currentDrawId().equals(requestedDrawId)) {
            return current;
        }
        requireOpen(current);
        requireConfigured(current);
        if (!emailService.ready()) {
            throw new SecretSantaConflictException("Email delivery must be configured before the draw");
        }
        if (current.selectedCount() < 2) {
            throw new SecretSantaConflictException("At least two selected members are required");
        }
        List<SecretSantaParticipant> selected =
                repository.listSelection(eventId, current.selectionGeneration());
        List<Long> membershipEpochs = repository.membershipEpochs(eventId);
        Map<String, SecretSantaParticipant> currentlyEligible = new HashMap<>();
        currentMembers(eventId, current.ownerId()).forEach(p -> currentlyEligible.put(p.userId(), p));
        if (selected.size() != current.selectedCount()
                || selected.stream().anyMatch(p -> !currentlyEligible.containsKey(p.userId()))) {
            throw new SecretSantaConflictException("The selected membership changed; review the selection");
        }
        if (selected.stream().anyMatch(p -> !isAcceptedMember(eventId, p))) {
            throw new SecretSantaConflictException("A selected member is no longer an accepted event member");
        }
        if (selected.stream().anyMatch(p -> !p.hasEmail())) {
            throw new SecretSantaConflictException("Every selected member must have an email address");
        }

        String drawId = requestedDrawId;
        byte[] seed = new byte[32];
        secureRandom.nextBytes(seed);
        SecretSantaGame next = current.drawing(
                drawId,
                Base64.getEncoder().encodeToString(seed),
                Instant.now(clock));
        if (!repository.beginDrawWithMembershipFence(
                next, current.version(), requesterId, membershipEpochs)) {
            throw new SecretSantaConflictException("The game changed while the draw was starting");
        }
        return next;
    }

    public void processDraw(String eventId, String drawId) {
        SecretSantaGame game = getGame(eventId);
        if (game.status() == SecretSantaGame.Status.DRAWN && drawId.equals(game.currentDrawId())) return;
        if (game.status() != SecretSantaGame.Status.DRAWING || !drawId.equals(game.currentDrawId())) return;

        List<SecretSantaParticipant> participants =
                repository.listSelection(eventId, game.selectionGeneration());
        byte[] seed = Base64.getDecoder().decode(game.drawSeed());
        List<String> ids = participants.stream().map(SecretSantaParticipant::userId).toList();
        List<SecretSantaAssignment> assignments =
                SecretSantaDrawAlgorithm.draw(eventId, drawId, ids, seed);
        int cursor = repository.drawCursor(eventId, drawId);
        if (cursor < 0 || cursor > assignments.size()) {
            throw new IllegalStateException("Invalid persisted draw cursor");
        }
        int nextCursor = Math.min(cursor + DRAW_BATCH_SIZE, assignments.size());
        for (int i = cursor; i < nextCursor; i++) {
            SecretSantaAssignment assignment = assignments.get(i);
            if (!repository.saveAssignment(assignment)) {
                throw new IllegalStateException("Conflicting assignment while resuming draw");
            }
        }
        if (nextCursor < assignments.size()) {
            repository.advanceDrawCursor(eventId, drawId, cursor, nextCursor);
            return;
        }

        SecretSantaGame latest = getGame(eventId);
        if (latest.status() == SecretSantaGame.Status.DRAWN && drawId.equals(latest.currentDrawId())) return;
        if (latest.status() != SecretSantaGame.Status.DRAWING || !drawId.equals(latest.currentDrawId())) return;
        SecretSantaGame drawn = latest.drawn(Instant.now(clock));
        if (!repository.saveGameWithOutbox(drawn, latest.version(), "DRAW_COMPLETED", latest.ownerId())) {
            throw new SecretSantaConflictException("The draw state changed before publication");
        }
    }

    public void failDraw(String eventId, String drawId) {
        SecretSantaGame game = getGame(eventId);
        if (game.status() != SecretSantaGame.Status.DRAWING
                || !drawId.equals(game.currentDrawId())) return;
        SecretSantaGame failed = game.drawFailed("PROCESSING_FAILED", Instant.now(clock));
        saveOrConflict(failed, game.version());
    }

    public SecretSantaGame cancel(String eventId, String requesterId) {
        SecretSantaGame current = requireOwner(eventId, requesterId);
        if (current.status() != SecretSantaGame.Status.DRAWN) {
            throw new SecretSantaConflictException("Only a completed draw can be cancelled");
        }
        SecretSantaGame next = current.cancelled(Instant.now(clock));
        if (!repository.saveGameWithOutbox(next, current.version(), "DRAW_CANCELLED", requesterId)) {
            throw new SecretSantaConflictException("The game changed while cancelling");
        }
        return next;
    }

    public SecretSantaGame reopen(String eventId, String requesterId) {
        SecretSantaGame current = requireOwner(eventId, requesterId);
        if (current.status() != SecretSantaGame.Status.CANCELLED) {
            throw new SecretSantaConflictException("Only a cancelled game can be reopened");
        }
        SecretSantaGame next = current.reopened(Instant.now(clock));
        saveOrConflict(next, current.version());
        return next;
    }

    public MemberView memberView(String eventId, String requesterId) {
        SecretSantaGame game = getGame(eventId);
        if (!isCurrentMember(eventId, game.ownerId(), requesterId)) {
            throw new SecretSantaForbiddenException();
        }
        if (requesterId.equals(game.ownerId())) {
            return new MemberView(game, false, false, null);
        }
        boolean selected = game.selectionGeneration() != null
                && repository.listSelection(eventId, game.selectionGeneration()).stream()
                        .anyMatch(p -> p.userId().equals(requesterId));
        if (!selected || game.status() == SecretSantaGame.Status.CANCELLED) {
            return new MemberView(game, selected, false, null);
        }
        if (game.status() != SecretSantaGame.Status.DRAWN) {
            return new MemberView(game, true, true, null);
        }
        return new MemberView(game, true, true, ownResult(eventId, game, requesterId));
    }

    public SecretSantaAssignment ownResult(String eventId, String requesterId) {
        SecretSantaGame game = getGame(eventId);
        if (!isCurrentMember(eventId, game.ownerId(), requesterId)) throw new SecretSantaForbiddenException();
        return ownResult(eventId, game, requesterId);
    }

    private SecretSantaAssignment ownResult(String eventId, SecretSantaGame game, String requesterId) {
        if (game.status() != SecretSantaGame.Status.DRAWN
                || game.selectionGeneration() == null
                || repository.listSelection(eventId, game.selectionGeneration()).stream()
                        .noneMatch(p -> p.userId().equals(requesterId))) {
            throw new SecretSantaConflictException("No active result is available");
        }
        return repository.findAssignment(eventId, game.currentDrawId(), requesterId)
                .orElseThrow(() -> new IllegalStateException("Published assignment is missing"));
    }

    public SecretSantaMemberProfile recipientProfile(String recipientId) {
        User user = users.findById(recipientId).orElse(null);
        if (user == null) return new SecretSantaMemberProfile(null, null, null);
        String realName = nonBlank(user.getName());
        if (realName == null && nonBlank(user.getGivenName()) != null) {
            realName = (user.getGivenName().trim() + " " + nullToEmpty(user.getFamilyName()).trim()).trim();
        }
        String preferred = nonBlank(user.getPreferredName());
        return new SecretSantaMemberProfile(preferred, realName, nonBlank(user.getPicture()));
    }

    public List<SecretSantaParticipant> selectedParticipants(String eventId, String requesterId) {
        SecretSantaGame game = requireOwner(eventId, requesterId);
        return game.selectionGeneration() == null
                ? List.of()
                : repository.listSelection(eventId, game.selectionGeneration());
    }

    public Map<String, Integer> notificationSummary(String eventId, String requesterId) {
        SecretSantaGame game = requireOwner(eventId, requesterId);
        return game.currentDrawId() == null
                ? Map.of()
                : repository.notificationSummary(eventId, game.currentDrawId());
    }

    private List<SecretSantaParticipant> currentMembers(String eventId, String ownerId) {
        List<SecretSantaParticipant> result = new ArrayList<>();
        User owner = users.findById(ownerId).orElse(null);
        result.add(toParticipant(ownerId, owner, "owner"));
        Set<String> seen = new HashSet<>();
        seen.add(ownerId);
        for (Invitation invitation : invitations.listAllByEventId(eventId)) {
            if (invitation.getStatus() != Invitation.Status.accepted) continue;
            User user = invitation.getInviteeUserId() == null
                    ? users.findByEmail(invitation.getInviteeEmail()).orElse(null)
                    : users.findById(invitation.getInviteeUserId()).orElse(null);
            if (user == null || user.isClosedOrDeleted() || !seen.add(user.getUserId())) continue;
            result.add(toParticipant(user.getUserId(), user, "guest"));
        }
        return List.copyOf(result);
    }

    private SecretSantaParticipant toParticipant(String userId, User user, String role) {
        String name = user == null ? null : nonBlank(user.getPreferredName());
        if (name == null && user != null) name = nonBlank(user.getName());
        if (name == null && user != null && nonBlank(user.getGivenName()) != null) {
            name = (user.getGivenName().trim() + " " + nullToEmpty(user.getFamilyName()).trim()).trim();
        }
        String email = user == null ? null : nonBlank(user.getEmail());
        return new SecretSantaParticipant(userId, name, email, role, email != null, null);
    }

    private boolean isCurrentMember(String eventId, String ownerId, String userId) {
        if (ownerId.equals(userId)) return true;
        User user = users.findById(userId).orElse(null);
        if (user == null || user.isClosedOrDeleted() || user.getEmail() == null || user.getEmail().isBlank()) {
            return false;
        }
        return invitations.findByInviteeEmailAndEventId(user.getEmail(), eventId)
                .filter(inv -> inv.getStatus() == Invitation.Status.accepted)
                .filter(inv -> inv.getInviteeUserId() == null
                        || userId.equals(inv.getInviteeUserId()))
                .isPresent();
    }

    private boolean isAcceptedMember(String eventId, SecretSantaParticipant participant) {
        if ("owner".equals(participant.role())) return true;
        if (participant.email() == null || participant.email().isBlank()) return false;
        return invitations.findByInviteeEmailAndEventId(participant.email(), eventId)
                .filter(inv -> inv.getStatus() == Invitation.Status.accepted)
                .filter(inv -> inv.getInviteeUserId() == null
                        || participant.userId().equals(inv.getInviteeUserId()))
                .isPresent();
    }

    private SecretSantaGame requireOwner(String eventId, String requesterId) {
        SecretSantaGame game = getGame(eventId);
        if (!game.ownerId().equals(requesterId)) throw new SecretSantaForbiddenException();
        return game;
    }

    private void requireOpen(SecretSantaGame game) {
        if (game.status() != SecretSantaGame.Status.OPEN) {
            throw new SecretSantaConflictException("The game is locked in its current state");
        }
    }

    private void requireConfigured(SecretSantaGame game) {
        if (game.minBudget() == null || game.currency() == null
                || game.deliveryDate() == null || game.deliveryTime() == null
                || game.deliveryTimeZone() == null || game.deliveryLocation() == null
                || game.deliveryLocation().isBlank()) {
            throw new SecretSantaConflictException("Complete all exchange conditions before drawing");
        }
    }

    private void validateConfiguration(
            BigDecimal minBudget,
            String currency,
            LocalDate date,
            LocalTime time,
            String zone,
            String location
    ) {
        if (minBudget == null || minBudget.signum() <= 0 || minBudget.scale() > 2) {
            throw new IllegalArgumentException("Minimum budget must be positive with at most two decimals");
        }
        if (currency == null || !currency.trim().matches("[A-Za-z]{3}")) {
            throw new IllegalArgumentException("Currency must be a three-letter ISO code");
        }
        if (date == null || time == null || zone == null || location == null || location.isBlank()) {
            throw new IllegalArgumentException("Delivery date, time, time zone and location are required");
        }
        try {
            ZoneId.of(zone);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Invalid delivery time zone");
        }
    }

    private void saveOrConflict(SecretSantaGame game, long expectedVersion) {
        if (!repository.saveGame(game, expectedVersion)) {
            throw new SecretSantaConflictException("The game changed; reload and try again");
        }
    }

    private static String drawId(String eventId, String idempotencyKey, int version) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new IllegalArgumentException("A valid Idempotency-Key is required");
        }
        return UUID.nameUUIDFromBytes((eventId + ":" + version + ":" + idempotencyKey)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                .toString();
    }

    private static String validZone(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return ZoneId.of(value).getId();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String nonBlank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    public record MemberView(SecretSantaGame game, boolean selected, boolean showConditions, SecretSantaAssignment result) {
    }

    public record SecretSantaMemberProfile(String preferredName, String realName, String picture) {
    }
}
