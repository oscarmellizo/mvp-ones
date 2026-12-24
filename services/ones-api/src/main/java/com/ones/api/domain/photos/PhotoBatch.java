package com.ones.api.domain.photos;

import java.time.Instant;
import com.fasterxml.jackson.annotation.JsonIgnore;

public record PhotoBatch(
        String batchId,
        String eventId,
        String uploaderUserId,
        String objectKey,
        @JsonIgnore String multipartUploadId,
        String originalFilename,
        long compressedSizeBytes,
        boolean professionalUploader,
        String status,
        int acceptedCount,
        int skippedCount,
        int failedCount,
        int totalEntries,
        String errorSummary,
        Instant createdAt,
        Instant updatedAt
) {
}
