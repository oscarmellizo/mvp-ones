package com.ones.api.application.photobatches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.ones.api.application.events.GetEventUseCase;
import com.ones.api.application.photos.PhotosService;
import com.ones.api.application.photobatches.ports.PhotoBatchEntriesRepository;
import com.ones.api.application.photobatches.ports.PhotoBatchProcessingQueue;
import com.ones.api.application.photobatches.ports.PhotoBatchesRepository;
import com.ones.api.application.professionalprofiles.ProfessionalProfilesService;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.photos.PhotoBatch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

@ExtendWith(MockitoExtension.class)
class PhotoBatchServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Mock private PhotoBatchesRepository batches;
    @Mock private PhotoBatchEntriesRepository entries;
    @Mock private PhotoBatchProcessingQueue queue;
    @Mock private GetEventUseCase getEvent;
    @Mock private ProfessionalProfilesService profiles;
    @Mock private PhotosService photos;
    @Mock private S3Client s3;
    @Mock private S3Presigner presigner;

    private PhotoBatchService service;

    @BeforeEach
    void setUp() {
        service = new PhotoBatchService(
                batches, entries, queue, getEvent, profiles, photos, s3, presigner,
                Clock.fixed(NOW, ZoneOffset.UTC), "staging-bucket");
        when(getEvent.execute("uploader-1", "uploader@example.com", "event-1"))
                .thenReturn(event("event-1", "owner-1"));
    }

    @Test
    void rejectsNonZipAndOversizedFilesBeforeStartingS3MultipartUpload() {
        assertThrows(IllegalArgumentException.class, () -> service.createUpload(
                "uploader-1", "uploader@example.com", "event-1", "photos.tar", 100));
        assertThrows(IllegalArgumentException.class, () -> service.createUpload(
                "uploader-1", "uploader@example.com", "event-1", "photos.zip",
                PhotoBatchService.MAX_COMPRESSED_BYTES + 1));
        verify(s3, never()).createMultipartUpload(any(CreateMultipartUploadRequest.class));
    }

    @Test
    void createsBoundedMultipartUploadAndPersistsProfessionalProvenance() {
        when(profiles.isProfessionalPhotographerForEvent("uploader-1", "event-1"))
                .thenReturn(true);
        when(s3.createMultipartUpload(any(CreateMultipartUploadRequest.class)))
                .thenReturn(CreateMultipartUploadResponse.builder().uploadId("upload-1").build());
        when(batches.create(any(PhotoBatch.class))).thenAnswer(call -> call.getArgument(0));

        var result = service.createUpload(
                "uploader-1", "uploader@example.com", "event-1",
                "folder\\party.zip", 10_000_001);

        assertEquals(2, result.partCount());
        assertEquals(PhotoBatchService.PART_SIZE_BYTES, result.partSizeBytes());
        assertEquals(NOW.plusSeconds(24 * 60 * 60), result.partUrlExpiresAt());
        ArgumentCaptor<PhotoBatch> batchCaptor = ArgumentCaptor.forClass(PhotoBatch.class);
        verify(batches).create(batchCaptor.capture());
        PhotoBatch batch = batchCaptor.getValue();
        assertEquals("party.zip", batch.originalFilename());
        assertEquals(true, batch.professionalUploader());
        assertEquals("photo-batches/event-1/" + result.batchId() + "/upload.zip",
                batch.objectKey());
        verify(s3).createMultipartUpload(any(CreateMultipartUploadRequest.class));
    }

    @Test
    void rejectsForeignUploaderBeforePresigningOrAbortingBatch() {
        PhotoBatch batch = new PhotoBatch(
                "batch-1", "event-1", "another-user", "photo-batches/event-1/batch-1/upload.zip",
                "upload-1", "photos.zip", 100, false, "UPLOADING",
                0, 0, 0, 0, null, NOW, NOW);
        when(batches.findById("batch-1")).thenReturn(Optional.of(batch));

        assertThrows(RuntimeException.class, () -> service.presignPart(
                "uploader-1", "uploader@example.com", "event-1", "batch-1", 1));
        verify(presigner, never()).presignUploadPart(any(UploadPartPresignRequest.class));
    }

    private static Event event(String eventId, String ownerId) {
        return new Event(eventId, ownerId, NOW, "Event", "Objective", "Location", NOW, NOW,
                null, true, true, List.of(), "123456");
    }
}
