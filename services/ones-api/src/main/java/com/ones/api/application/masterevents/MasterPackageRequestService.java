package com.ones.api.application.masterevents;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.ones.api.application.events.EventForbiddenException;
import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository.AuditFilters;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository.AuditPage;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository.RequestPage;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterPackageRequest;
import com.ones.api.domain.masterevents.MasterPackageRequest.Status;

@Service
public class MasterPackageRequestService {

    private static final int MAX_REASON_LENGTH = 500;
    private static final Pattern BIB_PATTERN = Pattern.compile("^\\d{1,9}$");

    private final EventsRepository eventsRepository;
    private final MasterCommercialRepository commercialRepository;
    private final Clock clock;

    public MasterPackageRequestService(
            EventsRepository eventsRepository,
            MasterCommercialRepository commercialRepository,
            Clock clock
    ) {
        this.eventsRepository = eventsRepository;
        this.commercialRepository = commercialRepository;
        this.clock = clock;
    }

    public MasterPackageRequest createRequest(
            String requesterId,
            String requesterEmail,
            String cloneEventId,
            List<String> rawBibNumbers,
            String idempotencyKey
    ) {
        String ownerId = requireText(requesterId, "Authenticated owner is required");
        String key = requireText(idempotencyKey, "Idempotency-Key is required");
        if (key.length() < 8 || key.length() > 128) {
            throw new MasterEventValidationException("Idempotency-Key must contain 8 to 128 characters");
        }
        Event clone = requireCloneOwner(cloneEventId, ownerId);
        Event master = eventsRepository.findById(clone.getMasterEventId())
                .orElseThrow(() -> new MasterEventNotFoundException(clone.getMasterEventId()));
        if (master.getMode() != Event.Mode.MASTER || master.getMasterType() != Event.MasterEventType.RACE) {
            throw new MasterEventConflictException("The source Master Event is unavailable");
        }
        List<String> bibNumbers = normalizeBibNumbers(rawBibNumbers);
        String fingerprint = fingerprint(cloneEventId, bibNumbers);
        String requestId = UUID.nameUUIDFromBytes(
                (ownerId + "\n" + cloneEventId + "\n" + key).getBytes(StandardCharsets.UTF_8)).toString();
        MasterPackageRequest existing = commercialRepository.findRequest(requestId).orElse(null);
        if (existing != null) return returnIdempotent(existing, fingerprint, ownerId);
        if (!master.isMasterPublished()
                || (master.getSalesCloseAt() != null && !clock.instant().isBefore(master.getSalesCloseAt()))) {
            throw new MasterEventConflictException("The request window for this Master Event has closed");
        }
        if (master.getPackageName() == null || master.getPackagePrice() == null
                || master.getPackageCurrency() == null) {
            throw new MasterEventConflictException("The Master Event package is not configured");
        }
        validateBibRange(bibNumbers, master);

        var now = clock.instant();
        MasterPackageRequest request = new MasterPackageRequest(
                requestId,
                master.getEventId(),
                cloneEventId,
                ownerId,
                bibNumbers,
                Status.PENDING,
                master.getPackageName(),
                master.getPackagePrice(),
                master.getPackageCurrency(),
                now,
                now,
                1,
                null,
                fingerprint);
        List<MasterAuditEntry> auditEntries = auditEntries(
                request, ownerId, requesterEmail, "REQUEST_CREATED", null, Status.PENDING.name(), now);
        if (commercialRepository.createRequestWithAudit(request, auditEntries)) return request;

        MasterPackageRequest concurrentlyCreated = commercialRepository.findRequest(requestId).orElse(null);
        if (concurrentlyCreated != null) return returnIdempotent(concurrentlyCreated, fingerprint, ownerId);
        throw new MasterEventConflictException("Request creation conflicted; retry with the same Idempotency-Key");
    }

    public RequestPage listForOwner(String requesterId, String cloneEventId, int limit, String cursor) {
        Event clone = requireCloneOwner(cloneEventId, requesterId);
        return commercialRepository.listByOwnerAndClone(
                requesterId, clone.getEventId(), Math.max(1, Math.min(limit, 50)), cursor);
    }

