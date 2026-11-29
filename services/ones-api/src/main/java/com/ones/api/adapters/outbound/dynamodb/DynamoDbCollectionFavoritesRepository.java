package com.ones.api.adapters.outbound.dynamodb;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.collections.ports.CollectionFavoritesRepository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.BatchGetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

@Repository
public class DynamoDbCollectionFavoritesRepository implements CollectionFavoritesRepository {
    private static final int MAX_BATCH_SIZE = 100;
    private static final int PAGE_LIMIT = 100;
    private static final int COLLECTION_SHARDS = 16;

    private final DynamoDbEnhancedClient enhancedClient;
    private final DynamoDbTable<DynamoCollectionFavoriteItem> table;
    private final Timer batchLookupTimer;

    public DynamoDbCollectionFavoritesRepository(
            DynamoDbEnhancedClient enhancedClient,
            MeterRegistry meterRegistry,
            @Value("${ones.dynamodb.collection-favorites-table-name:ones-collection-favorites}") String tableName
    ) {
        this.enhancedClient = enhancedClient;
        this.table = enhancedClient.table(
                tableName,
                TableSchema.fromBean(DynamoCollectionFavoriteItem.class));
        this.batchLookupTimer = Timer.builder("ones.collections.favorite_batch_lookup")
                .description("Time spent resolving favorite state for a page of collections")
                .register(meterRegistry);
    }

    @Override
    public void add(String userId, String collectionId) {
        requireKeys(userId, collectionId);
        DynamoCollectionFavoriteItem item = new DynamoCollectionFavoriteItem();
        item.setUserId(userId.trim());
        item.setCollectionId(collectionId.trim());
        item.setCollectionShardKey(collectionShardKey(collectionId, userId));
        item.setCreatedAt(Instant.now().toString());
        table.putItem(item);
    }

    @Override
    public void remove(String userId, String collectionId) {
        if (isBlank(userId) || isBlank(collectionId)) return;
        table.deleteItem(Key.builder()
                .partitionValue(userId.trim())
                .sortValue(collectionId.trim())
                .build());
    }

    @Override
    public Set<String> findCollectionIds(String userId, List<String> collectionIds) {
        if (isBlank(userId) || collectionIds == null || collectionIds.isEmpty()) {
            return Set.of();
        }

        LinkedHashSet<String> uniqueIds = new LinkedHashSet<>();
        collectionIds.stream()
                .filter(id -> !isBlank(id))
                .map(String::trim)
                .forEach(uniqueIds::add);
        if (uniqueIds.isEmpty()) return Set.of();

        long startedAt = System.nanoTime();
        try {
            List<String> ids = new ArrayList<>(uniqueIds);
            Set<String> favorites = new LinkedHashSet<>();
            for (int start = 0; start < ids.size(); start += MAX_BATCH_SIZE) {
                ReadBatch.Builder<DynamoCollectionFavoriteItem> batch =
                        ReadBatch.builder(DynamoCollectionFavoriteItem.class)
                                .mappedTableResource(table);
                ids.subList(start, Math.min(start + MAX_BATCH_SIZE, ids.size()))
                        .forEach(id -> batch.addGetItem(Key.builder()
                                .partitionValue(userId.trim())
                                .sortValue(id)
                                .build()));
                enhancedClient.batchGetItem(BatchGetItemEnhancedRequest.builder()
                                .readBatches(batch.build())
                                .build())
                        .resultsForTable(table)
                        .forEach(item -> favorites.add(item.getCollectionId()));
            }
            return Set.copyOf(favorites);
        } finally {
            batchLookupTimer.record(Duration.ofNanos(System.nanoTime() - startedAt));
        }
    }

    @Override
    public PageResult pageByUser(String userId, int limit, String nextToken) {
        if (isBlank(userId)) return new PageResult(List.of(), null);
        int pageSize = Math.min(Math.max(limit, 1), PAGE_LIMIT);
        QueryEnhancedRequest.Builder request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(userId.trim()).build()))
                .limit(pageSize)
                .scanIndexForward(false);
        if (!isBlank(nextToken)) {
            String collectionId = decodeCursor(nextToken, userId.trim());
            request.exclusiveStartKey(Map.of(
                    "userId", AttributeValue.fromS(userId.trim()),
                    "collectionId", AttributeValue.fromS(collectionId)));
        }

        Page<DynamoCollectionFavoriteItem> page = table.query(request.build())
                .iterator()
                .next();
        String cursor = null;
        Map<String, AttributeValue> lastKey = page.lastEvaluatedKey();
        if (lastKey != null && lastKey.get("collectionId") != null) {
            cursor = encodeCursor(userId.trim(), lastKey.get("collectionId").s());
        }
        return new PageResult(
                page.items().stream()
                        .map(DynamoCollectionFavoriteItem::getCollectionId)
                        .toList(),
                cursor);
    }

    private static String collectionShardKey(String collectionId, String userId) {
        int shard = Math.floorMod(userId.hashCode(), COLLECTION_SHARDS);
        return collectionId.trim() + "#" + String.format(java.util.Locale.ROOT, "%02d", shard);
    }

    private static String encodeCursor(String userId, String collectionId) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                (userId + "\n" + collectionId).getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeCursor(String token, String expectedUserId) {
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\n", 2);
            if (parts.length != 2 || !expectedUserId.equals(parts[0]) || isBlank(parts[1])) {
                throw new IllegalArgumentException("Favorite cursor does not match user");
            }
            return parts[1];
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid collection favorite cursor", e);
        }
    }

    private static void requireKeys(String userId, String collectionId) {
        if (isBlank(userId) || isBlank(collectionId)) {
            throw new IllegalArgumentException("userId and collectionId are required");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
