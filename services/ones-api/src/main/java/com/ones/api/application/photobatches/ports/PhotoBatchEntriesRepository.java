package com.ones.api.application.photobatches.ports;

import com.ones.api.domain.photos.PhotoBatchEntryPage;

public interface PhotoBatchEntriesRepository {
    PhotoBatchEntryPage list(String batchId, int limit, String nextToken);
}
