package com.ones.api.application.photobatches.ports;

import java.util.Optional;

import com.ones.api.domain.photos.PhotoBatch;

public interface PhotoBatchesRepository {
    PhotoBatch create(PhotoBatch batch);

    Optional<PhotoBatch> findById(String batchId);

    boolean markQueued(String batchId, String expectedStatus, String updatedAt);

    boolean markCancelled(String batchId, String uploaderUserId, String updatedAt);
}
