package com.ones.api.application.masterevents.ports;

import java.util.List;
import java.util.Optional;

import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterBibDetection;

public interface MasterDetectionRepository {
    Optional<MasterBibDetection> find(String detectionId);

    Page list(String masterEventId, String status, int limit, String cursor);

    boolean review(
            MasterBibDetection current,
            MasterBibDetection updated,
            MasterAuditEntry auditEntry
    );

    record Page(List<MasterBibDetection> items, String nextCursor) {
    }
}
