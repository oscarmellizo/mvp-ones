package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterPackageRequest;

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
public class DynamoDbMasterCommercialRepository implements MasterCommercialRepository {

    private static final int SHARDS = 16;
    private static final int MAX_LIMIT = 50;
    private static final String REQUEST_INDEX = "byMasterStatus";
    private static final String OWNER_INDEX = "byOwnerClone";
    private static final DateTimeFormatter SORT_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSSSS'Z'")
                    .withZone(ZoneOffset.UTC);

    private final DynamoDbClient dynamoDbClient;
    private final String requestTable;
    private final String auditTable;
    private final String approvalTable;
    private final Timer requestWriteTimer;
    private final Timer requestListTimer;
    private final Timer auditQueryTimer;

    public DynamoDbMasterCommercialRepository(
            DynamoDbClient dynamoDbClient,
            MeterRegistry meterRegistry,
            @Value("${ones.dynamodb.master-requests-table-name:ones-master-requests}") String requestTable,
            @Value("${ones.dynamodb.master-audit-table-name:ones-master-audit}") String auditTable,
            @Value("${ones.dynamodb.master-approvals-table-name:ones-master-approvals}") String approvalTable
    ) {
        this.dynamoDbClient = dynamoDbClient;
        this.requestTable = requestTable;
        this.auditTable = auditTable;
        this.approvalTable = approvalTable;
        this.requestWriteTimer = Timer.builder("ones.master.commercial.request.write.latency")
                .register(meterRegistry);
        this.requestListTimer = Timer.builder("ones.master.commercial.request.list.latency")
                .register(meterRegistry);
        this.auditQueryTimer = Timer.builder("ones.master.audit.query.latency")
                .register(meterRegistry);
    }

    @Override
    public Optional<MasterPackageRequest> findRequest(String requestId) {
        var item = dynamoDbClient.getItem(GetItemRequest.builder()
                .tableName(requestTable)
                .key(Map.of("requestId", string(requestId)))
                .consistentRead(true)
                .build()).item();
        return item == null || item.isEmpty() ? Optional.empty() : Optional.of(toRequest(item));
    }

    @Override
    public boolean createRequestWithAudit(
            MasterPackageRequest request,
            List<MasterAuditEntry> auditEntries
    ) {
        return requestWriteTimer.record(() -> {
            List<TransactWriteItem> operations = new ArrayList<>(1 + auditEntries.size());
            operations.add(TransactWriteItem.builder().put(Put.builder()
                    .tableName(requestTable)
                    .item(requestItem(request))
                    .conditionExpression("attribute_not_exists(requestId)")
                    .build()).build());
            auditEntries.forEach(entry -> operations.add(auditPut(entry)));
            try {
                dynamoDbClient.transactWriteItems(TransactWriteItemsRequest.builder()
                        .transactItems(operations)
                        .build());
                return true;
            } catch (TransactionCanceledException conflict) {
                if (hasConditionalFailure(conflict)) return false;
                throw conflict;
            }
        });
    }

    @Override
    public boolean transitionRequestWithAudit(
            MasterPackageRequest next,
            long expectedRevision,
            MasterPackageRequest.Status expectedStatus,
            List<MasterAuditEntry> auditEntries
    ) {
        return requestWriteTimer.record(() -> transitionWithAudit(
                next, expectedRevision, expectedStatus, auditEntries));
    }

    @Override
    public boolean updatePendingBibsWithAudit(
            MasterPackageRequest next,
            long expectedRevision,
            List<MasterAuditEntry> auditEntries
    ) {
        return requestWriteTimer.record(() -> {
            Map<String, AttributeValue> values = Map.of(
                    ":bibs", AttributeValue.builder().ss(next.bibNumbers()).build(),
                    ":revision", number(next.revision()),
                    ":expectedRevision", number(expectedRevision),
                    ":updatedAt", string(SORT_TIME.format(next.updatedAt())),
                    ":pending", string(MasterPackageRequest.Status.PENDING.name()));
            List<TransactWriteItem> operations = new ArrayList<>(1 + auditEntries.size());
            operations.add(TransactWriteItem.builder().update(Update.builder()
                    .tableName(requestTable)
                    .key(Map.of("requestId", string(next.requestId())))
                    .updateExpression("SET bibNumbers = :bibs, revision = :revision, updatedAt = :updatedAt")
                    .conditionExpression("#status = :pending AND revision = :expectedRevision")
                    .expressionAttributeNames(Map.of("#status", "status"))
                    .expressionAttributeValues(values)
                    .build()).build());
            auditEntries.forEach(entry -> operations.add(auditPut(entry)));
            try {
                dynamoDbClient.transactWriteItems(TransactWriteItemsRequest.builder()
                        .transactItems(operations)
                        .build());
                return true;
            } catch (TransactionCanceledException conflict) {
                if (hasConditionalFailure(conflict)) return false;
                throw conflict;
            }
        });
    }

