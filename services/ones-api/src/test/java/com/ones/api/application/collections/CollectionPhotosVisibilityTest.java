package com.ones.api.application.collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.ones.api.application.events.ports.ObjectStorage;
import com.ones.api.application.events.ports.ObjectStoragePresigner;
import com.ones.api.application.photos.CloudFrontSignedUrlService;
import com.ones.api.application.photos.PhotosService;
import com.ones.api.application.photos.ShortPhotoShareLinkService;
import com.ones.api.application.photos.ports.PhotoLikesRepository;
import com.ones.api.application.photos.ports.PhotoProcessingQueue;
import com.ones.api.application.photos.ports.PhotosRepository;
import com.ones.api.domain.photos.Photo;
import com.ones.api.domain.photos.PhotoOwner;

class CollectionPhotosVisibilityTest {
    private static final String COLLECTION_ID = "family-1";
    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");

    @Test
    void uploadedCollectionPhotosAreSharedAutomatically() {
        CollectionService collections = mock(CollectionService.class);
        PhotosRepository photos = mock(PhotosRepository.class);
        PhotoProcessingQueue queue = mock(PhotoProcessingQueue.class);
        PhotoLikesRepository likes = mock(PhotoLikesRepository.class);
        ObjectStoragePresigner presigner = mock(ObjectStoragePresigner.class);
        ObjectStorage storage = mock(ObjectStorage.class);
        CloudFrontSignedUrlService cdn = mock(CloudFrontSignedUrlService.class);
        when(photos.completeUpload(any(Photo.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        CollectionPhotosService service = service(
                collections, photos, likes, queue, presigner, storage, cdn);

        Photo uploaded = service.complete(
                "owner-1",
                "owner@example.com",
                "Preferred Owner",
                COLLECTION_ID,
                "photo-1",
                NOW,
                "colecciones/family-1/guests/owner-1/private/photo-1.jpg");

        assertTrue(uploaded.isShared());
        assertEquals("owner-1", uploaded.getSharedByUserId());
        assertEquals("Preferred Owner", uploaded.getSharedByName());
        verify(queue).enqueue(any());
    }

    @Test
    void otherCollectionMembersOnlySeeSharedPhotos() {
        CollectionService collections = mock(CollectionService.class);
        PhotosRepository photos = mock(PhotosRepository.class);
        PhotoLikesRepository likes = mock(PhotoLikesRepository.class);
        CloudFrontSignedUrlService cdn = mock(CloudFrontSignedUrlService.class);
        Photo privatePhoto = photo("private-1", "owner-1", false);
        Photo sharedPhoto = photo("shared-1", "owner-1", true);
        when(photos.listByOwner(PhotoOwner.collection(COLLECTION_ID), 20, null))
                .thenReturn(new PhotosRepository.PageResult<>(
                        List.of(sharedPhoto, privatePhoto), null));
        when(likes.likedPhotoIds(anyString(), anySet())).thenReturn(Set.of());
        when(cdn.signForParticipants(anyString())).thenAnswer(invocation ->
                new CloudFrontSignedUrlService.SignedUrlResult(
                        "https://cdn.example/" + invocation.getArgument(0), NOW));

        CollectionPhotosService service = new CollectionPhotosService(
                collections,
                photos,
                likes,
                mock(PhotoProcessingQueue.class),
                mock(ObjectStoragePresigner.class),
                mock(ObjectStorage.class),
                cdn,
                mock(ShortPhotoShareLinkService.class),
                Clock.fixed(NOW, ZoneOffset.UTC),
                "photos",
                15);

        PhotosService.ListPage ownerPage =
                service.list("owner-1", COLLECTION_ID, 20, null, "all", null);
        PhotosService.ListPage otherMemberPage =
                service.list("member-2", COLLECTION_ID, 20, null, "all", null);

        assertEquals(2, ownerPage.items().size());
        assertEquals(Set.of(false, true),
                ownerPage.items().stream().map(PhotosService.ListItem::shared)
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(List.of("shared-1"),
                otherMemberPage.items().stream().map(PhotosService.ListItem::photoId).toList());
        assertEquals(true, otherMemberPage.items().get(0).shared());
    }

    @Test
    void unsharingAutoSharedPhotoWithPrivateStorageKeyDoesNotCopyObjectToItself() {
        CollectionService collections = mock(CollectionService.class);
        PhotosRepository photos = mock(PhotosRepository.class);
        ObjectStorage storage = mock(ObjectStorage.class);
        PhotoLikesRepository likes = mock(PhotoLikesRepository.class);
        PhotoProcessingQueue queue = mock(PhotoProcessingQueue.class);
        ObjectStoragePresigner presigner = mock(ObjectStoragePresigner.class);
        CloudFrontSignedUrlService cdn = mock(CloudFrontSignedUrlService.class);
        Photo photo = photo("photo-1", "owner-1", false);
        Photo autoSharedPhoto = new Photo(
                photo.getPhotoId(),
                photo.getOwner(),
                photo.getGuestId(),
                photo.getCreatedAt(),
                photo.getUploadedAt(),
                photo.getStatus(),
                photo.getS3KeyOriginal(),
                photo.getS3KeyMedium(),
                photo.getS3KeySmall(),
                photo.getOwnerName(),
                "owner-1",
                "Preferred Owner",
                true,
                0,
                null,
                null,
                null);
        when(photos.findById("photo-1")).thenReturn(java.util.Optional.of(autoSharedPhoto));
        when(photos.updateVisibility(any(Photo.class), any(Photo.class))).thenReturn(true);
        CollectionPhotosService service =
                service(collections, photos, likes, queue, presigner, storage, cdn);

        service.unshare("owner-1", COLLECTION_ID, List.of("photo-1"));

        ArgumentCaptor<Photo> updated = ArgumentCaptor.forClass(Photo.class);
        verify(photos).updateVisibility(eq(autoSharedPhoto), updated.capture());
        assertFalse(updated.getValue().isShared());
        verify(storage, never()).copy(anyString(), anyString(), anyString(), anyString());
        verify(storage, never()).delete(anyString(), anyString());
    }

    private static CollectionPhotosService service(
            CollectionService collections,
            PhotosRepository photos,
            PhotoLikesRepository likes,
            PhotoProcessingQueue queue,
            ObjectStoragePresigner presigner,
            ObjectStorage storage,
            CloudFrontSignedUrlService cdn) {
        return new CollectionPhotosService(
                collections,
                photos,
                likes,
                queue,
                presigner,
                storage,
                cdn,
                mock(ShortPhotoShareLinkService.class),
                Clock.fixed(NOW, ZoneOffset.UTC),
                "photos",
                15);
    }

    private static Photo photo(String photoId, String ownerId, boolean shared) {
        String prefix = shared
                ? "colecciones/" + COLLECTION_ID + "/shared/" + photoId
                : "colecciones/" + COLLECTION_ID + "/guests/" + ownerId + "/private/" + photoId;
        return new Photo(
                photoId,
                PhotoOwner.collection(COLLECTION_ID),
                ownerId,
                NOW,
                NOW,
                "ready",
                prefix + ".jpg",
                prefix + "_m.jpg",
                prefix + "_s.jpg",
                "Preferred Owner",
                shared ? ownerId : null,
                shared ? "Preferred Owner" : null,
                shared,
                0,
                null,
                null,
                null);
    }
}
