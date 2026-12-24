package com.ones.api.adapters.inbound.rest.professionalprofiles;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;

import com.ones.api.adapters.inbound.rest.AuthClaims;
import com.ones.api.application.professionalprofiles.ProfessionalProfilesService;
import com.ones.api.application.professionalprofiles.ProfessionalAssetsService;
import com.ones.api.domain.professionalprofiles.Organization;
import com.ones.api.domain.professionalprofiles.OrganizationMembership;
import com.ones.api.domain.professionalprofiles.EventProfessionalAssociation;
import com.ones.api.domain.professionalprofiles.ProfessionalProfile;
import com.ones.api.domain.professionalprofiles.ProfessionalRole;

@RestController
public class ProfessionalProfilesController {
    private final ProfessionalProfilesService service;
    private final ProfessionalAssetsService assets;

    public ProfessionalProfilesController(
            ProfessionalProfilesService service,
            ProfessionalAssetsService assets
    ) {
        this.service = service;
        this.assets = assets;
    }

    @GetMapping("/v1/users/me/professional-profiles")
    public List<ProfessionalProfileResponse> listPersonal(Authentication authentication) {
        return service.listPersonalProfiles(authentication.getName()).stream().map(this::toView).toList();
    }

    @PutMapping("/v1/users/me/professional-profiles/{role}")
    public ProfessionalProfileResponse savePersonal(
            Authentication authentication,
            @PathVariable String role,
            @Valid @RequestBody ProfileRequest request
    ) {
        return toView(service.savePersonalProfile(authentication.getName(), ProfessionalRole.fromPath(role),
                request.active(), request.displayName(), request.description(), request.offerings(),
                request.website(), request.phoneNumbers(), request.socialLinks(), request.imageKeys()));
    }

    @PostMapping("/v1/professional-profile-images/presign")
    public ProfessionalAssetsService.PresignedProfileImage presignProfileImage(
            Authentication authentication,
            @Valid @RequestBody ProfileImageUploadRequest request
    ) {
        return assets.presignUpload(authentication.getName(), request.ownerType(), request.ownerId(),
                ProfessionalRole.fromPath(request.role()), request.filename(), request.contentType(),
                request.sizeBytes());
    }

    @PostMapping("/v1/organizations")
    public ResponseEntity<Organization> createOrganization(
            Authentication authentication,
            @Valid @RequestBody CreateOrganizationRequest request
    ) {
        Organization created = service.createOrganization(authentication.getName(), request.displayName());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/v1/organizations/me")
    public OrganizationViewPageResponse myOrganizations(
            Authentication authentication,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String nextToken
    ) {
        var page = service.listMyOrganizations(authentication.getName(), limit, nextToken);
        return new OrganizationViewPageResponse(page.items().stream().map(view ->
                new OrganizationViewResponse(view.organization(), view.owner(),
                        view.profiles().stream().map(this::toView).toList())).toList(), page.nextToken());
    }

    @GetMapping("/v1/organizations/{organizationId}/members")
    public com.ones.api.domain.professionalprofiles.OrganizationMembershipPage members(
            Authentication authentication,
            @PathVariable String organizationId,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String nextToken
    ) {
        return service.listOrganizationMembers(authentication.getName(), organizationId, limit, nextToken);
    }

    @PostMapping("/v1/organizations/{organizationId}/members")
    public ResponseEntity<OrganizationMembership> addMember(
            Authentication authentication,
            @PathVariable String organizationId,
            @Valid @RequestBody AddOrganizationMemberRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                service.addOrganizationMember(authentication.getName(), organizationId, request.email()));
    }