    private boolean transitionWithAudit(
            MasterPackageRequest next,
            long expectedRevision,
            MasterPackageRequest.Status expectedStatus,
            List<MasterAuditEntry> auditEntries
    ) {
        Map<String, AttributeValue> values = new HashMap<>();
        values.put(":nextStatus", string(next.status().name()));
        values.put(":expectedStatus", string(expectedStatus.name()));
        values.put(":expectedRevision", number(expectedRevision));
        values.put(":nextRevision", number(next.revision()));
        values.put(":updatedAt", string(SORT_TIME.format(next.updatedAt())));
        values.put(":masterStatus", string(masterStatusPartition(next.masterEventId(), next.status(),
                shard(next.requestId()))));
        values.put(":sortKey", string(requestSortKey(next.createdAt(), next.requestId())));
        values.put(":reason", next.rejectionReason() == null
                ? AttributeValue.builder().nul(true).build()
                : string(next.rejectionReason()));

        List<TransactWriteItem> operations = new ArrayList<>(1 + auditEntries.size());
        operations.add(TransactWriteItem.builder().update(Update.builder()
                .tableName(requestTable)
                .key(Map.of("requestId", string(next.requestId())))
                .updateExpression("SET #status = :nextStatus, revision = :nextRevision, "
                        + "updatedAt = :updatedAt, gsi1pk = :masterStatus, gsi1sk = :sortKey, "
                        + "rejectionReason = :reason")
                .conditionExpression("#status = :expectedStatus AND revision = :expectedRevision")
                .expressionAttributeNames(Map.of("#status", "status"))
                .expressionAttributeValues(values)
                .build()).build());
        if (next.status() == MasterPackageRequest.Status.APPROVED) {
            next.bibNumbers().forEach(bib -> operations.add(approvalPut(next, bib)));
        }
        auditEntries.forEach(entry -> operations.add(auditPut(entry)));
        try {
            dynamoDbClient.transactWriteItems(TransactWriteItemsRequest.builder()
                    .transactItems(operations)
                    .build());
            return true;
        } catch (TransactionCanceledException conflict) {
            if (hasConditionalFailure(conflict)) return false;
            throw conflict;
        }
    }

    @Override
    public RequestPage listByMasterAndStatus(
            String masterEventId,
            MasterPackageRequest.Status status,
            int limit,
            String afterSortKey
    ) {
        return requestListTimer.record(() -> listRequestShards(
                masterEventId, status, limit, afterSortKey));
    }

    private RequestPage listRequestShards(
            String masterEventId,
            MasterPackageRequest.Status status,
            int limit,
            String afterSortKey
    ) {
        int pageSize = clamp(limit);
        List<MasterPackageRequest> candidates = new ArrayList<>();
        for (int shard = 0; shard < SHARDS; shard++) {
            candidates.addAll(queryRequests(
                    REQUEST_INDEX, "gsi1pk", "gsi1sk",
                    masterStatusPartition(masterEventId, status, shard), afterSortKey, pageSize));
        }
        return requestPage(candidates, pageSize);
    }

    @Override
    public RequestPage listByOwnerAndClone(
            String requesterId,
            String cloneEventId,
            int limit,
            String afterSortKey
    ) {
        return requestListTimer.record(() -> {
            int pageSize = clamp(limit);
            List<MasterPackageRequest> candidates = new ArrayList<>();
            for (int shard = 0; shard < SHARDS; shard++) {
                candidates.addAll(queryRequests(
                        OWNER_INDEX, "gsi2pk", "gsi2sk",
                        ownerClonePartition(requesterId, cloneEventId, shard), afterSortKey, pageSize));
            }
            return requestPage(candidates, pageSize);
        });
    }

