package com.ones.api.adapters.inbound.rest.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ones.api.application.professionalprofiles.ProfessionalAssociationEmailService;
import com.ones.api.application.professionalprofiles.ProfessionalProfilesService;

@RestController
@RequestMapping("/internal/professional-notifications")
public class InternalProfessionalNotificationsController {
    private final ProfessionalProfilesService profilesService;
    private final ProfessionalAssociationEmailService emailService;

    public InternalProfessionalNotificationsController(
            ProfessionalProfilesService profilesService,
            ProfessionalAssociationEmailService emailService
    ) {
        this.profilesService = profilesService;
        this.emailService = emailService;
    }

    @PostMapping("/{eventId}/{associationKey}/deliver")
    public ResponseEntity<Void> deliver(
            @PathVariable String eventId,
            @PathVariable String associationKey,
            @Valid @RequestBody DeliverProfessionalNotificationRequest request
    ) {
        var details = profilesService.getProviderNotificationDetails(
                eventId, associationKey, request.recipientUserId());
        if (details.isEmpty()) return ResponseEntity.noContent().build();
        if (!profilesService.claimProviderNotificationEmail(eventId, associationKey)) {
            return ResponseEntity.noContent().build();
        }
        try {
            emailService.send(details.get());
            profilesService.markProviderNotificationSent(eventId, associationKey);
        } catch (RuntimeException e) {
            try {
                profilesService.releaseProviderNotificationEmailClaim(eventId, associationKey);
            } catch (RuntimeException releaseError) {
                e.addSuppressed(releaseError);
            }
            throw e;
        }
        return ResponseEntity.noContent().build();
    }
}

record DeliverProfessionalNotificationRequest(@NotBlank String recipientUserId) {}
