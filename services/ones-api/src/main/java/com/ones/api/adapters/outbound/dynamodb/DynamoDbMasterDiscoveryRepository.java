package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.masterevents.ports.MasterDiscoveryRepository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

@Repository
public class DynamoDbMasterDiscoveryRepository implements MasterDiscoveryRepository {

    private static final int DISCOVERY_SHARDS = 16;
    private final DynamoDbTable<DynamoMasterDiscoveryItem> table;

    public DynamoDbMasterDiscoveryRepository(
            DynamoDbEnhancedClient enhancedClient,
            @Value("${ones.dynamodb.master-discovery-table-name:ones-master-discovery}") String tableName
    ) {
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoMasterDiscoveryItem.class));
    }

    @Override
    public Page listPublished(String type, int limit, String afterSortKey, Instant now) {
        int pageSize = Math.max(1, Math.min(limit, 50));
        List<Entry> candidates = new ArrayList<>();
        DynamoDbIndex<DynamoMasterDiscoveryItem> index = table.index("byDiscovery");
        for (int shard = 0; shard < DISCOVERY_SHARDS; shard++) {
            String partition = "MASTER#" + type + "#SHARD#" + shard;
            QueryConditional condition = afterSortKey == null || afterSortKey.isBlank()
                    ? QueryConditional.keyEqualTo(Key.builder().partitionValue(partition).build())
                    : QueryConditional.sortLessThan(Key.builder()
                            .partitionValue(partition).sortValue(afterSortKey).build());
            List<Entry> shardCandidates = new ArrayList<>(pageSize + 1);
            Map<String, software.amazon.awssdk.services.dynamodb.model.AttributeValue> lastKey = null;
            do {
                QueryEnhancedRequest.Builder request = QueryEnhancedRequest.builder()
                        .queryConditional(condition)
                        .limit(Math.max(1, pageSize + 1 - shardCandidates.size()))
                        .scanIndexForward(false);
                if (lastKey != null && !lastKey.isEmpty()) request.exclusiveStartKey(lastKey);
                var page = PageIterable.create(index.query(request.build())).iterator().next();
                page.items().stream()
                        .map(DynamoDbMasterDiscoveryRepository::toEntry)
                        .filter(entry -> entry.salesCloseAt() == null || entry.salesCloseAt().isAfter(now))
                        .forEach(shardCandidates::add);
                lastKey = page.lastEvaluatedKey();
            } while (shardCandidates.size() <= pageSize && lastKey != null && !lastKey.isEmpty());
            candidates.addAll(shardCandidates);
        }
        candidates.sort(Comparator.comparing(Entry::startAt).reversed()
                .thenComparing(Entry::eventId, Comparator.reverseOrder()));
        boolean hasMore = candidates.size() > pageSize;
        List<Entry> items = candidates.stream().limit(pageSize).toList();
        String next = hasMore && !items.isEmpty()
                ? String.format(Locale.ROOT, "%013d#%s",
                        items.get(items.size() - 1).startAt().toEpochMilli(),
                        items.get(items.size() - 1).eventId())
                : null;
        return new Page(items, next);
    }

    private static Entry toEntry(DynamoMasterDiscoveryItem item) {
        return new Entry(
                item.getEventId(),
                item.getType(),
                item.getTitle(),
                item.getDescription(),
                item.getLocation(),
                Instant.parse(item.getStartAt()),
                Instant.parse(item.getEndAt()),
                item.getRevision() == null ? 0L : item.getRevision(),
                item.getPackageName(),
                item.getPackagePrice(),
                item.getPackageCurrency(),
                item.getSalesCloseAt() == null ? null : Instant.parse(item.getSalesCloseAt()));
    }
}
