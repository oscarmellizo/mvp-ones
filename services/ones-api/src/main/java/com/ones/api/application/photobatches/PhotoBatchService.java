package com.ones.api.application.photobatches;

import java.net.URL;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ones.api.application.events.GetEventUseCase;
import com.ones.api.application.photos.PhotosService;
import com.ones.api.application.photobatches.ports.PhotoBatchProcessingQueue;
import com.ones.api.application.photobatches.ports.PhotoBatchEntriesRepository;
import com.ones.api.application.photobatches.ports.PhotoBatchesRepository;
import com.ones.api.application.professionalprofiles.ProfessionalProfilesService;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.photos.PhotoBatch;
import com.ones.api.domain.photos.PhotoBatchEntryPage;
import com.ones.api.domain.photos.PhotoOrigin;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListPartsRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedUploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

@Service
public class PhotoBatchService {
    public static final long MAX_COMPRESSED_BYTES = 500_000_000L;
    public static final long PART_SIZE_BYTES = 10_000_000L;
    public static final int MAX_PARTS = 50;
    private static final Duration PART_URL_TTL = Duration.ofMinutes(30);

    private final PhotoBatchesRepository batches;
    private final PhotoBatchEntriesRepository entries;
    private final PhotoBatchProcessingQueue queue;
    private final GetEventUseCase getEventUseCase;
    private final ProfessionalProfilesService professionalProfiles;
    private final PhotosService photosService;
    private final S3Client s3;
    private final S3Presigner s3Presigner;
    private final Clock clock;
    private final String stagingBucket;

    public PhotoBatchService(
            PhotoBatchesRepository batches,
            PhotoBatchEntriesRepository entries,
            PhotoBatchProcessingQueue queue,
            GetEventUseCase getEventUseCase,
            ProfessionalProfilesService professionalProfiles,
            PhotosService photosService,
            S3Client s3,
            S3Presigner s3Presigner,
            Clock clock,
            @Value("${ones.s3.photo-batches.staging-bucket:}") String stagingBucket
    ) {
        this.batches = batches;
        this.entries = entries;
        this.queue = queue;
        this.getEventUseCase = getEventUseCase;
        this.professionalProfiles = professionalProfiles;
        this.photosService = photosService;
        this.s3 = s3;
        this.s3Presigner = s3Presigner;
        this.clock = clock;
        this.stagingBucket = stagingBucket;
    }

    public MultipartUploadInfo createUpload(
            String userId,
            String email,
            String eventId,
            String filename,
            long compressedSizeBytes
    ) {
        Event event = getEventUseCase.execute(userId, email, eventId);
        validateZipName(filename);
        if (compressedSizeBytes <= 0 || compressedSizeBytes > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException("ZIP size must be between 1 byte and 500 MB");
        }
        if (stagingBucket == null || stagingBucket.isBlank()) {
            throw new IllegalStateException("Photo batch staging bucket is not configured");
        }
        String batchId = UUID.randomUUID().toString();
        String objectKey = "photo-batches/" + event.getEventId() + "/" + batchId + "/upload.zip";
        Instant now = Instant.now(clock);
        boolean professionalUploader = professionalProfiles
                .isProfessionalPhotographerForEvent(userId, event.getEventId());
        String uploadId = s3.createMultipartUpload(CreateMultipartUploadRequest.builder()
                .bucket(stagingBucket)
                .key(objectKey)
                .contentType("application/zip")
                .metadata(Map.of("batch-id", batchId, "event-id", event.getEventId()))
                .build()).uploadId();
        try {
            PhotoBatch batch = new PhotoBatch(batchId, event.getEventId(), userId, objectKey, uploadId,
                    sanitizeFilename(filename), compressedSizeBytes, professionalUploader, "UPLOADING",
                    0, 0, 0, 0, null, now, now);
            batches.create(batch);
        } catch (RuntimeException e) {
            abortUpload(objectKey, uploadId);
            throw e;
        }
        int partCount = (int) ((compressedSizeBytes + PART_SIZE_BYTES - 1) / PART_SIZE_BYTES);
        return new MultipartUploadInfo(batchId, uploadId, objectKey, PART_SIZE_BYTES, partCount,
                now.plus(Duration.ofHours(24)));
    }

