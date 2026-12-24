package com.ones.api.domain.photos;

import java.time.Instant;

public record PhotoBatchEntry(
        String entryKey,
        String photoId,
        String originalFilename,
        String status,
        String reason,
        Instant updatedAt
) {}
