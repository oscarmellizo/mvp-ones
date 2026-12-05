package com.ones.api.application.masterevents.ports;

public interface MasterPhotoAnalysisQueue {
    void enqueue(Job job);

    record Job(String masterEventId, String photoId, String s3KeyOriginal, String capturedAt) {
    }
}
