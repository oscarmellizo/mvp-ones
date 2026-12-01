package com.ones.api.application.collections.ports;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.ones.api.domain.collections.Collection;
import com.ones.api.domain.collections.CollectionMember;

public interface CollectionMembersRepository {
    boolean add(Collection collection, CollectionMember member);
    CollectionMember save(CollectionMember member);
    boolean transition(Collection collection, CollectionMember current, CollectionMember next);
    boolean acceptInvitation(Collection collection, CollectionMember pending, String userId, Instant now);
    Optional<CollectionMember> find(String collectionId, String memberKey);
    Optional<CollectionMember> findByCollectionAndUser(String collectionId, String userId);
    Optional<CollectionMember> findByCollectionAndEmail(String collectionId, String email);
    List<CollectionMember> listByCollection(String collectionId, int limit);
    PageResult<CollectionMember> pagePendingByInviteeEmail(
            String email,
            int limit,
            String nextToken
    );

    default PageResult<CollectionMember> pageByCollection(
            String collectionId,
            int limit,
            String nextToken
    ) {
        return new PageResult<>(listByCollection(collectionId, limit), null);
    }

    default PageResult<CollectionMember> pageByUser(
            String userId,
            int limit,
            String nextToken
    ) {
        return new PageResult<>(listByUser(userId, limit), null);
    }

    default List<CollectionMember> findByCollectionAndUserIds(
            String userId,
            List<String> collectionIds
    ) {
        if (userId == null || userId.isBlank() || collectionIds == null || collectionIds.isEmpty()) {
            return List.of();
        }
        return collectionIds.stream()
                .map(id -> findByCollectionAndUser(id, "USER#" + userId).orElse(null))
                .filter(java.util.Objects::nonNull)
                .toList();
    }
    List<CollectionMember> listByUser(String userId, int limit);
    void remove(Collection collection, CollectionMember member);

    default void deleteByCollectionId(String collectionId) {
    }

    default boolean transferOwnership(
            Collection collection,
            String newOwnerId,
            CollectionMember formerOwnerMembership
    ) {
        return false;
    }

    record PageResult<T>(List<T> items, String nextToken) {}
}
