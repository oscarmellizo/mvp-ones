package com.ones.api.adapters.inbound.rest.secret_santa;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ones.api.adapters.inbound.rest.AuthClaims;
import com.ones.api.application.complements.EventComplementsService;
import com.ones.api.application.events.GetEventUseCase;
import com.ones.api.application.secret_santa.SecretSantaService;
import com.ones.api.application.secret_santa.SecretSantaConflictException;
import com.ones.api.application.secret_santa.SecretSantaService.SecretSantaMemberProfile;
import com.ones.api.application.events.EventForbiddenException;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.secret_santa.SecretSantaAssignment;
import com.ones.api.domain.secret_santa.SecretSantaGame;
import com.ones.api.domain.secret_santa.SecretSantaParticipant;

@RestController
@RequestMapping("/v1/events/{eventId}/secret-santa")
public class SecretSantaController {

    private static final Logger log = LoggerFactory.getLogger(SecretSantaController.class);

    private final SecretSantaService service;
    private final GetEventUseCase getEvent;
    private final EventComplementsService complements;

    public SecretSantaController(
            SecretSantaService service,
            GetEventUseCase getEvent,
            EventComplementsService complements
    ) {
        this.service = service;
        this.getEvent = getEvent;
        this.complements = complements;
    }

    @GetMapping
    public Object state(Authentication auth, @PathVariable String eventId) {
        Event event = requireEvent(auth, eventId);
        SecretSantaGame game = service.getGame(eventId);
        if (event.getOwnerId().equals(auth.getName())) {
            List<SecretSantaParticipant> selected = game.status() == SecretSantaGame.Status.OPEN
                    ? service.selectedParticipants(eventId, auth.getName())
                    : List.of();
            PersonalResult own = null;
            Map<String, Integer> notifications = Map.of();
            if (game.status() == SecretSantaGame.Status.DRAWN) {
                try {
                    own = result(eventId, auth.getName());
                } catch (SecretSantaConflictException ignored) {
                    // The owner may not be participating in the draw.
                }
                try {
                    notifications = service.notificationSummary(eventId, auth.getName());
                } catch (RuntimeException e) {
                    log.warn("Secret Santa notification summary unavailable eventId={}", eventId, e);
                }
            }
            return new OwnerView(
                    toGame(game),
                    selected,
                    own,
                    notifications);
        }
        var member = service.memberView(eventId, auth.getName());
        return new MemberView(
                member.showConditions() ? toGame(game) : toGameStatusOnly(game),
                member.selected(),
                member.showConditions(),
                member.result() == null ? null : result(eventId, auth.getName()));
    }

    @GetMapping("/eligible")
    public List<SecretSantaParticipant> eligible(Authentication auth, @PathVariable String eventId) {
        requireOwner(auth, eventId);
        return service.eligibleParticipants(eventId, auth.getName());
    }

    @GetMapping("/selection")
    public List<SecretSantaParticipant> selection(Authentication auth, @PathVariable String eventId) {
        requireOwner(auth, eventId);
        return service.selectedParticipants(eventId, auth.getName());
    }

    @PutMapping("/configuration")
    public GameDto configure(
            Authentication auth,
            @PathVariable String eventId,
            @Valid @RequestBody ConfigurationRequest request
    ) {
        requireOwner(auth, eventId);
        return toGame(service.configure(
                eventId, auth.getName(), request.minBudget(), request.currency(),
                request.deliveryDate(), request.deliveryTime(), request.deliveryTimeZone(),
                request.deliveryLocation()));
    }

    @PutMapping("/selection")
    public GameDto saveSelection(
            Authentication auth,
            @PathVariable String eventId,
            @Valid @RequestBody SelectionRequest request
    ) {
        requireOwner(auth, eventId);
        return toGame(service.saveSelection(eventId, auth.getName(), request.userIds()));
    }

    @PostMapping("/draw")
    public ResponseEntity<GameDto> draw(
            Authentication auth,
            @PathVariable String eventId,
            @RequestHeader("Idempotency-Key") String idempotencyKey
    ) {
        requireOwner(auth, eventId);
        SecretSantaGame game = service.beginDraw(eventId, auth.getName(), idempotencyKey);
        return ResponseEntity.accepted().body(toGame(game));
    }

    @GetMapping("/me")
    public PersonalResult me(Authentication auth, @PathVariable String eventId) {
        requireEvent(auth, eventId);
        return result(eventId, auth.getName());
    }

    @PostMapping("/cancel")
    public GameDto cancel(Authentication auth, @PathVariable String eventId) {
        requireOwner(auth, eventId);
        return toGame(service.cancel(eventId, auth.getName()));
    }

    @PostMapping("/reopen")
    public GameDto reopen(Authentication auth, @PathVariable String eventId) {
        requireOwner(auth, eventId);
        return toGame(service.reopen(eventId, auth.getName()));
    }

    private PersonalResult result(String eventId, String userId) {
        SecretSantaAssignment assignment = service.ownResult(eventId, userId);
        SecretSantaMemberProfile profile = service.recipientProfile(assignment.recipientUserId());
        return new PersonalResult(
                profile.preferredName(),
                profile.realName(),
                profile.picture());
    }

    private GameDto toGame(SecretSantaGame game) {
        return new GameDto(
                game.status().name(),
                game.minBudget() == null ? null : game.minBudget().toPlainString(),
                game.currency(),
                game.deliveryDate(),
                game.deliveryTime(),
                game.deliveryTimeZone(),
                game.deliveryLocation(),
                game.selectedCount(),
                game.drawVersion(),
                game.lastErrorCode());
    }

    private GameDto toGameStatusOnly(SecretSantaGame game) {
        return new GameDto(game.status().name(), null, null, null, null, null, null,
                game.selectedCount(), game.drawVersion(), null);
    }

    private Event requireEvent(Authentication auth, String eventId) {
        String email = AuthClaims.getClaim(auth, "email");
        Event event = getEvent.execute(auth.getName(), email, eventId);
        boolean enabled = complements.list(eventId).stream()
                .anyMatch(item -> "secret-santa".equals(item.id()) && item.enabled());
        if (!enabled) throw new com.ones.api.application.secret_santa.SecretSantaNotFoundException(eventId);
        return event;
    }

    private Event requireOwner(Authentication auth, String eventId) {
        Event event = requireEvent(auth, eventId);
        if (!event.getOwnerId().equals(auth.getName())) throw new EventForbiddenException(eventId);
        return event;
    }

    public record ConfigurationRequest(
            @NotNull BigDecimal minBudget,
            @NotBlank String currency,
            @NotNull LocalDate deliveryDate,
            @NotNull LocalTime deliveryTime,
            @NotBlank String deliveryTimeZone,
            @NotBlank String deliveryLocation
    ) {
    }

    public record SelectionRequest(@NotNull List<String> userIds) {
    }

    public record GameDto(
            String status,
            String minBudget,
            String currency,
            LocalDate deliveryDate,
            LocalTime deliveryTime,
            String deliveryTimeZone,
            String deliveryLocation,
            int selectedCount,
            int drawVersion,
            String errorCode
    ) {
    }

    public record OwnerView(
            GameDto game,
            List<SecretSantaParticipant> selected,
            PersonalResult myResult,
            Map<String, Integer> notifications
    ) {
    }

    public record MemberView(GameDto game, boolean selected, boolean showConditions, PersonalResult myResult) {
    }

    public record PersonalResult(String preferredName, String realName, String picture) {
    }
}
