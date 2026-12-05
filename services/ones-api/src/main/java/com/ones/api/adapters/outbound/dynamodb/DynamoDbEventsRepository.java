package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.BatchGetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.dynamodb.model.Update;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

@Repository
public class DynamoDbEventsRepository implements EventsRepository {

    private static final String GSI1_NAME = "gsi1";

    private final DynamoDbTable<DynamoEventItem> table;
    private final DynamoDbEnhancedClient enhancedClient;
    private final DynamoDbClient dynamoDbClient;
    private final String tableName;
    private final String masterAuditTableName;

    public DynamoDbEventsRepository(
            DynamoDbEnhancedClient enhancedClient,
            DynamoDbClient dynamoDbClient,
            @Value("${ones.dynamodb.table-name:ones-events}") String tableName,
            @Value("${ones.dynamodb.master-audit-table-name:ones-master-audit}") String masterAuditTableName
    ) {
        this.enhancedClient = enhancedClient;
        this.dynamoDbClient = dynamoDbClient;
        this.tableName = tableName;
        this.masterAuditTableName = masterAuditTableName;
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoEventItem.class));
    }

    @Override
    public Event save(Event event) {
        DynamoEventItem item = toItem(event);
        table.putItem(item);
        return event;
    }

    @Override
    public boolean createIfAbsent(Event event) {
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoEventItem.class)
                    .item(toItem(event))
                    .conditionExpression(Expression.builder()
                            .expression("attribute_not_exists(eventId)")
                            .build())
                    .build());
            return true;
        } catch (ConditionalCheckFailedException alreadyExists) {
            return false;
        }
    }

    @Override
    public Optional<Event> findById(String eventId) {
        DynamoEventItem item = table.getItem(Key.builder().partitionValue(eventId).build());
        return Optional.ofNullable(item).map(DynamoDbEventsRepository::toDomain);
    }

    @Override
    public Optional<Event> findByEventCode(String eventCode) {
        if (eventCode == null || eventCode.isBlank()) {
            return Optional.empty();
        }
        DynamoDbIndex<DynamoEventItem> index = table.index("byEventCode");
        QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(eventCode.trim()).build()))
                .limit(1)
                .build();
        PageIterable<DynamoEventItem> pages = PageIterable.create(index.query(request));
        DynamoEventItem item = pages.items().stream().findFirst().orElse(null);
        return Optional.ofNullable(item).map(DynamoDbEventsRepository::toDomain);
    }

    @Override
    public List<Event> findByIds(List<String> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return List.of();
        }

        Set<String> seen = new HashSet<>();
        List<Key> keys = new ArrayList<>(eventIds.size());
        for (String raw : eventIds) {
            if (raw == null || raw.isBlank()) continue;
            String id = raw.trim();
            if (seen.add(id)) {
                keys.add(Key.builder().partitionValue(id).build());
            }
        }
        if (keys.isEmpty()) {
            return List.of();
        }

        ReadBatch.Builder<DynamoEventItem> read = ReadBatch.builder(DynamoEventItem.class)
                .mappedTableResource(table);
        for (Key k : keys) {
            read.addGetItem(k);
        }

        BatchGetItemEnhancedRequest request = BatchGetItemEnhancedRequest.builder()
                .readBatches(read.build())
                .build();

        List<Event> out = new ArrayList<>();
        enhancedClient.batchGetItem(request)
                .resultsForTable(table)
                .forEach(item -> out.add(toDomain(item)));
        return out;
    }

    @Override
    public void deleteById(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return;
        }
        table.deleteItem(Key.builder().partitionValue(eventId.trim()).build());
    }

    @Override
    public List<Event> listByOwnerId(String ownerId, int limit) {
        int resolvedLimit = limit <= 0 ? 50 : Math.min(limit, 200);
        DynamoDbIndex<DynamoEventItem> index = table.index(GSI1_NAME);

        QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(ownerId).build()))
                .limit(resolvedLimit)
                .scanIndexForward(false)
                .build();

        PageIterable<DynamoEventItem> pages = PageIterable.create(index.query(request));
        return pages.items().stream().map(DynamoDbEventsRepository::toDomain).toList();
    }

    @Override
    public long countByOwnerId(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) {
            return 0;
        }
        DynamoDbIndex<DynamoEventItem> index = table.index(GSI1_NAME);

        QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(ownerId).build()))
                .limit(10000)
                .build();

        return index.query(request).stream()
                .flatMap(page -> page.items().stream())
                .count();
    }

    @Override
    public boolean updateMasterConfiguration(Event event, long expectedRevision) {
        Map<String, AttributeValue> values = new java.util.HashMap<>();
        values.put(":published", AttributeValue.builder().bool(event.isMasterPublished()).build());
        values.put(":name", AttributeValue.builder().s(event.getPackageName()).build());
        values.put(":price", AttributeValue.builder().s(event.getPackagePrice()).build());
        values.put(":currency", AttributeValue.builder().s(event.getPackageCurrency()).build());
        values.put(":bibMin", AttributeValue.builder().n(event.getBibNumberMin().toString()).build());
        values.put(":bibMax", AttributeValue.builder().n(event.getBibNumberMax().toString()).build());
        values.put(":next", AttributeValue.builder().n(event.getMasterRevision().toString()).build());
        values.put(":expected", AttributeValue.builder().n(Long.toString(expectedRevision)).build());
        values.put(":type", AttributeValue.builder().s(event.getMasterType().name()).build());
        String closeUpdate = event.getSalesCloseAt() == null ? "" : ", salesCloseAt = :close";
        if (event.getSalesCloseAt() != null) {
            values.put(":close", AttributeValue.builder().s(event.getSalesCloseAt().toString()).build());
        }
        String update = "SET masterPublished = :published" + closeUpdate + ", "
                + "packageName = :name, packagePrice = :price, packageCurrency = :currency, "
                + "bibNumberMin = :bibMin, bibNumberMax = :bibMax, masterRevision = :next"
                + (event.getSalesCloseAt() == null ? " REMOVE salesCloseAt" : "");
        try {
            dynamoDbClient.updateItem(UpdateItemRequest.builder()
                    .tableName(tableName)
                    .key(Map.of("eventId", AttributeValue.builder().s(event.getEventId()).build()))
                    .updateExpression(update)
                    .conditionExpression("masterType = :type AND masterRevision = :expected")
                    .expressionAttributeValues(values)
                    .build());
            return true;
        } catch (ConditionalCheckFailedException conflict) {
            return false;
        }
    }

    @Override
    public boolean updateMasterConfiguration(
            Event event,
            long expectedRevision,
            MasterAuditEntry auditEntry
    ) {
        Map<String, AttributeValue> values = new java.util.HashMap<>();
        values.put(":published", AttributeValue.builder().bool(event.isMasterPublished()).build());
        values.put(":name", AttributeValue.builder().s(event.getPackageName()).build());
        values.put(":price", AttributeValue.builder().s(event.getPackagePrice()).build());
        values.put(":currency", AttributeValue.builder().s(event.getPackageCurrency()).build());
        values.put(":bibMin", AttributeValue.builder().n(event.getBibNumberMin().toString()).build());
        values.put(":bibMax", AttributeValue.builder().n(event.getBibNumberMax().toString()).build());
        values.put(":next", AttributeValue.builder().n(event.getMasterRevision().toString()).build());
        values.put(":expected", AttributeValue.builder().n(Long.toString(expectedRevision)).build());
        values.put(":type", AttributeValue.builder().s(event.getMasterType().name()).build());
        String closeUpdate = event.getSalesCloseAt() == null ? "" : ", salesCloseAt = :close";
        if (event.getSalesCloseAt() != null) {
            values.put(":close", AttributeValue.builder().s(event.getSalesCloseAt().toString()).build());
        }
        String closeRemoval = event.getSalesCloseAt() == null ? " REMOVE salesCloseAt" : "";
        Update update = Update.builder()
                .tableName(tableName)
                .key(Map.of("eventId", AttributeValue.builder().s(event.getEventId()).build()))
                .updateExpression("SET masterPublished = :published" + closeUpdate + ", "
                        + "packageName = :name, packagePrice = :price, packageCurrency = :currency, "
                        + "bibNumberMin = :bibMin, bibNumberMax = :bibMax, masterRevision = :next"
                        + closeRemoval)
                .conditionExpression("masterType = :type AND masterRevision = :expected")
                .expressionAttributeValues(values)
                .build();
        Put audit = Put.builder()
                .tableName(masterAuditTableName)
                .item(DynamoDbMasterCommercialRepository.auditItem(auditEntry))
                .conditionExpression("attribute_not_exists(auditId)")
                .build();
        try {
            dynamoDbClient.transactWriteItems(TransactWriteItemsRequest.builder()
                    .transactItems(
                            TransactWriteItem.builder().update(update).build(),
                            TransactWriteItem.builder().put(audit).build())
                    .build());
            return true;
        } catch (TransactionCanceledException conflict) {
            if (conflict.cancellationReasons() != null
                    && conflict.cancellationReasons().stream()
                            .anyMatch(reason -> "ConditionalCheckFailed".equals(reason.code()))) {
                return false;
            }
            throw conflict;
        }
    }

    static DynamoEventItem toItem(Event e) {
        DynamoEventItem item = new DynamoEventItem();
        item.setEventId(e.getEventId());
        item.setOwnerId(e.getOwnerId());
        item.setCreatedAt(e.getCreatedAt().toString());
        item.setTitle(e.getTitle());

        item.setObjective(e.getObjective());
        item.setLocation(e.getLocation());
        item.setStartAt(e.getStartAt().toString());
        item.setEndAt(e.getEndAt().toString());
        item.setCoverKey(e.getCoverKey());
        item.setAllowGuestInvites(e.isAllowGuestInvites());
        item.setInviteLinkEnabled(e.isInviteLinkEnabled());

        item.setFrameIds(e.getFrameIds());
        item.setEventCode(e.getEventCode());
        item.setMasterType(e.getMasterType() == null ? null : e.getMasterType().name());
        item.setMasterEventId(e.getMasterEventId());
        item.setMasterRevision(e.getMasterRevision());
        item.setMasterPublished(e.isMasterPublished());
        item.setSalesCloseAt(e.getSalesCloseAt() == null ? null : e.getSalesCloseAt().toString());
        item.setPackageName(e.getPackageName());
        item.setPackagePrice(e.getPackagePrice());
        item.setPackageCurrency(e.getPackageCurrency());
        item.setBibNumberMin(e.getBibNumberMin());
        item.setBibNumberMax(e.getBibNumberMax());
        item.setGsi1pk(e.getOwnerId());
        item.setGsi1sk(e.getCreatedAt().toString());
        return item;
    }

    static Event toDomain(DynamoEventItem item) {
        Instant createdAt = Instant.parse(item.getCreatedAt());
        Instant startAt = item.getStartAt() != null ? Instant.parse(item.getStartAt()) : createdAt;
        Instant endAt = item.getEndAt() != null ? Instant.parse(item.getEndAt()) : startAt;
        String objective = item.getObjective() != null ? item.getObjective() : "";
        String location = item.getLocation() != null ? item.getLocation() : "";
        String coverKey = item.getCoverKey();
        boolean allowGuestInvites = item.getAllowGuestInvites() == null ? true : item.getAllowGuestInvites();
        boolean inviteLinkEnabled = item.getInviteLinkEnabled() == null ? true : item.getInviteLinkEnabled();
        java.util.List<String> frameIds = item.getFrameIds();
        com.ones.api.domain.events.Event.MasterEventType masterType = item.getMasterType() == null
                || item.getMasterType().isBlank()
                ? null
                : com.ones.api.domain.events.Event.MasterEventType.valueOf(item.getMasterType());
        return new Event(
                item.getEventId(),
                item.getOwnerId(),
                createdAt,
                item.getTitle(),
                objective,
                location,
                startAt,
                endAt,
                coverKey,
                allowGuestInvites,
                inviteLinkEnabled,
                frameIds,
                item.getEventCode(),
                masterType,
                item.getMasterEventId(),
                item.getMasterRevision(),
                Boolean.TRUE.equals(item.getMasterPublished()),
                item.getSalesCloseAt() == null ? null : Instant.parse(item.getSalesCloseAt()),
                item.getPackageName(),
                item.getPackagePrice(),
                item.getPackageCurrency(),
                item.getBibNumberMin(),
                item.getBibNumberMax()
        );
    }
}
