package com.ones.api.domain.masterevents;

import java.time.Instant;

public record MasterBibDetection(
        String detectionId,
        String masterEventId,
        String photoId,
        String bibNumber,
        String detectedBib,
        double confidence,
        String status,
        Instant capturedAt,
        long revision
) {
    public static final String REVIEW_REQUIRED = "REVIEW_REQUIRED";
    public static final String MATCHABLE = "MATCHABLE";
    public static final String IGNORED = "IGNORED";
}