    public MasterPackageRequest updateBibNumbers(
            String requesterId,
            String requesterEmail,
            String cloneEventId,
            String requestId,
            long expectedRevision,
            List<String> rawBibNumbers
    ) {
        Event clone = requireCloneOwner(cloneEventId, requesterId);
        MasterPackageRequest current = commercialRepository.findRequest(requestId)
                .orElseThrow(() -> new MasterEventNotFoundException(requestId));
        if (!requesterId.equals(current.requesterId()) || !cloneEventId.equals(current.cloneEventId())) {
            throw new MasterEventNotFoundException(requestId);
        }
        if (current.status() != Status.PENDING) {
            throw new MasterEventConflictException("Bib numbers can only be changed while the request is pending");
        }
        if (current.revision() != expectedRevision) {
            throw new MasterEventConflictException("Request changed; reload before editing bib numbers");
        }
        Event master = eventsRepository.findById(clone.getMasterEventId())
                .orElseThrow(() -> new MasterEventNotFoundException(clone.getMasterEventId()));
        if (!master.isMasterPublished()
                || (master.getSalesCloseAt() != null && !clock.instant().isBefore(master.getSalesCloseAt()))) {
            throw new MasterEventConflictException("The request window for this Master Event has closed");
        }
        List<String> bibNumbers = normalizeBibNumbers(rawBibNumbers);
        validateBibRange(bibNumbers, master);
        if (current.bibNumbers().equals(bibNumbers)) return current;
        var now = clock.instant();
        MasterPackageRequest updated;
        try {
            updated = current.withBibNumbers(bibNumbers, now);
        } catch (IllegalStateException invalidTransition) {
            throw new MasterEventConflictException(invalidTransition.getMessage());
        }

        java.util.Set<String> removed = new java.util.TreeSet<>(current.bibNumbers());
        removed.removeAll(bibNumbers);
        java.util.Set<String> added = new java.util.TreeSet<>(bibNumbers);
        added.removeAll(current.bibNumbers());
        List<MasterAuditEntry> audit = new ArrayList<>(removed.size() + added.size());
        removed.forEach(bib -> audit.add(bibChangeAudit(
                updated, requesterId, requesterEmail, bib, "REGISTERED", null, now)));
        added.forEach(bib -> audit.add(bibChangeAudit(
                updated, requesterId, requesterEmail, bib, null, "REGISTERED", now)));
        if (!commercialRepository.updatePendingBibsWithAudit(updated, current.revision(), audit)) {
            throw new MasterEventConflictException("Request changed concurrently; reload and retry");
        }
        return updated;
    }

    public RequestPage listForAdmin(String masterEventId, Status status, int limit, String cursor) {
        requireMaster(masterEventId);
        return commercialRepository.listByMasterAndStatus(
                masterEventId, status, Math.max(1, Math.min(limit, 50)), cursor);
    }

    public MasterPackageRequest transition(
            String actorId,
            String actorEmail,
            String masterEventId,
            String requestId,
            long expectedRevision,
            Status nextStatus,
            String reason
    ) {
        Event master = requireMaster(masterEventId);
        MasterPackageRequest current = commercialRepository.findRequest(requestId)
                .orElseThrow(() -> new MasterEventNotFoundException(requestId));
        if (!masterEventId.equals(current.masterEventId())) {
            throw new MasterEventNotFoundException(requestId);
        }
        if (expectedRevision != current.revision()) {
            throw new MasterEventConflictException("Request changed; reload before taking action");
        }
        if (nextStatus == Status.REJECTED) {
            reason = reason == null ? "" : reason.trim();
            if (reason.isEmpty() || reason.length() > MAX_REASON_LENGTH) {
                throw new MasterEventValidationException("Rejection reason is required and must be at most 500 characters");
            }
        } else if (nextStatus == Status.APPROVED) {
            reason = null;
        } else {
            throw new MasterEventValidationException("Only approve or reject actions are supported");
        }

        var now = clock.instant();
        MasterPackageRequest updated;
        try {
            updated = current.transition(nextStatus, reason, now);
        } catch (IllegalStateException | IllegalArgumentException invalidTransition) {
            throw new MasterEventConflictException(invalidTransition.getMessage());
        }
        String action = nextStatus == Status.APPROVED ? "BIB_PAYMENT_MARKED_PAID" : "REQUEST_REJECTED";
        List<MasterAuditEntry> auditEntries = auditEntries(
                updated, actorId, actorEmail, action, current.status().name(), nextStatus.name(), now);
        if (!commercialRepository.transitionRequestWithAudit(
                updated, current.revision(), current.status(), auditEntries)) {
            throw new MasterEventConflictException(
                    "Could not save the payment: the request changed or this bib already has an owner; reload and verify");
        }
        return updated;
    }

