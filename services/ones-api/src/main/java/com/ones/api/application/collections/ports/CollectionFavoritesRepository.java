package com.ones.api.application.collections.ports;

import java.util.List;
import java.util.Set;

public interface CollectionFavoritesRepository {
    void add(String userId, String collectionId);

    void remove(String userId, String collectionId);

    Set<String> findCollectionIds(String userId, List<String> collectionIds);

    PageResult pageByUser(String userId, int limit, String nextToken);

    record PageResult(List<String> collectionIds, String nextToken) {}
}
