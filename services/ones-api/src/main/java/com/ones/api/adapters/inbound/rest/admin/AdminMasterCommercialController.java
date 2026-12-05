package com.ones.api.adapters.inbound.rest.admin;

import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.ones.api.adapters.inbound.rest.AuthClaims;
import com.ones.api.adapters.inbound.rest.masterevents.MasterCommercialController;
import com.ones.api.adapters.inbound.rest.masterevents.MasterPackageRequestResponse;
import com.ones.api.application.admin.AdminAccessService;
import com.ones.api.application.masterevents.MasterPackageRequestService;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository.AuditPage;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository.RequestPage;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterPackageRequest;

@RestController
@RequestMapping("/v1/admin/master-events/{masterEventId}")
public class AdminMasterCommercialController {

    private final AdminAccessService adminAccessService;
    private final MasterPackageRequestService requestService;

    public AdminMasterCommercialController(
            AdminAccessService adminAccessService,
            MasterPackageRequestService requestService
    ) {
        this.adminAccessService = adminAccessService;
        this.requestService = requestService;
    }

    @GetMapping("/package-requests")
    public RequestResponse listRequests(
            Authentication authentication,
            @PathVariable String masterEventId,
            @RequestParam(defaultValue = "PENDING") MasterPackageRequest.Status status,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String cursor
    ) {
        requireAdmin(authentication);
        RequestPage page = requestService.listForAdmin(
                masterEventId, status, Math.max(1, Math.min(limit, 50)), MasterCommercialController.decode(cursor));
        return new RequestResponse(
                page.items().stream().map(MasterPackageRequestResponse::from).toList(),
                MasterCommercialController.encode(page.nextSortKey()));
    }

    @PostMapping("/package-requests/{requestId}/approve")
    public MasterPackageRequestResponse approve(
            Authentication authentication,
            @PathVariable String masterEventId,
            @PathVariable String requestId,
            @Valid @RequestBody TransitionRequest request
    ) {
        requireAdmin(authentication);
        return MasterPackageRequestResponse.from(requestService.transition(
                authentication.getName(), email(authentication), masterEventId, requestId,
                request.revision(), MasterPackageRequest.Status.APPROVED, null));
    }

    @PostMapping("/package-requests/{requestId}/reject")
    public MasterPackageRequestResponse reject(
            Authentication authentication,
            @PathVariable String masterEventId,
            @PathVariable String requestId,
            @Valid @RequestBody RejectRequest request
    ) {
        requireAdmin(authentication);
        return MasterPackageRequestResponse.from(requestService.transition(
                authentication.getName(), email(authentication), masterEventId, requestId,
                request.revision(), MasterPackageRequest.Status.REJECTED, request.reason()));
    }

    @GetMapping("/audit")
    public AuditResponse listAudit(
            Authentication authentication,
            @PathVariable String masterEventId,
            @RequestParam(required = false) String bibNumber,
            @RequestParam(required = false) String actorEmail,
            @RequestParam(required = false) String cloneEventId,
            @RequestParam(required = false) String requestId,
            @RequestParam(required = false) String photoId,
            @RequestParam(required = false) Instant fromAt,
            @RequestParam(required = false) Instant toAt,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String cursor
    ) {
        requireAdmin(authentication);
        AuditPage page = requestService.listAudit(
                masterEventId, bibNumber, actorEmail, cloneEventId, requestId, photoId,
                Math.max(1, Math.min(limit, 50)), MasterCommercialController.decode(cursor), fromAt, toAt);
        return new AuditResponse(page.items(), MasterCommercialController.encode(page.nextSortKey()));
    }

    private void requireAdmin(Authentication authentication) {
        if (authentication == null || !adminAccessService.isAdmin(authentication)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Ones administrator access required");
        }
    }

    private static String email(Authentication authentication) {
        try {
            return AuthClaims.requireEmail(authentication);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    public record TransitionRequest(@Positive long revision) {
    }

    public record RejectRequest(
            @Positive long revision,
            @NotBlank @Size(max = 500) String reason
    ) {
    }

    public record RequestResponse(List<MasterPackageRequestResponse> items, String nextCursor) {
    }

    public record AuditResponse(List<MasterAuditEntry> items, String nextCursor) {
    }
}
