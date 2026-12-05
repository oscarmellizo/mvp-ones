package com.ones.api.application.masterevents;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.masterevents.ports.MasterPhotoAnalysisQueue;
import com.ones.api.application.photos.ports.PhotosRepository;
import com.ones.api.domain.events.Event;

@Service
public class MasterPhotoBackfillService {
    private final EventsRepository eventsRepository;
    private final PhotosRepository photosRepository;
    private final MasterPhotoAnalysisQueue analysisQueue;
    private final boolean rekognitionEnabled;

    public MasterPhotoBackfillService(
            EventsRepository eventsRepository,
            PhotosRepository photosRepository,
            MasterPhotoAnalysisQueue analysisQueue,
            @Value("${ones.master.rekognition-enabled:false}") boolean rekognitionEnabled
    ) {
        this.eventsRepository = eventsRepository;
        this.photosRepository = photosRepository;
        this.analysisQueue = analysisQueue;
        this.rekognitionEnabled = rekognitionEnabled;
    }

    public BackfillPage enqueueReadyPhotos(String masterEventId, int limit, String cursor) {
        if (!rekognitionEnabled) {
            throw new MasterEventConflictException("Master photo analysis is disabled for this environment");
        }
        Event master = eventsRepository.findById(masterEventId)
                .orElseThrow(() -> new MasterEventNotFoundException(masterEventId));
        if (master.getMode() != Event.Mode.MASTER || master.getMasterType() != Event.MasterEventType.RACE) {
            throw new MasterEventValidationException("Only Race Master Events support photo analysis");
        }
        var page = photosRepository.listByEventId(master.getEventId(), Math.max(1, Math.min(limit, 100)), cursor);
        int queued = 0;
        for (var photo : page.items()) {
            if (!"ready".equalsIgnoreCase(photo.getStatus())
                    || photo.getS3KeyOriginal() == null || photo.getS3KeyOriginal().isBlank()) {
                continue;
            }
            analysisQueue.enqueue(new MasterPhotoAnalysisQueue.Job(
                    master.getEventId(), photo.getPhotoId(), photo.getS3KeyOriginal(), photo.getCreatedAt().toString()));
            queued++;
        }
        return new BackfillPage(queued, page.nextToken());
    }

    public record BackfillPage(int enqueued, String nextCursor) {
    }
}
