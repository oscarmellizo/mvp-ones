package com.ones.api.adapters.inbound.rest.masterevents;

import java.time.Instant;
import java.util.List;

import com.ones.api.domain.masterevents.MasterPackageRequest;

public record MasterPackageRequestResponse(
        String requestId,
        String masterEventId,
        String cloneEventId,
        String requesterId,
        List<String> bibNumbers,
        String status,
        String packageName,
        String packagePrice,
        String packageCurrency,
        Instant createdAt,
        Instant updatedAt,
        long revision,
        String rejectionReason
) {

    public static MasterPackageRequestResponse from(MasterPackageRequest request) {
        return new MasterPackageRequestResponse(
                request.requestId(),
                request.masterEventId(),
                request.cloneEventId(),
                request.requesterId(),
                request.bibNumbers(),
                request.status().name(),
                request.packageName(),
                request.packagePrice(),
                request.packageCurrency(),
                request.createdAt(),
                request.updatedAt(),
                request.revision(),
                request.rejectionReason());
    }
}