    private List<MasterPackageRequest> queryRequests(
            String index,
            String partitionAttribute,
            String sortAttribute,
            String partition,
            String afterSortKey,
            int limit
    ) {
        List<MasterPackageRequest> items = new ArrayList<>();
        Map<String, AttributeValue> lastKey = null;
        boolean hasAfterSortKey = afterSortKey != null && !afterSortKey.isBlank();
        do {
            String keyCondition = !hasAfterSortKey
                    ? "#pk = :pk"
                    : "#pk = :pk AND #sk < :after";
            Map<String, String> names = new HashMap<>();
            names.put("#pk", partitionAttribute);
            Map<String, AttributeValue> values = new HashMap<>();
            values.put(":pk", string(partition));
            if (hasAfterSortKey) {
                names.put("#sk", sortAttribute);
                values.put(":after", string(afterSortKey));
            }
            QueryRequest.Builder request = QueryRequest.builder()
                    .tableName(requestTable)
                    .indexName(index)
                    .keyConditionExpression(keyCondition)
                    .expressionAttributeNames(names)
                    .expressionAttributeValues(values)
                    .scanIndexForward(false)
                    .limit(Math.max(1, limit + 1 - items.size()));
            if (lastKey != null && !lastKey.isEmpty()) request.exclusiveStartKey(lastKey);
            var result = dynamoDbClient.query(request.build());
            result.items().stream().map(DynamoDbMasterCommercialRepository::toRequest).forEach(items::add);
            lastKey = result.lastEvaluatedKey();
        } while (items.size() <= limit && lastKey != null && !lastKey.isEmpty());
        return items;
    }

    private static RequestPage requestPage(List<MasterPackageRequest> candidates, int pageSize) {
        candidates.sort(Comparator.comparing(
                (MasterPackageRequest request) -> requestSortKey(request.createdAt(), request.requestId()))
                .reversed());
        boolean more = candidates.size() > pageSize;
        List<MasterPackageRequest> page = candidates.stream().limit(pageSize).toList();
        String next = more && !page.isEmpty()
                ? requestSortKey(page.get(page.size() - 1).createdAt(), page.get(page.size() - 1).requestId())
                : null;
        return new RequestPage(page, next);
    }

    @Override
    public AuditPage listAudit(
            String masterEventId,
            AuditFilters filters,
            int limit,
            String afterSortKey,
            Instant fromAt,
            Instant toAt
    ) {
        return auditQueryTimer.record(() -> listAuditPage(
                masterEventId, filters, limit, afterSortKey, fromAt, toAt));
    }

    private AuditPage listAuditPage(
            String masterEventId,
            AuditFilters filters,
            int limit,
            String afterSortKey,
            Instant fromAt,
            Instant toAt
    ) {
        int pageSize = clamp(limit);
        AuditIndex index = selectAuditIndex(masterEventId, filters);
        List<MasterAuditEntry> candidates = new ArrayList<>();
        for (int shard = 0; shard < SHARDS; shard++) {
            String partition = index.partition(shard);
            candidates.addAll(queryAuditShard(masterEventId, filters, index, partition,
                    afterSortKey, fromAt, toAt, pageSize));
        }
        candidates.sort(Comparator.comparing(
                (MasterAuditEntry entry) -> auditSortKey(entry.occurredAt(), entry.auditId()))
                .reversed());
        boolean more = candidates.size() > pageSize;
        List<MasterAuditEntry> page = candidates.stream().limit(pageSize).toList();
        String next = more && !page.isEmpty()
                ? auditSortKey(page.get(page.size() - 1).occurredAt(), page.get(page.size() - 1).auditId())
                : null;
        return new AuditPage(page, next);
    }

