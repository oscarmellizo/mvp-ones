package com.ones.api.application.collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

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
    void onlyExplicitlySharedPhotosAreReturnedToOtherCollectionMembers() throws Exception {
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
