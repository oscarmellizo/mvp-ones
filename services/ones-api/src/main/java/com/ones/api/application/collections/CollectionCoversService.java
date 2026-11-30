package com.ones.api.application.collections;

import java.util.Optional;

import org.springframework.stereotype.Service;

import com.ones.api.application.events.EventCoversService;
import com.ones.api.application.events.EventCoversService.AcceptCoverResult;
import com.ones.api.application.events.EventCoversService.GenerateCoverResult;
import com.ones.api.application.events.EventCoversService.PresignUploadResult;
import com.ones.api.application.events.EventCoversService.PresignedUrlResult;
import com.ones.api.domain.collections.Collection;

@Service
public class CollectionCoversService {
    private final EventCoversService covers;
    private final CollectionService collections;

    public CollectionCoversService(EventCoversService covers, CollectionService collections) {
        this.covers = covers;
        this.collections = collections;
    }

    public GenerateCoverResult generatePreview(
            String ownerId,
            String name,
            String description,
            String type,
            String size
    ) {
        return covers.generateCollectionPreview(ownerId, name, description, type, size);
    }

    public AcceptCoverResult accept(String ownerId, String coverId) {
        return covers.accept(ownerId, coverId);
    }

    public void cancel(String ownerId, String coverId) {
        covers.cancel(ownerId, coverId);
    }

    public PresignUploadResult presignUpload(String userId, String collectionId, String contentType) {
        collections.get(userId, collectionId);
        return covers.presignCollectionUpload(collectionId, contentType);
    }

    public Collection setFromUpload(String userId, String collectionId, String uploadKey) {
        Collection current = collections.get(userId, collectionId);
        String coverKey = covers.setCollectionCoverFromUpload(collectionId, uploadKey);
        return collections.update(
                userId, collectionId, current.name(), current.description(), coverKey);
    }

    public Collection setFromReservation(
            String userId,
            String collectionId,
            String reservationId
    ) {
        Collection current = collections.get(userId, collectionId);
        String coverKey = covers.consumeReservationAndCopyToCollection(
                userId, reservationId, collectionId);
        return collections.update(
                userId, collectionId, current.name(), current.description(), coverKey);
    }

    public Collection setFromPhoto(String userId, String collectionId, String photoId) {
        Collection current = collections.get(userId, collectionId);
        String coverKey =
                covers.setCollectionCoverFromPhoto(userId, collectionId, photoId);
        return collections.update(
                userId, collectionId, current.name(), current.description(), coverKey);
    }

    public Optional<PresignedUrlResult> urlFor(Collection collection) {
        if (collection.coverKey() == null
                || !collection.coverKey().equals(
                        "colecciones/" + collection.id() + "/cover/cover.png")) {
            return Optional.empty();
        }
        return Optional.of(covers.getFinalCoverUrl(collection.coverKey()));
    }

    public Optional<PresignedUrlResult> url(String userId, String collectionId) {
        return urlFor(collections.get(userId, collectionId));
    }
}