    public PresignedPart presignPart(
            String userId,
            String email,
            String eventId,
            String batchId,
            int partNumber
    ) {
        PhotoBatch batch = requireOwnedBatch(userId, email, eventId, batchId);
        if (!"UPLOADING".equals(batch.status())) {
            throw new IllegalArgumentException("Photo batch is no longer accepting parts");
        }
        int expectedPartCount = (int) ((batch.compressedSizeBytes() + PART_SIZE_BYTES - 1) / PART_SIZE_BYTES);
        if (partNumber < 1 || partNumber > expectedPartCount || partNumber > MAX_PARTS) {
            throw new IllegalArgumentException("Invalid multipart part number");
        }
        UploadPartRequest uploadPartRequest = UploadPartRequest.builder()
                .bucket(stagingBucket)
                .key(batch.objectKey())
                .uploadId(batch.multipartUploadId())
                .partNumber(partNumber)
                .build();
        PresignedUploadPartRequest signed = s3Presigner.presignUploadPart(
                UploadPartPresignRequest.builder()
                        .signatureDuration(PART_URL_TTL)
                        .uploadPartRequest(uploadPartRequest)
                        .build());
        return new PresignedPart(partNumber, signed.url().toString(), Instant.now(clock).plus(PART_URL_TTL));
    }

    public PhotoBatch completeUpload(
            String userId,
            String email,
            String eventId,
            String batchId,
            List<PartTag> completedParts
    ) {
        PhotoBatch batch = requireOwnedBatch(userId, email, eventId, batchId);
        if ("CANCELLED".equals(batch.status()) || "FAILED".equals(batch.status())) {
            throw new IllegalArgumentException("Photo batch is not completable");
        }
        if ("UPLOADING".equals(batch.status())) {
            completeS3Upload(batch, completedParts);
            batches.markQueued(batch.batchId(), "UPLOADING", Instant.now(clock).toString());
        }
        PhotoBatch queued = batches.findById(batchId).orElseThrow();
        if ("QUEUED".equals(queued.status()) || "PROCESSING".equals(queued.status())) {
            queue.enqueue(new PhotoBatchProcessingQueue.Job(
                    queued.batchId(), queued.eventId(), queued.uploaderUserId(), queued.objectKey()));
        }
        return batches.findById(batchId).orElse(queued);
    }

    public void abortUpload(String userId, String email, String eventId, String batchId) {
        PhotoBatch batch = requireOwnedBatch(userId, email, eventId, batchId);
        if ("UPLOADING".equals(batch.status())) {
            batches.markCancelled(batchId, userId, Instant.now(clock).toString());
            abortUpload(batch.objectKey(), batch.multipartUploadId());
        }
    }

    public PhotoBatch getStatus(String userId, String email, String eventId, String batchId) {
        getEventUseCase.execute(userId, email, eventId);
        PhotoBatch batch = batches.findById(batchId).orElseThrow(() -> new IllegalArgumentException("Photo batch not found"));
        if (!eventId.equals(batch.eventId())) throw new IllegalArgumentException("Photo batch not found");
        Event event = getEventUseCase.execute(userId, email, eventId);
        if (!batch.uploaderUserId().equals(userId) && !event.getOwnerId().equals(userId)) {
            throw new com.ones.api.application.events.EventForbiddenException(eventId);
        }
        return batch;
    }

    public PhotoBatchEntryPage listEntries(
            String userId, String email, String eventId, String batchId, int limit, String nextToken
    ) {
        getStatus(userId, email, eventId, batchId);
        return entries.list(batchId, limit, nextToken);
    }

    public PhotoBatch getInternalStatus(String batchId) {
        return batches.findById(batchId)
                .orElseThrow(() -> new IllegalArgumentException("Photo batch not found"));
    }

    public PhotosService.PhotoRecoveryResult registerExtractedPhoto(
            String batchId,
            String eventId,
            String photoId,
            String s3KeyOriginal,
            Instant createdAt,
            String originalFilename
    ) {
        PhotoBatch batch = batches.findById(batchId)
                .orElseThrow(() -> new IllegalArgumentException("Photo batch not found"));
        if (!eventId.equals(batch.eventId())
                || !("PROCESSING".equals(batch.status()) || "QUEUED".equals(batch.status()))) {
            throw new IllegalArgumentException("Photo batch is not processing");
        }
        String expectedKey = "eventos/" + eventId + "/guests/" + batch.uploaderUserId()
                + "/private/" + photoId + ".jpg";
        if (!expectedKey.equals(s3KeyOriginal)) {
            throw new IllegalArgumentException("Batch photo key does not match uploader and event");
        }
        PhotoOrigin origin = batch.professionalUploader() ? PhotoOrigin.PROFESSIONAL : PhotoOrigin.STANDARD;
        return photosService.recoverOrphanedPhotoInternal(
                eventId, photoId, s3KeyOriginal, createdAt, originalFilename, origin);
    }

