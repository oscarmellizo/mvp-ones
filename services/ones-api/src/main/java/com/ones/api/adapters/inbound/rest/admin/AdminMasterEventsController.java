package com.ones.api.adapters.inbound.rest.admin;

import java.util.List;

import jakarta.validation.constraints.Email;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.ones.api.application.admin.AdminAccessService;
import com.ones.api.adapters.inbound.rest.AuthClaims;
import com.ones.api.application.masterevents.MasterCollaboratorService;
import com.ones.api.application.masterevents.MasterEventConfigurationService;
import com.ones.api.application.masterevents.MasterPhotoBackfillService;
import com.ones.api.application.masterevents.MasterBibDetectionService;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterBibDetection;

@RestController
@RequestMapping("/v1/admin/master-events")
public class AdminMasterEventsController {

    private final AdminAccessService adminAccessService;
    private final MasterEventConfigurationService configurationService;
    private final MasterCollaboratorService collaboratorService;
    private final MasterPhotoBackfillService photoBackfillService;
    private final MasterBibDetectionService detectionService;

    public AdminMasterEventsController(
            AdminAccessService adminAccessService,
            MasterEventConfigurationService configurationService,
            MasterCollaboratorService collaboratorService,
            MasterPhotoBackfillService photoBackfillService,
            MasterBibDetectionService detectionService
    ) {
        this.adminAccessService = adminAccessService;
        this.configurationService = configurationService;
        this.collaboratorService = collaboratorService;
        this.photoBackfillService = photoBackfillService;
        this.detectionService = detectionService;
    }

    @PostMapping("/{eventId}/photo-analysis/backfill")
    public MasterPhotoBackfillResponse enqueuePhotoBackfill(
            Authentication authentication,
            @PathVariable String eventId,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(required = false) String cursor
    ) {
        requireAdmin(authentication);
        var page = photoBackfillService.enqueueReadyPhotos(eventId, limit, cursor);
        return new MasterPhotoBackfillResponse(page.enqueued(), page.nextCursor());
    }

    @GetMapping("/{eventId}/detections")
    public MasterDetectionPage listDetections(
            Authentication authentication,
            @PathVariable String eventId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String cursor
    ) {
        requireAdmin(authentication);
        var page = detectionService.list(eventId, status, limit, cursor);
        return new MasterDetectionPage(page.items().stream()
                .map(MasterBibDetectionResponse::from).toList(), page.nextCursor());
    }

    @PutMapping("/{eventId}/detections/{detectionId}/review")
    public MasterBibDetectionResponse reviewDetection(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String detectionId,
            @Valid @RequestBody ReviewMasterBibDetectionRequest request
    ) {
        String actorId = requireAdmin(authentication);
        return MasterBibDetectionResponse.from(detectionService.review(
                actorId, email(authentication), eventId, detectionId,
                request.revision(), request.bibNumber(), request.status()));
    }

    @PutMapping("/{eventId}")
    public MasterEventConfigurationResponse update(
            Authentication authentication,
            @PathVariable String eventId,
            @Valid @RequestBody UpdateMasterEventRequest request
    ) {
        requireAdmin(authentication);
        Event event = configurationService.update(authentication.getName(), email(authentication), eventId,
                request.published(), request.packageName(),
                request.packagePrice(), request.packageCurrency(),
                request.bibNumberMin(), request.bibNumberMax());
        return new MasterEventConfigurationResponse(
                event.getEventId(),
                event.isMasterPublished(),
                event.getMasterRevision(),
                event.getSalesCloseAt(),
                event.getPackageName(),
                event.getPackagePrice(),
                event.getPackageCurrency(),
                event.getBibNumberMin(),
                event.getBibNumberMax()
        );
    }

    @GetMapping("/{eventId}/collaborators")
    public List<MasterCollaboratorResponse> listCollaborators(
            Authentication authentication,
            @PathVariable String eventId,
            @RequestParam(defaultValue = "100") int limit
    ) {
        requireAdmin(authentication);
        return collaboratorService.listPhotographers(eventId, Math.max(1, Math.min(limit, 100))).stream()
                .map(AdminMasterEventsController::toResponse)
                .toList();
    }