    @DeleteMapping("/v1/organizations/{organizationId}/members/{userId}")
    public ResponseEntity<Void> removeMember(
            Authentication authentication,
            @PathVariable String organizationId,
            @PathVariable String userId
    ) {
        service.removeOrganizationMember(authentication.getName(), organizationId, userId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/v1/organizations/{organizationId}/professional-profiles/{role}")
    public ProfessionalProfileResponse saveOrganizationProfile(
            Authentication authentication,
            @PathVariable String organizationId,
            @PathVariable String role,
            @Valid @RequestBody ProfileRequest request
    ) {
        return toView(service.saveOrganizationProfile(authentication.getName(), organizationId, ProfessionalRole.fromPath(role),
                request.active(), request.displayName(), request.description(), request.offerings(),
                request.website(), request.phoneNumbers(), request.socialLinks(), request.imageKeys()));
    }

    @GetMapping("/v1/events/{eventId}/professionals/lookup")
    public ProfessionalProfilesService.ProviderChoicePage lookup(
            Authentication authentication,
            @PathVariable String eventId,
            @jakarta.validation.constraints.Email @jakarta.validation.constraints.NotBlank @RequestParam("email") String email,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String nextToken
    ) {
        return service.lookupProviders(authentication.getName(), AuthClaims.requireEmail(authentication),
                eventId, email, limit, nextToken);
    }

    @GetMapping("/v1/events/{eventId}/professionals")
    public List<EventProfessionalResponse> listEvent(
            Authentication authentication,
            @PathVariable String eventId
    ) {
        return service.listEventProfessionals(authentication.getName(), AuthClaims.requireEmail(authentication), eventId)
                .stream().map(view -> new EventProfessionalResponse(
                        view.association(), toView(view.profile()), view.organization(), view.ownerName())).toList();
    }

    @PostMapping("/v1/events/{eventId}/professionals")
    public ResponseEntity<?> addProvider(
            Authentication authentication,
            @PathVariable String eventId,
            @Valid @RequestBody AddProviderRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.addProvider(
                authentication.getName(), AuthClaims.requireEmail(authentication), eventId,
                request.email(), request.ownerType(), request.ownerId(), ProfessionalRole.fromPath(request.role())));
    }

    @DeleteMapping("/v1/events/{eventId}/professionals/{associationKey}")
    public ResponseEntity<Void> removeProvider(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String associationKey
    ) {
        service.removeProvider(authentication.getName(), AuthClaims.requireEmail(authentication), eventId, associationKey);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/v1/users/me/professional-notifications")
    public List<ProfessionalNotificationResponse> notifications(Authentication authentication) {
        return service.listNotifications(authentication.getName()).stream()
                .map(view -> new ProfessionalNotificationResponse(
                        view.association().eventId(),
                        view.association().associationKey(),
                        view.association().ownerType(),
                        view.association().ownerId(),
                        view.association().role(),
                        view.association().assignedBy(),
                        view.association().notifiedUserId(),
                        view.association().assignedAt(),
                        view.eventTitle()))
                .toList();
    }

    private ProfessionalProfileResponse toView(ProfessionalProfile profile) {
        return new ProfessionalProfileResponse(
                profile.ownerType(), profile.ownerId(), profile.role(), profile.active(),
                profile.displayName(), profile.description(), profile.offerings(), profile.website(),
                profile.phoneNumbers(), profile.socialLinks(), profile.imageKeys(),
                profile.imageKeys().stream().map(assets::presignView).toList(),
                profile.updatedAt(), profile.version());
    }

    public record ProfileRequest(
            boolean active,
            @Size(max = 120) String displayName,
            @Size(max = 4000) String description,
            @Size(max = 2000) String offerings,
            @Size(max = 2048) String website,
            @Size(max = 5) List<@Size(max = 64) String> phoneNumbers,
            @Size(max = 10) List<@Size(max = 2048) String> socialLinks,
            @Size(max = 12) List<@Size(max = 512) String> imageKeys
    ) {}

    public record ProfileImageUploadRequest(
            @NotBlank String ownerType,
            @NotBlank String ownerId,
            @NotBlank String role,
            @NotBlank @Size(max = 255) String filename,
            @NotBlank String contentType,
            @jakarta.validation.constraints.Positive long sizeBytes
    ) {}

    public record ProfessionalProfileResponse(
            String ownerType,
            String ownerId,
            ProfessionalRole role,
            boolean active,
            String displayName,
            String description,
            String offerings,
            String website,
            List<String> phoneNumbers,
            List<String> socialLinks,
            List<String> imageKeys,
            List<String> imageUrls,
            java.time.Instant updatedAt,
            long version
    ) {}

    public record OrganizationViewResponse(Organization organization, boolean owner, List<ProfessionalProfileResponse> profiles) {}
    public record OrganizationViewPageResponse(List<OrganizationViewResponse> items, String nextToken) {}
    public record EventProfessionalResponse(
            EventProfessionalAssociation association,
            ProfessionalProfileResponse profile,
            Organization organization,
            String ownerName
    ) {}

    public record CreateOrganizationRequest(@NotBlank @Size(max = 120) String displayName) {}

    public record AddOrganizationMemberRequest(@NotBlank @Email String email) {}

    public record AddProviderRequest(
            @NotBlank @Email String email,
            @NotBlank String ownerType,
            @NotBlank String ownerId,
            @NotBlank String role
    ) {}

    public record ProfessionalNotificationResponse(
            String eventId,
            String associationKey,
            String ownerType,
            String ownerId,
            ProfessionalRole role,
            String assignedBy,
            String notifiedUserId,
            java.time.Instant assignedAt,
            String eventTitle
    ) {}
}
