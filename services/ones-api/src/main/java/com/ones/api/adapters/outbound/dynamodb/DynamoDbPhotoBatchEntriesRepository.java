package com.ones.api.adapters.outbound.dynamodb;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.photobatches.ports.PhotoBatchEntriesRepository;
import com.ones.api.domain.photos.PhotoBatchEntry;
import com.ones.api.domain.photos.PhotoBatchEntryPage;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;

@Repository
public class DynamoDbPhotoBatchEntriesRepository implements PhotoBatchEntriesRepository {
    private final DynamoDbTable<DynamoPhotoBatchEntryItem> table;

    public DynamoDbPhotoBatchEntriesRepository(
            DynamoDbEnhancedClient enhancedClient,
            @Value("${ones.dynamodb.photo-batch-entries-table-name:ones-photo-batch-entries}") String tableName
    ) {
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoPhotoBatchEntryItem.class));
    }

    @Override
    public PhotoBatchEntryPage list(String batchId, int requestedLimit, String nextToken) {
        int limit = Math.max(1, Math.min(requestedLimit, 100));
        QueryEnhancedRequest.Builder request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(batchId).build()))
                .limit(limit)
                .scanIndexForward(true);
        if (nextToken != null && !nextToken.isBlank()) {
            request.exclusiveStartKey(Map.of(
                    "batchId", software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS(batchId),
                    "entryKey", software.amazon.awssdk.services.dynamodb.model.AttributeValue.fromS(decode(nextToken))));
        }
        var iterator = table.query(request.build()).iterator();
        if (!iterator.hasNext()) return new PhotoBatchEntryPage(List.of(), null);
        var page = iterator.next();
        List<PhotoBatchEntry> items = page.items().stream().map(item -> new PhotoBatchEntry(
                item.getEntryKey(), item.getPhotoId(), item.getOriginalFilename(),
                item.getStatus(), item.getReason(),
                item.getUpdatedAt() == null ? Instant.EPOCH : Instant.parse(item.getUpdatedAt())
        )).toList();
        String cursor = page.lastEvaluatedKey() == null ? null : encode(page.lastEvaluatedKey().get("entryKey").s());
        return new PhotoBatchEntryPage(items, cursor);
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        try {
            return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid photo batch cursor");
        }
    }
}