    private List<MasterAuditEntry> queryAuditShard(
            String masterEventId,
            AuditFilters filters,
            AuditIndex index,
            String partition,
            String afterSortKey,
            Instant fromAt,
            Instant toAt,
            int pageSize
    ) {
        List<MasterAuditEntry> valid = new ArrayList<>();
        Map<String, AttributeValue> lastKey = null;
        do {
            String condition = "#pk = :pk AND #sk BETWEEN :from AND :to";
            Map<String, String> names = Map.of("#pk", index.partitionAttribute(), "#sk", index.sortAttribute());
            Map<String, AttributeValue> values = new HashMap<>();
            values.put(":pk", string(partition));
            values.put(":from", string(fromAt == null
                    ? "0000-01-01T00:00:00.000000000Z#"
                    : SORT_TIME.format(fromAt) + "#"));
            String upperBound = toAt == null
                    ? "9999-12-31T23:59:59.999999999Z#~"
                    : SORT_TIME.format(toAt) + "#~";
            if (afterSortKey != null && afterSortKey.compareTo(upperBound) < 0) {
                upperBound = afterSortKey;
            }
            values.put(":to", string(upperBound));
            QueryRequest.Builder request = QueryRequest.builder()
                    .tableName(auditTable)
                    .indexName(index.indexName())
                    .keyConditionExpression(condition)
                    .expressionAttributeNames(names)
                    .expressionAttributeValues(values)
                    .scanIndexForward(false)
                    .limit(Math.max(1, Math.min(100, pageSize + 1 - valid.size())));
            if (lastKey != null && !lastKey.isEmpty()) request.exclusiveStartKey(lastKey);
            var result = dynamoDbClient.query(request.build());
            result.items().stream()
                    .map(DynamoDbMasterCommercialRepository::toAudit)
                    .filter(entry -> afterSortKey == null
                            || auditSortKey(entry.occurredAt(), entry.auditId()).compareTo(afterSortKey) < 0)
                    .filter(entry -> matches(entry, masterEventId, filters, fromAt, toAt))
                    .forEach(valid::add);
            lastKey = result.lastEvaluatedKey();
        } while (valid.size() <= pageSize && lastKey != null && !lastKey.isEmpty());
        return valid;
    }

    private static boolean matches(
            MasterAuditEntry entry,
            String masterEventId,
            AuditFilters filters,
            Instant fromAt,
            Instant toAt
    ) {
        if (!masterEventId.equals(entry.masterEventId())) return false;
        if (fromAt != null && entry.occurredAt().isBefore(fromAt)) return false;
        if (toAt != null && entry.occurredAt().isAfter(toAt)) return false;
        if (filters.bibNumber() != null && !filters.bibNumber().equals(entry.bibNumber())) return false;
        if (filters.actorEmail() != null
                && (entry.actorEmail() == null || !filters.actorEmail().equalsIgnoreCase(entry.actorEmail()))) {
            return false;
        }
        if (filters.cloneEventId() != null && !filters.cloneEventId().equals(entry.cloneEventId())) return false;
        if (filters.requestId() != null && !filters.requestId().equals(entry.requestId())) return false;
        return filters.photoId() == null || filters.photoId().equals(entry.photoId());
    }

    private AuditIndex selectAuditIndex(String masterEventId, AuditFilters filters) {
        if (filters.bibNumber() != null) {
            String bib = filters.bibNumber();
            return new AuditIndex("byBib", "gsi2pk", "gsi2sk",
                    shard -> "MASTER#" + masterEventId + "#BIB#" + bib + "#SHARD#" + shard);
        }
        if (filters.actorEmail() != null) {
            String emailHash = sha256(filters.actorEmail().trim().toLowerCase(Locale.ROOT));
            return new AuditIndex("byActor", "gsi3pk", "gsi3sk",
                    shard -> "MASTER#" + masterEventId + "#ACTOR#" + emailHash + "#SHARD#" + shard);
        }
        if (filters.cloneEventId() != null) {
            String cloneId = filters.cloneEventId();
            return new AuditIndex("byClone", "gsi4pk", "gsi4sk",
                    shard -> "MASTER#" + masterEventId + "#CLONE#" + cloneId + "#SHARD#" + shard);
        }
        if (filters.requestId() != null) {
            String requestId = filters.requestId();
            return new AuditIndex("byRequest", "gsi5pk", "gsi5sk",
                    shard -> "MASTER#" + masterEventId + "#REQUEST#" + requestId + "#SHARD#" + shard);
        }
        if (filters.photoId() != null) {
            String photoId = filters.photoId();
            return new AuditIndex("byMedia", "gsi6pk", "gsi6sk",
                    shard -> "MASTER#" + masterEventId + "#PHOTO#" + photoId + "#SHARD#" + shard);
        }
        return new AuditIndex("byMaster", "gsi1pk", "gsi1sk",
                shard -> "MASTER#" + masterEventId + "#SHARD#" + shard);
    }