    public AuditPage listAudit(
            String masterEventId,
            String bibNumber,
            String actorEmail,
            String cloneEventId,
            String requestId,
            String photoId,
            int limit,
            String cursor,
            java.time.Instant fromAt,
            java.time.Instant toAt
    ) {
        requireMaster(masterEventId);
        String normalizedBib = bibNumber == null || bibNumber.isBlank()
                ? null
                : normalizeBibNumber(bibNumber);
        String normalizedEmail = actorEmail == null || actorEmail.isBlank()
                ? null
                : actorEmail.trim().toLowerCase(Locale.ROOT);
        if (normalizedEmail != null && (!normalizedEmail.contains("@") || normalizedEmail.length() > 254)) {
            throw new MasterEventValidationException("Invalid actor email filter");
        }
        if (fromAt != null && toAt != null && fromAt.isAfter(toAt)) {
            throw new MasterEventValidationException("fromAt must not be after toAt");
        }
        return commercialRepository.listAudit(
                masterEventId,
                new AuditFilters(
                        normalizedBib, normalizedEmail, blankToNull(cloneEventId),
                        blankToNull(requestId), blankToNull(photoId)),
                Math.max(1, Math.min(limit, 50)),
                cursor,
                fromAt,
                toAt);
    }

    private Event requireCloneOwner(String cloneEventId, String ownerId) {
        Event clone = eventsRepository.findById(cloneEventId)
                .orElseThrow(() -> new MasterEventNotFoundException(cloneEventId));
        if (clone.getMode() != Event.Mode.CLONE || !ownerId.equals(clone.getOwnerId())) {
            throw new EventForbiddenException(cloneEventId);
        }
        return clone;
    }

    private Event requireMaster(String masterEventId) {
        Event master = eventsRepository.findById(masterEventId)
                .orElseThrow(() -> new MasterEventNotFoundException(masterEventId));
        if (master.getMode() != Event.Mode.MASTER) {
            throw new MasterEventNotFoundException(masterEventId);
        }
        return master;
    }

    private static List<String> normalizeBibNumbers(List<String> raw) {
        if (raw == null || raw.size() != 1) {
            throw new MasterEventValidationException("Each purchase must contain exactly one bib number");
        }
        return List.of(normalizeBibNumber(raw.get(0)));
    }

    private static void validateBibRange(List<String> bibNumbers, Event master) {
        if (master.getBibNumberMin() == null || master.getBibNumberMax() == null) {
            throw new MasterEventConflictException("Configure a bib-number range before accepting purchases");
        }
        int numericBib = Integer.parseInt(bibNumbers.get(0));
        if (numericBib < master.getBibNumberMin() || numericBib > master.getBibNumberMax()) {
            throw new MasterEventValidationException("Bib number is outside the configured race range");
        }
    }

    private static String normalizeBibNumber(String value) {
        String bib = value == null ? "" : value.trim().replaceAll("\\s", "");
        if (!BIB_PATTERN.matcher(bib).matches()) {
            throw new MasterEventValidationException("Bib numbers must contain digits only");
        }
        return new java.math.BigInteger(bib).toString();
    }

    private static MasterPackageRequest returnIdempotent(
            MasterPackageRequest existing,
            String fingerprint,
            String requesterId
    ) {
        if (!existing.requesterId().equals(requesterId)
                || !existing.idempotencyFingerprint().equals(fingerprint)) {
            throw new MasterEventConflictException("Idempotency-Key was already used with different request data");
        }
        return existing;
    }

    private static List<MasterAuditEntry> auditEntries(
            MasterPackageRequest request,
            String actorId,
            String actorEmail,
            String action,
            String previousState,
            String newState,
            java.time.Instant occurredAt
    ) {
        List<MasterAuditEntry> entries = new ArrayList<>(request.bibNumbers().size());
        for (String bib : request.bibNumbers()) {
            String auditId = request.requestId() + "#REV#" + request.revision() + "#" + action + "#" + bib;
            entries.add(new MasterAuditEntry(
                    auditId,
                    request.masterEventId(),
                    request.cloneEventId(),
                    request.requestId(),
                    actorId,
                    actorEmail,
                    "PACKAGE_REQUEST",
                    request.requestId(),
                    action,
                    previousState,
                    newState,
                    bib,
                    "SUCCESS",
                    occurredAt));
        }
        return entries;
    }

    private static MasterAuditEntry bibChangeAudit(
            MasterPackageRequest request,
            String actorId,
            String actorEmail,
            String bib,
            String previousState,
            String newState,
            java.time.Instant occurredAt
    ) {
        String mutation = newState == null ? "REMOVED" : "ADDED";
        return new MasterAuditEntry(
                request.requestId() + "#REV#" + request.revision() + "#BIBS#" + mutation + "#" + bib,
                request.masterEventId(),
                request.cloneEventId(),
                request.requestId(),
                actorId,
                actorEmail,
                "PACKAGE_REQUEST",
                request.requestId(),
                "REQUEST_BIBS_UPDATED",
                previousState,
                newState,
                bib,
                "SUCCESS",
                occurredAt);
    }

    private static String fingerprint(String cloneEventId, List<String> bibNumbers) {
        return sha256(cloneEventId + "\n" + String.join("\n", bibNumbers));
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String requireText(String value, String message) {
        if (value == null || value.isBlank()) throw new MasterEventValidationException(message);
        return value.trim();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
