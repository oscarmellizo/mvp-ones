package com.ones.api.adapters.inbound.rest.collections;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ones.api.application.collections.CollectionCoversService;
import com.ones.api.application.events.EventCoversService;

@RestController
@RequestMapping("/v1/collections")
public class CollectionCoversController {
    private final CollectionCoversService covers;

    public CollectionCoversController(CollectionCoversService covers) {
        this.covers = covers;
    }

    @PostMapping("/covers/generate")
    public EventCoversService.GenerateCoverResult generate(
            Authentication authentication,
            @Valid @RequestBody GenerateCollectionCoverRequest request
    ) {
        return covers.generatePreview(
                authentication.getName(),
                request.name(),
                request.description(),
                request.type(),
                request.size());
    }

    @PostMapping("/covers/{coverId}/accept")
    public EventCoversService.AcceptCoverResult accept(
            Authentication authentication,
            @PathVariable String coverId
    ) {
        return covers.accept(authentication.getName(), coverId);
    }

    @PostMapping("/covers/{coverId}/cancel")
    public ResponseEntity<Void> cancel(
            Authentication authentication,
            @PathVariable String coverId
    ) {
        covers.cancel(authentication.getName(), coverId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/cover-url")
    public ResponseEntity<EventCoversService.PresignedUrlResult> coverUrl(
            Authentication authentication,
            @PathVariable String id
    ) {
        return covers.url(authentication.getName(), id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/cover/uploads:presign")
    public EventCoversService.PresignUploadResult presignUpload(
            Authentication authentication,
            @PathVariable String id,
            @Valid @RequestBody PresignCollectionCoverUploadRequest request
    ) {
        return covers.presignUpload(authentication.getName(), id, request.contentType());
    }

    @PutMapping("/{id}/cover")
    public ResponseEntity<EventCoversService.PresignedUrlResult> setCover(
            Authentication authentication,
            @PathVariable String id,
            @Valid @RequestBody SetCollectionCoverRequest request
    ) {
        String userId = authentication.getName();
        switch (request.source().trim().toLowerCase()) {
            case "upload" -> covers.setFromUpload(userId, id, request.uploadKey());
            case "reservation" -> covers.setFromReservation(userId, id, request.reservationId());
            case "photo" -> covers.setFromPhoto(userId, id, request.photoId());
            default -> throw new IllegalArgumentException("Unsupported collection cover source");
        }
        return covers.url(userId, id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    public record GenerateCollectionCoverRequest(
            @NotBlank String name,
            String description,
            @NotBlank String type,
            String size
    ) {}

    public record PresignCollectionCoverUploadRequest(
            @NotBlank @Pattern(regexp = "(?i)image/(png|jpeg|jpg)") String contentType
    ) {}

    public record SetCollectionCoverRequest(
            @NotBlank @Pattern(regexp = "(?i)upload|reservation|photo") String source,
            String uploadKey,
            String reservationId,
            String photoId
    ) {}
}
