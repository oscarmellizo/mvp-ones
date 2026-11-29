package com.ones.api.application.collections;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ones.api.application.collections.ports.CollectionFavoritesRepository;
import com.ones.api.application.collections.ports.CollectionMembersRepository;
import com.ones.api.application.collections.ports.CollectionsRepository;
import com.ones.api.application.invitations.email.InvitationEmailService;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.collections.Collection;
import com.ones.api.domain.collections.CollectionMember;
import com.ones.api.domain.collections.CollectionType;

class CollectionServiceFavoritesTest {
    private final CollectionsRepository collections = mock(CollectionsRepository.class);
    private final CollectionMembersRepository members = mock(CollectionMembersRepository.class);
    private final CollectionFavoritesRepository favorites = mock(CollectionFavoritesRepository.class);
    private CollectionService service;

    @BeforeEach
    void setUp() {
        service = new CollectionService(
                collections,
                members,
                mock(UsersRepository.class),
                mock(CollectionJoinTokenService.class),
                mock(InvitationEmailService.class),
                Clock.systemUTC());
        service.setFavoritesRepository(favorites);
    }

    @Test
    void favoriteWritesArePersonalAndRequireCurrentCollectionAccess() {
        Collection collection = collection();
        when(collections.findById("collection-1")).thenReturn(Optional.of(collection));
        when(members.find("collection-1", "USER#member-1"))
                .thenReturn(Optional.of(acceptedMember()));

        service.setFavorite("member-1", "collection-1", true);
        service.setFavorite("member-1", "collection-1", true);

        verify(favorites, org.mockito.Mockito.times(2))
                .add("member-1", "collection-1");
        verify(favorites, never()).add("owner-1", "collection-1");
    }

    @Test
    void favoriteRejectsUsersWithoutCollectionAccess() {
        when(collections.findById("collection-1"))
                .thenReturn(Optional.of(collection()));
        when(members.find("collection-1", "USER#outsider"))
                .thenReturn(Optional.empty());

        assertThrows(
                CollectionForbiddenException.class,
                () -> service.setFavorite("outsider", "collection-1", true));
        verify(favorites, never()).add("outsider", "collection-1");
    }

    @Test
    void leavingCollectionRemovesTheUsersFavorite() {
        when(collections.findById("collection-1"))
                .thenReturn(Optional.of(collection()));
        when(members.find("collection-1", "USER#member-1"))
                .thenReturn(Optional.of(acceptedMember()));

        service.leave("member-1", "collection-1");

        verify(members).remove(collection(), acceptedMember());
        verify(favorites).remove("member-1", "collection-1");
    }

    @Test
    void paginatedHomeMergesOwnedAndMemberCollectionsWithoutRepeatingItems() {
        Collection owned = collection("collection-1", "owner-1");
        Collection shared = collection("collection-2", "someone-else");
        Collection laterShared = collection("collection-3", "another-owner");
        when(collections.pageByOwnerId("owner-1", 2, null))
                .thenReturn(new CollectionsRepository.PageResult(List.of(owned), null));
        when(members.pageByUser("owner-1", 1, null))
                .thenReturn(new CollectionMembersRepository.PageResult<>(
                        List.of(acceptedMember("collection-2", "owner-1")),
                        "member-cursor"));
        when(members.pageByUser("owner-1", 2, "member-cursor"))
                .thenReturn(new CollectionMembersRepository.PageResult<>(
                        List.of(acceptedMember("collection-3", "owner-1")),
                        null));
        when(collections.findByIds(List.of("collection-2"))).thenReturn(List.of(shared));
        when(collections.findByIds(List.of("collection-3"))).thenReturn(List.of(laterShared));
        when(favorites.findCollectionIds("owner-1", List.of("collection-1", "collection-2")))
                .thenReturn(Set.of("collection-2"));
        when(favorites.findCollectionIds("owner-1", List.of("collection-3")))
                .thenReturn(Set.of());

        CollectionService.CollectionListPage first =
                service.listPage("owner-1", 2, null);
        CollectionService.CollectionListPage second =
                service.listPage("owner-1", 2, first.nextToken());

        assertEquals(
                List.of("collection-1", "collection-2"),
                first.items().stream().map(item -> item.collection().id()).toList());
        assertEquals(List.of(false, true),
                first.items().stream().map(CollectionService.CollectionListItem::favorite).toList());
        assertNotNull(first.nextToken());
        assertEquals(List.of("collection-3"),
                second.items().stream().map(item -> item.collection().id()).toList());
    }

    private static Collection collection() {
        return collection("collection-1", "owner-1");
    }

    private static Collection collection(String id, String ownerId) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return new Collection(
                id, ownerId, "Family", null, CollectionType.FAMILY,
                null, null, now, now, false, null, false, null);
    }

    private static CollectionMember acceptedMember() {
        return acceptedMember("collection-1", "member-1");
    }

    private static CollectionMember acceptedMember(String collectionId, String userId) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return new CollectionMember(
                collectionId, "USER#" + userId, userId, userId + "@example.com",
                CollectionMember.Status.ACCEPTED, "owner-1", now, now);
    }
}
