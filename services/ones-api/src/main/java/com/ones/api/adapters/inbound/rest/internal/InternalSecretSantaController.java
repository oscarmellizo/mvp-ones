package com.ones.api.adapters.inbound.rest.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ones.api.application.secret_santa.SecretSantaService;
import com.ones.api.application.secret_santa.SecretSantaEmailService;

@RestController
@RequestMapping("/internal/secret-santa/events")
public class InternalSecretSantaController {

    private final SecretSantaService service;
    private final SecretSantaEmailService emailService;

    public InternalSecretSantaController(SecretSantaService service, SecretSantaEmailService emailService) {
        this.service = service;
        this.emailService = emailService;
    }

    @PostMapping("/{eventId}/draws/{drawId}/process")
    public ResponseEntity<Void> processDraw(
            @PathVariable String eventId,
            @PathVariable String drawId
    ) {
        service.processDraw(eventId, drawId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{eventId}/draws/{drawId}/failed")
    public ResponseEntity<Void> failDraw(
            @PathVariable String eventId,
            @PathVariable String drawId
    ) {
        service.failDraw(eventId, drawId);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{eventId}/draws/{drawId}/notifications/{userId}")
    public ResponseEntity<Void> notifyParticipant(
            @PathVariable String eventId,
            @PathVariable String drawId,
            @PathVariable String userId,
            @Valid @RequestBody NotificationRequest request
    ) {
        emailService.deliver(eventId, drawId, userId, request.type(), request.email());
        return ResponseEntity.ok().build();
    }

    public record NotificationRequest(@NotBlank String type, @NotBlank String email) {
    }
}
