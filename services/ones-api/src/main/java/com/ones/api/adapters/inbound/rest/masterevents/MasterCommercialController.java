package com.ones.api.adapters.inbound.rest.masterevents;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.ones.api.adapters.inbound.rest.AuthClaims;
import com.ones.api.application.masterevents.MasterPackageRequestService;
import com.ones.api.application.masterevents.MasterEventValidationException;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository.RequestPage;
import com.ones.api.domain.masterevents.MasterPackageRequest;

@RestController
@RequestMapping("/v1/events/{cloneEventId}/master-package-requests")
public class MasterCommercialController {

    private final MasterPackageRequestService requestService;

    public MasterCommercialController(MasterPackageRequestService requestService) {
        this.requestService = requestService;
    }

    @PostMapping
    public MasterPackageRequestResponse create(
            Authentication authentication,
            @PathVariable String cloneEventId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateRequest request
    ) {
        return MasterPackageRequestResponse.from(requestService.createRequest(
                requireActor(authentication),
                email(authentication),
                cloneEventId,
                request.bibNumbers(),
                idempotencyKey));
    }

    @GetMapping
    public RequestResponse list(
            Authentication authentication,
            @PathVariable String cloneEventId,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String cursor
    ) {
        RequestPage page = requestService.listForOwner(
                requireActor(authentication), cloneEventId, Math.max(1, Math.min(limit, 50)), decode(cursor));
        return new RequestResponse(
                page.items().stream().map(MasterPackageRequestResponse::from).toList(),
                encode(page.nextSortKey()));
    }

    @PutMapping("/{requestId}/bibs")
    public MasterPackageRequestResponse updateBibs(
            Authentication authentication,
            @PathVariable String cloneEventId,
            @PathVariable String requestId,
            @Valid @RequestBody UpdateBibsRequest request
    ) {
        return MasterPackageRequestResponse.from(requestService.updateBibNumbers(
                requireActor(authentication),
                email(authentication),
                cloneEventId,
                requestId,
                request.revision(),
                request.bibNumbers()));
    }

    private static String requireActor(Authentication authentication) {
        if (authentication == null || authentication.getName() == null || authentication.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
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

    public static String decode(String cursor) {
        if (cursor == null || cursor.isBlank()) return null;
        if (cursor.length() > 2048) throw new MasterEventValidationException("Cursor is too long");
        try {
            return new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalid) {
            throw new MasterEventValidationException("Cursor is invalid");
        }
    }

    public static String encode(String sortKey) {
        return sortKey == null ? null
                : Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(sortKey.getBytes(StandardCharsets.UTF_8));
    }

    public record CreateRequest(
            @NotEmpty @Size(min = 1, max = 1) java.util.List<@NotBlank @Size(max = 9) String> bibNumbers
    ) {
    }

    public record RequestResponse(java.util.List<MasterPackageRequestResponse> items, String nextCursor) {
    }

    public record UpdateBibsRequest(
            @jakarta.validation.constraints.Positive long revision,
            @NotEmpty @Size(min = 1, max = 1) java.util.List<@NotBlank @Size(max = 9) String> bibNumbers
    ) {
    }
}