    private void completeS3Upload(PhotoBatch batch, List<PartTag> requestedParts) {
        HeadObjectResponse existingObject = headObjectIfPresent(batch.objectKey());
        if (existingObject != null) {
            if (!batch.batchId().equals(existingObject.metadata().get("batch-id"))) {
                throw new IllegalStateException("Staging object metadata does not match batch");
            }
            if (existingObject.contentLength() == null || existingObject.contentLength() != batch.compressedSizeBytes()) {
                throw new IllegalArgumentException("Uploaded ZIP size does not match declared size");
            }
            return;
        }

        if (requestedParts == null || requestedParts.isEmpty() || requestedParts.size() > MAX_PARTS) {
            throw new IllegalArgumentException("Multipart parts are required");
        }
        List<PartTag> sorted = requestedParts.stream()
                .sorted(Comparator.comparingInt(PartTag::partNumber))
                .toList();
        for (int index = 0; index < sorted.size(); index++) {
            if (sorted.get(index).partNumber() != index + 1
                    || sorted.get(index).etag() == null || sorted.get(index).etag().isBlank()) {
                throw new IllegalArgumentException("Multipart parts must be contiguous and include ETags");
            }
        }
        List<software.amazon.awssdk.services.s3.model.Part> storedParts = s3.listParts(ListPartsRequest.builder()
                .bucket(stagingBucket)
                .key(batch.objectKey())
                .uploadId(batch.multipartUploadId())
                .build()).parts();
        if (storedParts.size() != sorted.size()) {
            throw new IllegalArgumentException("Uploaded multipart parts do not match request");
        }
        long totalBytes = 0;
        for (int index = 0; index < storedParts.size(); index++) {
            var stored = storedParts.get(index);
            PartTag submitted = sorted.get(index);
            if (stored.partNumber() != submitted.partNumber() || !sameEtag(stored.eTag(), submitted.etag())) {
                throw new IllegalArgumentException("Multipart part validation failed");
            }
            totalBytes += stored.size();
            if (index < storedParts.size() - 1 && stored.size() < 5_000_000L) {
                throw new IllegalArgumentException("Non-final multipart parts must be at least 5 MB");
            }
        }
        if (totalBytes != batch.compressedSizeBytes() || totalBytes > MAX_COMPRESSED_BYTES) {
            throw new IllegalArgumentException("Uploaded ZIP size does not match declared size");
        }
        List<CompletedPart> completeParts = sorted.stream()
                .map(part -> CompletedPart.builder().partNumber(part.partNumber()).eTag(part.etag()).build())
                .toList();
        try {
            s3.completeMultipartUpload(CompleteMultipartUploadRequest.builder()
                    .bucket(stagingBucket)
                    .key(batch.objectKey())
                    .uploadId(batch.multipartUploadId())
                    .multipartUpload(CompletedMultipartUpload.builder().parts(completeParts).build())
                    .build());
        } catch (S3Exception e) {
            HeadObjectResponse recovered = headObjectIfPresent(batch.objectKey());
            if (recovered == null || !batch.batchId().equals(recovered.metadata().get("batch-id"))) throw e;
        }
    }

    private PhotoBatch requireOwnedBatch(String userId, String email, String eventId, String batchId) {
        getEventUseCase.execute(userId, email, eventId);
        PhotoBatch batch = batches.findById(batchId).orElseThrow(() -> new IllegalArgumentException("Photo batch not found"));
        if (!eventId.equals(batch.eventId()) || !userId.equals(batch.uploaderUserId())) {
            throw new com.ones.api.application.events.EventForbiddenException(eventId);
        }
        return batch;
    }

    private HeadObjectResponse headObjectIfPresent(String key) {
        try {
            return s3.headObject(HeadObjectRequest.builder().bucket(stagingBucket).key(key).build());
        } catch (S3Exception e) {
            if (e.statusCode() == 404 || "NotFound".equals(
                    e.awsErrorDetails() == null ? null : e.awsErrorDetails().errorCode())) return null;
            throw e;
        }
    }

    private void abortUpload(String key, String uploadId) {
        try {
            s3.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                    .bucket(stagingBucket).key(key).uploadId(uploadId).build());
        } catch (RuntimeException ignored) {
            // S3 lifecycle also aborts incomplete uploads if the client disappears.
        }
    }

    private static boolean sameEtag(String left, String right) {
        return normalizeEtag(left).equals(normalizeEtag(right));
    }

    private static String normalizeEtag(String etag) {
        String value = etag.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static void validateZipName(String filename) {
        if (filename == null || !filename.toLowerCase().endsWith(".zip")) {
            throw new IllegalArgumentException("A .zip file is required");
        }
    }

    private static String sanitizeFilename(String filename) {
        String normalized = filename.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String base = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        if (base.isBlank()) throw new IllegalArgumentException("ZIP filename is required");
        return base.length() > 255 ? base.substring(base.length() - 255) : base;
    }

    public record MultipartUploadInfo(
            String batchId, String uploadId, String objectKey, long partSizeBytes,
            int partCount, Instant partUrlExpiresAt
    ) {}

    public record PresignedPart(int partNumber, String url, Instant expiresAt) {}

    public record PartTag(int partNumber, String etag) {}
}
