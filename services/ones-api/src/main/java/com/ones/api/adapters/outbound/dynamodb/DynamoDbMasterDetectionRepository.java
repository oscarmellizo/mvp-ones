package com.ones.api.adapters.outbound.dynamodb;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.masterevents.ports.MasterDetectionRepository;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterBibDetection;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.Update;

@Repository
public class DynamoDbMasterDetectionRepository implements MasterDetectionRepository {
    private static final int SHARDS = 16;
    private final DynamoDbClient dynamo;
    private final String detectionTable;
    private final String auditTable;

    public DynamoDbMasterDetectionRepository(
            DynamoDbClient dynamo,
            @Value("${ones.dynamodb.master-detections-table-name:ones-master-detections}") String detectionTable,
            @Value("${ones.dynamodb.master-audit-table-name:ones-master-audit}") String auditTable
    ) {
        this.dynamo = dynamo;
        this.detectionTable = detectionTable;
        this.auditTable = auditTable;
    }

    @Override
    public Optional<MasterBibDetection> find(String detectionId) {
        if (detectionId == null || detectionId.isBlank()) return Optional.empty();
        Map<String, AttributeValue> item = dynamo.getItem(GetItemRequest.builder()
                .tableName(detectionTable)
                .key(Map.of("detectionId", s(detectionId)))
                .consistentRead(true)
                .build()).item();
        return item == null || item.isEmpty() ? Optional.empty() : Optional.of(toDomain(item));
    }

    @Override
    public Page list(String masterEventId, String status, int limit, String cursor) {
        Cursor decoded = decode(cursor);
        int shard = decoded == null ? 0 : decoded.shard();
        Map<String, AttributeValue> startKey = decoded == null ? null : decoded.startKey();
        List<MasterBibDetection> items = new ArrayList<>();
        while (shard < SHARDS && items.size() < limit) {
            String partition = "MASTER#" + masterEventId + "#STATUS#" + status + "#SHARD#" + shard;
            QueryRequest.Builder query = QueryRequest.builder()
                    .tableName(detectionTable)
                    .indexName("byMasterStatus")
                    .keyConditionExpression("gsi3pk = :pk")
                    .expressionAttributeValues(Map.of(":pk", s(partition)))
                    .scanIndexForward(false)
                    .limit(limit - items.size());
            if (startKey != null) query.exclusiveStartKey(startKey);
            var response = dynamo.query(query.build());
            response.items().stream().map(DynamoDbMasterDetectionRepository::toDomain).forEach(items::add);
            startKey = response.lastEvaluatedKey();
            if (startKey != null && !startKey.isEmpty()) break;
            shard++;
            startKey = null;
        }
        String next = null;
        if (startKey != null && !startKey.isEmpty()) {
            next = encode(shard, startKey);
        } else if (shard < SHARDS) {
            next = encode(shard, null);
        }
        return new Page(List.copyOf(items), next);
    }

    @Override
    public boolean review(MasterBibDetection current, MasterBibDetection updated, MasterAuditEntry auditEntry) {
        int shard = Math.floorMod(updated.detectionId().hashCode(), SHARDS);
        String bibPartition = "MASTER#" + updated.masterEventId() + "#BIB#"
                + updated.bibNumber() + "#SHARD#" + shard;
        String statusPartition = "MASTER#" + updated.masterEventId() + "#STATUS#"
                + updated.status() + "#SHARD#" + shard;
        Map<String, AttributeValue> values = Map.of(
                ":bib", s(updated.bibNumber()),
                ":status", s(updated.status()),
                ":next", n(updated.revision()),
                ":expected", n(current.revision()),
                ":currentStatus", s(current.status()),
                ":bibPartition", s(bibPartition),
                ":statusPartition", s(statusPartition),
                ":updatedAt", s(auditEntry.occurredAt().toString()));
        Map<String, AttributeValue> updateValues = new java.util.HashMap<>(values);
        updateValues.put(":masterEventId", s(current.masterEventId()));
        Update detectionUpdate = Update.builder()
                .tableName(detectionTable)
                .key(Map.of("detectionId", s(current.detectionId())))
                .updateExpression("SET bibNumber = :bib, #status = :status, revision = :next, "
                        + "gsi1pk = :bibPartition, gsi3pk = :statusPartition, updatedAt = :updatedAt")
                .conditionExpression("revision = :expected AND #status = :currentStatus "
                        + "AND masterEventId = :masterEventId")
                .expressionAttributeNames(Map.of("#status", "status"))
                .expressionAttributeValues(updateValues)
                .build();
        Put auditPut = Put.builder()
                .tableName(auditTable)
                .item(DynamoDbMasterCommercialRepository.auditItem(auditEntry))
                .conditionExpression("attribute_not_exists(auditId)")
                .build();
        try {
            dynamo.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(
                    TransactWriteItem.builder().update(detectionUpdate).build(),
                    TransactWriteItem.builder().put(auditPut).build()).build());
            return true;
        } catch (TransactionCanceledException conflict) {
            if (conflict.cancellationReasons() != null
                    && conflict.cancellationReasons().stream()
                            .anyMatch(reason -> "ConditionalCheckFailed".equals(reason.code()))) return false;
            throw conflict;
        }
    }

    private static MasterBibDetection toDomain(Map<String, AttributeValue> item) {
        return new MasterBibDetection(
                str(item, "detectionId"), str(item, "masterEventId"), str(item, "photoId"),
                str(item, "bibNumber"), str(item, "detectedBib"),
                item.get("confidence") == null ? 0 : Double.parseDouble(item.get("confidence").n()),
                str(item, "status"), Instant.parse(str(item, "capturedAt")),
                item.get("revision") == null ? 0 : Long.parseLong(item.get("revision").n()));
    }

    private static String encode(int shard, Map<String, AttributeValue> key) {
        String raw = Integer.toString(shard);
        if (key != null) raw += "\n" + str(key, "detectionId") + "\n" + str(key, "gsi3pk") + "\n" + str(key, "gsi3sk");
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) return null;
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\n", -1);
            int shard = Integer.parseInt(parts[0]);
            if (shard < 0 || shard >= SHARDS) throw new IllegalArgumentException();
            Map<String, AttributeValue> key = parts.length == 4
                    ? Map.of("detectionId", s(parts[1]), "gsi3pk", s(parts[2]), "gsi3sk", s(parts[3]))
                    : null;
            return new Cursor(shard, key);
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Invalid detection cursor");
        }
    }

    private static String str(Map<String, AttributeValue> item, String key) {
        return item.get(key) == null ? null : item.get(key).s();
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }

    private static AttributeValue n(long value) {
        return AttributeValue.fromN(Long.toString(value));
    }

    private record Cursor(int shard, Map<String, AttributeValue> startKey) {
    }
}