    private TransactWriteItem auditPut(MasterAuditEntry entry) {
        return TransactWriteItem.builder().put(Put.builder()
                .tableName(auditTable)
                .item(auditItem(entry))
                .conditionExpression("attribute_not_exists(auditId)")
                .build()).build();
    }

    private TransactWriteItem approvalPut(MasterPackageRequest request, String bibNumber) {
        String approvalId = request.masterEventId() + "#" + bibNumber;
        int shard = shard(approvalId);
        String approvedAt = SORT_TIME.format(request.updatedAt());
        String partition = "MASTER#" + request.masterEventId() + "#BIB#" + bibNumber + "#SHARD#" + shard;
        Map<String, AttributeValue> item = Map.of(
                "approvalId", string(approvalId),
                "masterEventId", string(request.masterEventId()),
                "cloneEventId", string(request.cloneEventId()),
                "ownerId", string(request.requesterId()),
                "requestId", string(request.requestId()),
                "bibNumber", string(bibNumber),
                "approvedAt", string(approvedAt),
                "gsi1pk", string(partition),
                "gsi1sk", string(approvedAt + "#" + request.cloneEventId() + "#" + request.requestId()));
        return TransactWriteItem.builder().put(Put.builder()
                .tableName(approvalTable)
                .item(item)
                .conditionExpression("attribute_not_exists(approvalId)")
                .build()).build();
    }

