package com.ones.api.adapters.inbound.rest.discovery;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import com.ones.api.application.masterevents.CloneMasterEventService;
import com.ones.api.application.masterevents.ports.MasterDiscoveryRepository;
import com.ones.api.application.masterevents.ports.MasterDiscoveryRepository.Entry;
import com.ones.api.domain.events.Event;

@RestController
@RequestMapping("/v1/discovery/master-events")
public class DiscoveryMasterEventsController {

    private final MasterDiscoveryRepository discoveryRepository;
    private final Clock clock;
    private final CloneMasterEventService cloneMasterEventService;
    private final MeterRegistry meterRegistry;
    private final Timer discoveryQueryTimer;
    private final Timer cloneRequestTimer;

    public DiscoveryMasterEventsController(
            MasterDiscoveryRepository discoveryRepository,
            Clock clock,
            CloneMasterEventService cloneMasterEventService,
            MeterRegistry meterRegistry
    ) {
        this.discoveryRepository = discoveryRepository;
        this.clock = clock;
        this.cloneMasterEventService = cloneMasterEventService;
        this.meterRegistry = meterRegistry;
        this.discoveryQueryTimer = Timer.builder("ones.master.discovery.query")
                .description("Master Event Discovery query latency")
                .register(meterRegistry);
        this.cloneRequestTimer = Timer.builder("ones.master.discovery.clone")
                .description("Master Event clone request latency")
                .register(meterRegistry);
    }

    @PostMapping("/{masterEventId}/clones")
    public CloneMasterEventResponse clone(
            Authentication authentication,
            @PathVariable String masterEventId,
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        return cloneRequestTimer.record(() -> {
            Event clone = cloneMasterEventService.createClone(
                    authentication == null ? null : authentication.getName(),
                    masterEventId,
                    idempotencyKey
            );
            return new CloneMasterEventResponse(clone.getEventId(), clone.getMasterEventId(),
                    clone.getMasterRevision(), clone.getTitle(), clone.getStartAt(), clone.getEndAt());
        });
    }

    @GetMapping
    public ResponseEntity<MasterEventsPage> list(
            @RequestParam(defaultValue = "RACE") String type,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String cursor
    ) {
        Event.MasterEventType masterType;
        try {
            masterType = Event.MasterEventType.valueOf(type.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException invalidType) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported Master Event type");
        }
        if (masterType != Event.MasterEventType.RACE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Master Event type is not enabled");
        }

        String afterSortKey = decodeCursor(cursor);
        MasterDiscoveryRepository.Page page = discoveryQueryTimer.record(() ->
                discoveryRepository.listPublished(masterType.name(),
                        Math.max(1, Math.min(limit, 50)), afterSortKey, Instant.now(clock)));
        meterRegistry.counter("ones.master.discovery.requests", "type", masterType.name()).increment();
        MasterEventsPage response = new MasterEventsPage(
                page.items().stream().map(DiscoveryMasterEventsController::toItem).toList(),
                page.nextSortKey() == null ? null : encodeCursor(page.nextSortKey())
        );
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30))
                        .cachePublic()
                        .staleWhileRevalidate(Duration.ofMinutes(2)))
                .body(response);
    }

    private static String decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) return null;
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalidCursor) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Discovery cursor");
        }
    }

    private static String encodeCursor(String sortKey) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(sortKey.getBytes(StandardCharsets.UTF_8));
    }

    private static MasterEventItem toItem(Entry event) {
        return new MasterEventItem(event.eventId(), event.type(), event.title(),
                event.description(), event.location(), event.startAt(), event.endAt(),
                event.revision(), event.packageName(),
                event.packagePrice(), event.packageCurrency(), event.salesCloseAt());
    }

    public record MasterEventsPage(List<MasterEventItem> items, String nextCursor) {
    }

    public record CloneMasterEventResponse(
            String eventId,
            String masterEventId,
            Long masterRevision,
            String title,
            Instant startAt,
            Instant endAt
    ) {
    }

    public record MasterEventItem(
            String eventId,
            String type,
            String title,
            String description,
            String location,
            Instant startAt,
            Instant endAt,
            Long revision,
            String packageName,
            String packagePrice,
            String packageCurrency,
            Instant salesCloseAt
    ) {
    }
}
