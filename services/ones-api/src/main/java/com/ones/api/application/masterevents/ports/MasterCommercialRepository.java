package com.ones.api.application.masterevents.ports;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterPackageRequest;

public interface MasterCommercialRepository {

    Optional<MasterPackageRequest> findRequest(String requestId);

    boolean createRequestWithAudit(MasterPackageRequest request, List<MasterAuditEntry> auditEntries);

    boolean transitionRequestWithAudit(
            MasterPackageRequest next,
            long expectedRevision,
            MasterPackageRequest.Status expectedStatus,
            List<MasterAuditEntry> auditEntries
    );

    boolean updatePendingBibsWithAudit(
            MasterPackageRequest next,
            long expectedRevision,
            List<MasterAuditEntry> auditEntries
    );

    RequestPage listByMasterAndStatus(
            String masterEventId,
            MasterPackageRequest.Status status,
            int limit,
            String afterSortKey
    );

    RequestPage listByOwnerAndClone(
            String requesterId,
            String cloneEventId,
            int limit,
            String afterSortKey
    );

    AuditPage listAudit(
            String masterEventId,
            AuditFilters filters,
            int limit,
            String afterSortKey,
            Instant fromAt,
            Instant toAt
    );

    record RequestPage(List<MasterPackageRequest> items, String nextSortKey) {
    }

    record AuditPage(List<MasterAuditEntry> items, String nextSortKey) {
    }

    record AuditFilters(String bibNumber, String actorEmail, String cloneEventId, String requestId, String photoId) {
    }
}