    private static Map<String, AttributeValue> requestItem(MasterPackageRequest request) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("requestId", string(request.requestId()));
        item.put("masterEventId", string(request.masterEventId()));
        item.put("cloneEventId", string(request.cloneEventId()));
        item.put("requesterId", string(request.requesterId()));
        item.put("bibNumbers", AttributeValue.builder().ss(request.bibNumbers()).build());
        item.put("status", string(request.status().name()));
        item.put("packageName", string(request.packageName()));
        item.put("packagePrice", string(request.packagePrice()));
        item.put("packageCurrency", string(request.packageCurrency()));
        item.put("createdAt", string(SORT_TIME.format(request.createdAt())));
        item.put("updatedAt", string(SORT_TIME.format(request.updatedAt())));
        item.put("revision", number(request.revision()));
        item.put("idempotencyFingerprint", string(request.idempotencyFingerprint()));
        if (request.rejectionReason() != null) item.put("rejectionReason", string(request.rejectionReason()));
        item.put("gsi1pk", string(masterStatusPartition(
                request.masterEventId(), request.status(), shard(request.requestId()))));
        item.put("gsi1sk", string(requestSortKey(request.createdAt(), request.requestId())));
        item.put("gsi2pk", string(ownerClonePartition(
                request.requesterId(), request.cloneEventId(), shard(request.requestId()))));
        item.put("gsi2sk", string(requestSortKey(request.createdAt(), request.requestId())));
        return item;
    }

    static Map<String, AttributeValue> auditItem(MasterAuditEntry entry) {
        int shard = shard(entry.auditId());
        String timestamp = auditSortKey(entry.occurredAt(), entry.auditId());
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("auditId", string(entry.auditId()));
        item.put("masterEventId", string(entry.masterEventId()));
        item.put("entityType", string(entry.entityType()));
        item.put("entityId", string(entry.entityId()));
        item.put("action", string(entry.action()));
        item.put("actorId", string(entry.actorId()));
        item.put("result", string(entry.result()));
        item.put("occurredAt", string(SORT_TIME.format(entry.occurredAt())));
        if (entry.cloneEventId() != null) item.put("cloneEventId", string(entry.cloneEventId()));
        if (entry.requestId() != null) item.put("requestId", string(entry.requestId()));
        if (entry.actorEmail() != null && !entry.actorEmail().isBlank()) {
            String normalizedEmail = entry.actorEmail().trim().toLowerCase(Locale.ROOT);
            item.put("actorEmail", string(normalizedEmail));
            item.put("gsi3pk", string("MASTER#" + entry.masterEventId()
                    + "#ACTOR#" + sha256(normalizedEmail) + "#SHARD#" + shard));
            item.put("gsi3sk", string(timestamp));
        }
        if (entry.bibNumber() != null) {
            item.put("bibNumber", string(entry.bibNumber()));
            item.put("gsi2pk", string("MASTER#" + entry.masterEventId()
                    + "#BIB#" + entry.bibNumber() + "#SHARD#" + shard));
            item.put("gsi2sk", string(timestamp));
        }
        if (entry.cloneEventId() != null) {
            item.put("gsi4pk", string("MASTER#" + entry.masterEventId()
                    + "#CLONE#" + entry.cloneEventId() + "#SHARD#" + shard));
            item.put("gsi4sk", string(timestamp));
        }
        if (entry.requestId() != null) {
            item.put("gsi5pk", string("MASTER#" + entry.masterEventId()
                    + "#REQUEST#" + entry.requestId() + "#SHARD#" + shard));
            item.put("gsi5sk", string(timestamp));
        }
        if (entry.photoId() != null) {
            item.put("photoId", string(entry.photoId()));
            item.put("gsi6pk", string("MASTER#" + entry.masterEventId()
                    + "#PHOTO#" + entry.photoId() + "#SHARD#" + shard));
            item.put("gsi6sk", string(timestamp));
        }
        item.put("gsi1pk", string("MASTER#" + entry.masterEventId() + "#SHARD#" + shard));
        item.put("gsi1sk", string(timestamp));
        if (entry.previousState() != null) item.put("previousState", string(entry.previousState()));
        if (entry.newState() != null) item.put("newState", string(entry.newState()));
        return item;
    }

    private static MasterPackageRequest toRequest(Map<String, AttributeValue> item) {
        AttributeValue bibs = item.get("bibNumbers");
        return new MasterPackageRequest(
                s(item, "requestId"),
                s(item, "masterEventId"),
                s(item, "cloneEventId"),
                s(item, "requesterId"),
                bibs == null ? List.of() : bibs.ss(),
                MasterPackageRequest.Status.valueOf(s(item, "status")),
                s(item, "packageName"),
                s(item, "packagePrice"),
                s(item, "packageCurrency"),
                Instant.parse(s(item, "createdAt")),
                Instant.parse(s(item, "updatedAt")),
                Long.parseLong(item.get("revision").n()),
                nullableS(item, "rejectionReason"),
                s(item, "idempotencyFingerprint"));
    }

    private static MasterAuditEntry toAudit(Map<String, AttributeValue> item) {
        return new MasterAuditEntry(
                s(item, "auditId"),
                s(item, "masterEventId"),
                nullableS(item, "cloneEventId"),
                nullableS(item, "requestId"),
                s(item, "actorId"),
                nullableS(item, "actorEmail"),
                s(item, "entityType"),
                s(item, "entityId"),
                s(item, "action"),
                nullableS(item, "previousState"),
                nullableS(item, "newState"),
                nullableS(item, "bibNumber"),
                s(item, "result"),
                Instant.parse(s(item, "occurredAt")),
                nullableS(item, "photoId"));
    }

    private static String masterStatusPartition(
            String masterId,
            MasterPackageRequest.Status status,
            int shard
    ) {
        return "MASTER#" + masterId + "#STATUS#" + status.name() + "#SHARD#" + shard;
    }

    private static String ownerClonePartition(String ownerId, String cloneId, int shard) {
        return "OWNER#" + ownerId + "#CLONE#" + cloneId + "#SHARD#" + shard;
    }

    private static String requestSortKey(Instant createdAt, String requestId) {
        return SORT_TIME.format(createdAt) + "#" + requestId;
    }

    private static String auditSortKey(Instant createdAt, String auditId) {
        return SORT_TIME.format(createdAt) + "#" + auditId;
    }

    private static int shard(String value) {
        return Math.floorMod(value.hashCode(), SHARDS);
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private static AttributeValue string(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private static AttributeValue number(long value) {
        return AttributeValue.builder().n(Long.toString(value)).build();
    }

    private static String s(Map<String, AttributeValue> item, String key) {
        return item.get(key).s();
    }

    private static String nullableS(Map<String, AttributeValue> item, String key) {
        AttributeValue value = item.get(key);
        return value == null || value.s() == null ? null : value.s();
    }

    private static boolean hasConditionalFailure(TransactionCanceledException exception) {
        return exception.cancellationReasons() != null
                && exception.cancellationReasons().stream()
                        .anyMatch(reason -> "ConditionalCheckFailed".equals(reason.code()));
    }

    private static String sha256(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private record AuditIndex(
            String indexName,
            String partitionAttribute,
            String sortAttribute,
            java.util.function.IntFunction<String> partitionFactory
    ) {
        String partition(int shard) {
            return partitionFactory.apply(shard);
        }
    }
}
