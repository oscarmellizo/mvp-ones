package com.ones.api.application.photobatches.ports;

public interface PhotoBatchProcessingQueue {
    void enqueue(Job job);

    record Job(String batchId, String eventId, String uploaderUserId, String objectKey) {}
}
