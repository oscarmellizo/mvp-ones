package com.ones.api.adapters.inbound.rest.events;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ones.api.adapters.inbound.rest.AuthClaims;
import com.ones.api.application.photobatches.PhotoBatchService;
import com.ones.api.domain.photos.PhotoBatch;
import com.ones.api.domain.photos.PhotoBatchEntryPage;

@RestController
@RequestMapping("/v1/events/{eventId}/photo-batches")
public class EventPhotoBatchesController {
    private final PhotoBatchService service;

    public EventPhotoBatchesController(PhotoBatchService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<PhotoBatchService.MultipartUploadInfo> create(
            Authentication authentication,
            @PathVariable String eventId,
            @Valid @RequestBody CreatePhotoBatchRequest request
    ) {
        return ResponseEntity.status(201).body(service.createUpload(
                authentication.getName(), AuthClaims.requireEmail(authentication), eventId,
                request.filename(), request.compressedSizeBytes()));
    }

    @GetMapping("/{batchId}/parts/{partNumber}/presign")
    public PhotoBatchService.PresignedPart presignPart(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String batchId,
            @PathVariable @Min(1) int partNumber
    ) {
        return service.presignPart(authentication.getName(), AuthClaims.requireEmail(authentication),
                eventId, batchId, partNumber);
    }

    @PostMapping("/{batchId}/complete")
    public ResponseEntity<PhotoBatch> complete(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String batchId,
            @Valid @RequestBody CompletePhotoBatchRequest request
    ) {
        PhotoBatch result = service.completeUpload(
                authentication.getName(), AuthClaims.requireEmail(authentication), eventId, batchId,
                request.parts().stream().map(part -> new PhotoBatchService.PartTag(part.partNumber(), part.etag())).toList());
        return ResponseEntity.accepted().body(result);
    }

    @GetMapping("/{batchId}")
    public PhotoBatch status(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String batchId
    ) {
        return service.getStatus(authentication.getName(), AuthClaims.requireEmail(authentication), eventId, batchId);
    }

    @GetMapping("/{batchId}/entries")
    public PhotoBatchEntryPage entries(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String batchId,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String nextToken
    ) {
        return service.listEntries(authentication.getName(), AuthClaims.requireEmail(authentication),
                eventId, batchId, limit, nextToken);
    }

    @DeleteMapping("/{batchId}")
    public ResponseEntity<Void> cancel(
            Authentication authentication,
            @PathVariable String eventId,
            @PathVariable String batchId
    ) {
        service.abortUpload(authentication.getName(), AuthClaims.requireEmail(authentication), eventId, batchId);
        return ResponseEntity.noContent().build();
    }

    public record CreatePhotoBatchRequest(
            @NotBlank @Size(max = 255) String filename,
            @Positive long compressedSizeBytes
    ) {}

    public record MultipartPart(@Min(1) int partNumber, @NotBlank String etag) {}

    public record CompletePhotoBatchRequest(@NotEmpty List<@Valid MultipartPart> parts) {}
}
