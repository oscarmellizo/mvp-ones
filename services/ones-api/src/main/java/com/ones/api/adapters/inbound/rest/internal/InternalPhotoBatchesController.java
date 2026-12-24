package com.ones.api.adapters.inbound.rest.internal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;

import com.ones.api.application.photobatches.PhotoBatchService;
import com.ones.api.application.photos.PhotosWsPublisher;

@RestController
@RequestMapping("/internal/photo-batches")
public class InternalPhotoBatchesController {
    private final PhotoBatchService service;
    private final PhotosWsPublisher photosWsPublisher;

    public InternalPhotoBatchesController(PhotoBatchService service, PhotosWsPublisher photosWsPublisher) {
        this.service = service;
        this.photosWsPublisher = photosWsPublisher;
    }

    @PostMapping("/{batchId}/events/{eventId}/photos/{photoId}/recover")
    public BatchPhotoRecoveryResponse recover(
            @PathVariable String batchId,
            @PathVariable String eventId,
            @PathVariable String photoId,
            @Valid @RequestBody BatchPhotoRecoveryRequest request
    ) {
        var result = service.registerExtractedPhoto(
                batchId, eventId, photoId, request.s3KeyOriginal(), request.createdAt(), request.originalFilename());
        return new BatchPhotoRecoveryResponse(
                result.photo().getPhotoId(), result.photo().getStatus(), result.processingQueued());
    }

    @PostMapping("/{batchId}/progress")
    public ResponseEntity<Void> publishProgress(@PathVariable String batchId) {
        var batch = service.getInternalStatus(batchId);
        photosWsPublisher.publishPhotoBatchProgress(
                batch.eventId(), batch.batchId(), batch.acceptedCount(), batch.skippedCount(),
                batch.failedCount(), batch.totalEntries(), batch.status());
        return ResponseEntity.noContent().build();
    }
}

record BatchPhotoRecoveryRequest(
        @NotBlank String s3KeyOriginal,
        @NotNull Instant createdAt,
        @NotBlank String originalFilename
) {}

record BatchPhotoRecoveryResponse(String photoId, String status, boolean processingQueued) {}
