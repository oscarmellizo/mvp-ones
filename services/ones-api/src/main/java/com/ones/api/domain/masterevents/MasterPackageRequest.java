package com.ones.api.domain.masterevents;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record MasterPackageRequest(
        String requestId,
        String masterEventId,
        String cloneEventId,
        String requesterId,
        List<String> bibNumbers,
        Status status,
        String packageName,
        String packagePrice,
        String packageCurrency,
        Instant createdAt,
        Instant updatedAt,
        long revision,
        String rejectionReason,
        String idempotencyFingerprint
) {

    public MasterPackageRequest {
        Objects.requireNonNull(requestId);
        Objects.requireNonNull(masterEventId);
        Objects.requireNonNull(cloneEventId);
        Objects.requireNonNull(requesterId);
        bibNumbers = List.copyOf(bibNumbers);
        Objects.requireNonNull(status);
        Objects.requireNonNull(packageName);
        Objects.requireNonNull(packagePrice);
        Objects.requireNonNull(packageCurrency);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(updatedAt);
        Objects.requireNonNull(idempotencyFingerprint);
        if (bibNumbers.isEmpty() || bibNumbers.size() > 10) {
            throw new IllegalArgumentException("A request must contain between 1 and 10 bib numbers");
        }
        if (revision < 1) throw new IllegalArgumentException("Revision must be positive");
    }

    public MasterPackageRequest transition(Status nextStatus, String reason, Instant now) {
        if (status != Status.PENDING) {
            throw new IllegalStateException("Only pending requests can transition");
        }
        if (nextStatus == Status.PENDING) {
            throw new IllegalArgumentException("A request cannot transition to its current status");
        }
        return new MasterPackageRequest(
                requestId, masterEventId, cloneEventId, requesterId, bibNumbers,
                nextStatus, packageName, packagePrice, packageCurrency,
                createdAt, now, revision + 1, reason, idempotencyFingerprint);
    }

    public MasterPackageRequest withBibNumbers(List<String> nextBibNumbers, Instant now) {
        if (status != Status.PENDING) {
            throw new IllegalStateException("Only pending requests can change bib numbers");
        }
        return new MasterPackageRequest(
                requestId, masterEventId, cloneEventId, requesterId, nextBibNumbers,
                status, packageName, packagePrice, packageCurrency,
                createdAt, now, revision + 1, rejectionReason, idempotencyFingerprint);
    }

    public enum Status {
        PENDING,
        APPROVED,
        REJECTED
    }
}
