package com.ones.api.application.masterevents;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.masterevents.ports.MasterDetectionRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterBibDetection;

@Service
public class MasterBibDetectionService {
    private static final Pattern BIB = Pattern.compile("^\\d{1,9}$");
    private final EventsRepository eventsRepository;
    private final MasterDetectionRepository detections;
    private final Clock clock;

    public MasterBibDetectionService(
            EventsRepository eventsRepository,
            MasterDetectionRepository detections,
            Clock clock
    ) {
        this.eventsRepository = eventsRepository;
        this.detections = detections;
        this.clock = clock;
    }

    public MasterDetectionRepository.Page list(String masterEventId, String status, int limit, String cursor) {
        requireRaceMaster(masterEventId);
        String resolvedStatus = status == null || status.isBlank()
                ? MasterBibDetection.REVIEW_REQUIRED
                : status.trim().toUpperCase(Locale.ROOT);
        if (!List.of(MasterBibDetection.REVIEW_REQUIRED, MasterBibDetection.MATCHABLE,
                MasterBibDetection.IGNORED).contains(resolvedStatus)) {
            throw new MasterEventValidationException("Invalid detection status filter");
        }
        return detections.list(masterEventId, resolvedStatus, Math.max(1, Math.min(limit, 50)), cursor);
    }

    public MasterBibDetection review(
            String actorId,
            String actorEmail,
            String masterEventId,
            String detectionId,
            long expectedRevision,
            String correctedBib,
            String nextStatus
    ) {
        Event master = requireRaceMaster(masterEventId);
        MasterBibDetection current = detections.find(detectionId)
                .orElseThrow(() -> new MasterEventNotFoundException(detectionId));
        if (!masterEventId.equals(current.masterEventId())) {
            throw new MasterEventNotFoundException(detectionId);
        }
        if (!MasterBibDetection.REVIEW_REQUIRED.equals(current.status())) {
            throw new MasterEventConflictException("Only detections awaiting review can be changed");
        }
        if (current.revision() != expectedRevision) {
            throw new MasterEventConflictException("Detection changed; reload before reviewing");
        }
        String status = nextStatus == null ? "" : nextStatus.trim().toUpperCase(Locale.ROOT);
        if (!MasterBibDetection.MATCHABLE.equals(status) && !MasterBibDetection.IGNORED.equals(status)) {
            throw new MasterEventValidationException("Review status must be MATCHABLE or IGNORED");
        }
        String bib = normalizeBib(correctedBib);
        if (master.getBibNumberMin() == null || master.getBibNumberMax() == null) {
            throw new MasterEventConflictException("Configure the bib-number range before reviewing detections");
        }
        int numericBib = Integer.parseInt(bib);
        if (numericBib < master.getBibNumberMin() || numericBib > master.getBibNumberMax()) {
            throw new MasterEventValidationException("Bib number is outside the configured race range");
        }
        var now = clock.instant();
        MasterBibDetection updated = new MasterBibDetection(
                current.detectionId(), current.masterEventId(), current.photoId(),
                bib, current.detectedBib(), current.confidence(), status, current.capturedAt(),
                current.revision() + 1);
        String action = MasterBibDetection.MATCHABLE.equals(status)
                ? "BIB_DETECTION_APPROVED" : "BIB_DETECTION_IGNORED";
        MasterAuditEntry audit = new MasterAuditEntry(
                detectionId + "#REV#" + updated.revision(),
                masterEventId, null, null, actorId, actorEmail,
                "BIB_DETECTION", detectionId, action, current.status(), status,
                bib, "SUCCESS", now, current.photoId());
        if (!detections.review(current, updated, audit)) {
            throw new MasterEventConflictException("Detection changed concurrently; reload and retry");
        }
        return updated;
    }

    private Event requireRaceMaster(String eventId) {
        Event event = eventsRepository.findById(eventId)
                .orElseThrow(() -> new MasterEventNotFoundException(eventId));
        if (event.getMode() != Event.Mode.MASTER || event.getMasterType() != Event.MasterEventType.RACE) {
            throw new MasterEventNotFoundException(eventId);
        }
        return event;
    }

    private static String normalizeBib(String raw) {
        String value = raw == null ? "" : raw.trim().replaceAll("\\s", "");
        if (!BIB.matcher(value).matches()) {
            throw new MasterEventValidationException("Bib numbers must contain digits only");
        }
        return new java.math.BigInteger(value).toString();
    }
}