    @PutMapping("/{eventId}/collaborators/by-email")
    public MasterCollaboratorResponse assignPhotographerByEmail(
            Authentication authentication,
            @PathVariable String eventId,
            @Valid @RequestBody AssignPhotographerRequest request
    ) {
        String actorId = requireAdmin(authentication);
        return toResponse(collaboratorService.assignPhotographerByEmail(
                actorId, email(authentication), eventId, request.email()));
    }

    @PutMapping("/{eventId}/collaborators/{userId}")
    public MasterCollaboratorResponse assignPhotographer(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String userId
    ) {
        String actorId = requireAdmin(authentication);
        return toResponse(collaboratorService.assignPhotographer(
                actorId, email(authentication), eventId, userId));
    }

    @DeleteMapping("/{eventId}/collaborators/{userId}")
    public void revokePhotographer(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String userId
    ) {
        String actorId = requireAdmin(authentication);
        collaboratorService.revokePhotographer(actorId, email(authentication), eventId, userId);
    }

    private String requireAdmin(Authentication authentication) {
        if (authentication == null || !adminAccessService.isAdmin(authentication)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Ones administrator access required");
        }
        return authentication.getName();
    }

    private static String email(Authentication authentication) {
        try {
            return AuthClaims.requireEmail(authentication);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static MasterCollaboratorResponse toResponse(
            MasterCollaboratorsRepository.Collaborator collaborator
    ) {
        return new MasterCollaboratorResponse(
                collaborator.eventId(),
                collaborator.userId(),
                collaborator.role(),
                collaborator.assignedAt(),
                null,
                null
        );
    }

    private static MasterCollaboratorResponse toResponse(
            MasterCollaboratorService.Photographer collaborator
    ) {
        return new MasterCollaboratorResponse(
                collaborator.eventId(),
                collaborator.userId(),
                collaborator.role(),
                collaborator.assignedAt(),
                collaborator.email(),
                collaborator.displayName()
        );
    }

    public record UpdateMasterEventRequest(
            boolean published,
            @NotBlank @Size(max = 120) String packageName,
            @NotBlank String packagePrice,
            @NotBlank @Pattern(regexp = "^[A-Za-z]{3}$") String packageCurrency,
            @Min(1) @Max(999999) int bibNumberMin,
            @Min(1) @Max(999999) int bibNumberMax
    ) {
    }

    public record MasterEventConfigurationResponse(
            String eventId,
            boolean published,
            Long revision,
            java.time.Instant salesCloseAt,
            String packageName,
            String packagePrice,
            String packageCurrency,
            Integer bibNumberMin,
            Integer bibNumberMax
    ) {
    }

    public record MasterCollaboratorResponse(
            String eventId,
            String userId,
            String role,
            java.time.Instant assignedAt,
            String email,
            String displayName
    ) {
    }

    public record AssignPhotographerRequest(
            @NotBlank @Email @Size(max = 254) String email
    ) {
    }

    public record MasterPhotoBackfillResponse(int enqueued, String nextCursor) {
    }

    public record ReviewMasterBibDetectionRequest(
            @jakarta.validation.constraints.Positive long revision,
            @NotBlank @Size(max = 30) String bibNumber,
            @NotBlank @Pattern(regexp = "^(MATCHABLE|IGNORED)$") String status
    ) {
    }

    public record MasterDetectionPage(List<MasterBibDetectionResponse> items, String nextCursor) {
    }

    public record MasterBibDetectionResponse(
            String detectionId,
            String masterEventId,
            String photoId,
            String bibNumber,
            String detectedBib,
            double confidence,
            String status,
            java.time.Instant capturedAt,
            long revision
    ) {
        static MasterBibDetectionResponse from(MasterBibDetection detection) {
            return new MasterBibDetectionResponse(
                    detection.detectionId(), detection.masterEventId(), detection.photoId(),
                    detection.bibNumber(), detection.detectedBib(), detection.confidence(),
                    detection.status(), detection.capturedAt(), detection.revision());
        }
    }
}
