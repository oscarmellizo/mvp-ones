package com.ones.api.adapters.outbound.dynamodb;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ones.api.application.secret_santa.ports.SecretSantaRepository;
import com.ones.api.domain.secret_santa.SecretSantaAssignment;
import com.ones.api.domain.secret_santa.SecretSantaGame;
import com.ones.api.domain.secret_santa.SecretSantaParticipant;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BatchWriteItemRequest;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.PutRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.Update;
import software.amazon.awssdk.services.dynamodb.model.WriteRequest;

@Repository
public class DynamoDbSecretSantaRepository implements SecretSantaRepository {

    private static final int SHARDS = 16;

    private final DynamoDbTable<DynamoSecretSantaItem> table;
    private final DynamoDbClient client;
    private final ObjectMapper objectMapper;
    private final String tableName;

    public DynamoDbSecretSantaRepository(
            DynamoDbEnhancedClient enhancedClient,
            DynamoDbClient client,
            ObjectMapper objectMapper,
            @Value("${ones.dynamodb.secret-santa-table-name:ones-secret-santa}") String tableName
    ) {
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoSecretSantaItem.class));
        this.client = client;
        this.objectMapper = objectMapper;
        this.tableName = tableName;
    }

    @Override
    public Optional<SecretSantaGame> findGame(String eventId) {
        DynamoSecretSantaItem item = table.getItem(key(partition(eventId, 0), "GAME"));
        return item == null ? Optional.empty() : Optional.of(read(item.getPayload(), SecretSantaGame.class));
    }

    @Override
    public boolean createGame(SecretSantaGame game) {
        boolean created = false;
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoSecretSantaItem.class)
                    .item(gameItem(game))
                    .conditionExpression(Expression.builder()
                            .expression("attribute_not_exists(#pk)")
                            .expressionNames(Map.of("#pk", "pk"))
                            .build())
                    .build());
            created = true;
        } catch (ConditionalCheckFailedException e) {
            created = false;
        }
        for (int shard = 0; shard < SHARDS; shard++) {
            DynamoSecretSantaItem gate = new DynamoSecretSantaItem();
            gate.setPk(partition(game.eventId(), shard));
            gate.setSk("MEMBERSHIP_GATE");
            gate.setEntityType("MEMBERSHIP_GATE");
            gate.setPayload("{}");
            gate.setVersion(0L);
            try {
                table.putItem(PutItemEnhancedRequest.builder(DynamoSecretSantaItem.class)
                        .item(gate)
                        .conditionExpression(Expression.builder()
                                .expression("attribute_not_exists(#pk)")
                                .expressionNames(Map.of("#pk", "pk"))
                                .build())
                        .build());
            } catch (ConditionalCheckFailedException ignored) {
                // Activation retries reuse existing membership fences.
            }
        }
        return created;
    }

    @Override
    public boolean saveGame(SecretSantaGame game, long expectedVersion) {
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoSecretSantaItem.class)
                    .item(gameItem(game))
                    .conditionExpression(Expression.builder()
                            .expression("#version = :expected")
                            .expressionNames(Map.of("#version", "version"))
                            .expressionValues(Map.of(
                                    ":expected", AttributeValue.fromN(Long.toString(expectedVersion))))
                            .build())
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false;
        }
    }

    @Override
    public boolean saveGameWithOutbox(
            SecretSantaGame game,
            long expectedVersion,
            String outboxType,
            String actorUserId
    ) {
        DynamoSecretSantaItem gameItem = gameItem(game);
        DynamoSecretSantaItem outbox = item(
                partition(game.eventId(), shardFor(actorUserId)),
                "OUTBOX#" + game.currentDrawId() + "#" + outboxType,
                "OUTBOX",
                Map.of(
                        "eventId", game.eventId(),
                        "drawId", game.currentDrawId(),
                        "userId", actorUserId,
                        "type", outboxType,
                        "generation", game.selectionGeneration() == null ? "" : game.selectionGeneration()),
                0L);
        try {
            client.transactWriteItems(TransactWriteItemsRequest.builder()
                    .transactItems(
                            TransactWriteItem.builder().put(Put.builder()
                                    .tableName(tableName)
                                    .item(toAttributes(gameItem))
                                    .conditionExpression("#version = :expected")
                                    .expressionAttributeNames(Map.of("#version", "version"))
                                    .expressionAttributeValues(Map.of(
                                            ":expected", AttributeValue.fromN(Long.toString(expectedVersion))))
                                    .build()).build(),
                            TransactWriteItem.builder().put(Put.builder()
                                    .tableName(tableName)
                                    .item(toAttributes(outbox))
                                    .conditionExpression("attribute_not_exists(#pk)")
                                    .expressionAttributeNames(Map.of("#pk", "pk"))
                                    .build()).build())
                    .build());
            return true;
        } catch (software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException e) {
            return false;
        }
    }

    @Override
    public List<Long> membershipEpochs(String eventId) {
        List<Long> epochs = new ArrayList<>(SHARDS);
        for (int shard = 0; shard < SHARDS; shard++) {
            int currentShard = shard;
            DynamoSecretSantaItem gate = table.getItem(r -> r
                    .key(key(partition(eventId, currentShard), "MEMBERSHIP_GATE"))
                    .consistentRead(true));
            epochs.add(gate == null || gate.getVersion() == null ? 0L : gate.getVersion());
        }
        return List.copyOf(epochs);
    }

    @Override
    public boolean beginDrawWithMembershipFence(
            SecretSantaGame game,
            long expectedVersion,
            String actorUserId,
            List<Long> expectedMembershipEpochs
    ) {
        if (expectedMembershipEpochs == null || expectedMembershipEpochs.size() != SHARDS) {
            throw new IllegalArgumentException("A complete membership fence snapshot is required");
        }
        DynamoSecretSantaItem outbox = item(
                partition(game.eventId(), shardFor(actorUserId)),
                "OUTBOX#" + game.currentDrawId() + "#DRAW_REQUESTED",
                "OUTBOX",
                Map.of(
                        "eventId", game.eventId(),
                        "drawId", game.currentDrawId(),
                        "userId", actorUserId,
                        "type", "DRAW_REQUESTED",
                        "generation", game.selectionGeneration()),
                0L);
        DynamoSecretSantaItem progress = item(
                partition(game.eventId(), 0),
                "DRAW_PROGRESS#" + game.currentDrawId(),
                "DRAW_PROGRESS",
                Map.of("cursor", 0),
                0L);
        List<TransactWriteItem> writes = new ArrayList<>(SHARDS + 3);
        writes.add(TransactWriteItem.builder().put(Put.builder()
                .tableName(tableName)
                .item(toAttributes(gameItem(game)))
                .conditionExpression("#version = :expected AND #gameStatus = :open")
                .expressionAttributeNames(Map.of("#version", "version", "#gameStatus", "gameStatus"))
                .expressionAttributeValues(Map.of(
                        ":expected", AttributeValue.fromN(Long.toString(expectedVersion)),
                        ":open", AttributeValue.fromS("OPEN")))
                .build()).build());
        writes.add(TransactWriteItem.builder().put(Put.builder()
                .tableName(tableName)
                .item(toAttributes(outbox))
                .conditionExpression("attribute_not_exists(#pk)")
                .expressionAttributeNames(Map.of("#pk", "pk"))
                .build()).build());
        writes.add(TransactWriteItem.builder().put(Put.builder()
                .tableName(tableName)
                .item(toAttributes(progress))
                .conditionExpression("attribute_not_exists(#pk)")
                .expressionAttributeNames(Map.of("#pk", "pk"))
                .build()).build());
        for (int shard = 0; shard < SHARDS; shard++) {
            writes.add(TransactWriteItem.builder().conditionCheck(
                    software.amazon.awssdk.services.dynamodb.model.ConditionCheck.builder()
                            .tableName(tableName)
                            .key(Map.of(
                                    "pk", AttributeValue.fromS(partition(game.eventId(), shard)),
                                    "sk", AttributeValue.fromS("MEMBERSHIP_GATE")))
                            .conditionExpression("#version = :epoch")
                            .expressionAttributeNames(Map.of("#version", "version"))
                            .expressionAttributeValues(Map.of(
                                    ":epoch", AttributeValue.fromN(Long.toString(expectedMembershipEpochs.get(shard)))))
                            .build()).build());
        }
        try {
            client.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(writes).build());
            return true;
        } catch (software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException e) {
            return false;
        }
    }

    @Override
    public void saveSelection(String eventId, String generation, List<SecretSantaParticipant> participants) {
        List<WriteRequest> batch = new ArrayList<>(25);
        for (SecretSantaParticipant participant : participants) {
            int shard = shardFor(participant.userId());
            DynamoSecretSantaItem item = item(
                    partition(eventId, shard),
                    "SELECTED#" + generation + "#" + participant.userId(),
                    "SELECTION",
                    participant,
                    0L);
            batch.add(WriteRequest.builder().putRequest(PutRequest.builder()
                    .item(toAttributes(item))
                    .build()).build());
            if (batch.size() == 25) {
                flush(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) flush(batch);
    }

    @Override
    public List<SecretSantaParticipant> listSelection(String eventId, String generation) {
        List<SecretSantaParticipant> result = new ArrayList<>();
        for (int shard = 0; shard < SHARDS; shard++) {
            queryPartition(partition(eventId, shard), "SELECTED#" + generation + "#")
                    .forEach(item -> result.add(read(item.getPayload(), SecretSantaParticipant.class)));
        }
        return result.stream().sorted((a, b) -> a.userId().compareTo(b.userId())).toList();
    }

    @Override
    public boolean saveAssignment(SecretSantaAssignment assignment) {
        int shard = shardFor(assignment.giverUserId());
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoSecretSantaItem.class)
                    .item(item(
                            partition(assignment.eventId(), shard),
                            "ASSIGNMENT#" + assignment.drawId() + "#" + assignment.giverUserId(),
                            "ASSIGNMENT",
                            assignment,
                            0L))
                    .conditionExpression(Expression.builder()
                            .expression("attribute_not_exists(#pk)")
                            .expressionNames(Map.of("#pk", "pk"))
                            .build())
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return findAssignment(assignment.eventId(), assignment.drawId(), assignment.giverUserId())
                    .map(existing -> existing.recipientUserId().equals(assignment.recipientUserId()))
                    .orElse(false);
        }
    }

    @Override
    public int drawCursor(String eventId, String drawId) {
        DynamoSecretSantaItem progress = table.getItem(r -> r
                .key(key(partition(eventId, 0), "DRAW_PROGRESS#" + drawId))
                .consistentRead(true));
        return progress == null || progress.getVersion() == null
                ? 0
                : Math.toIntExact(progress.getVersion());
    }

    @Override
    public boolean advanceDrawCursor(String eventId, String drawId, int expectedCursor, int nextCursor) {
        DynamoSecretSantaItem outbox = item(
                partition(eventId, shardFor(drawId)),
                "OUTBOX#" + drawId + "#DRAW_CONTINUATION#" + nextCursor,
                "OUTBOX",
                Map.of(
                        "eventId", eventId,
                        "drawId", drawId,
                        "type", "DRAW_CONTINUATION",
                        "cursor", nextCursor),
                0L);
        List<TransactWriteItem> writes = List.of(
                TransactWriteItem.builder().update(Update.builder()
                        .tableName(tableName)
                        .key(Map.of(
                                "pk", AttributeValue.fromS(partition(eventId, 0)),
                                "sk", AttributeValue.fromS("DRAW_PROGRESS#" + drawId)))
                        .updateExpression("SET #version = :next")
                        .conditionExpression("#version = :expected")
                        .expressionAttributeNames(Map.of("#version", "version"))
                        .expressionAttributeValues(Map.of(
                                ":next", AttributeValue.fromN(Integer.toString(nextCursor)),
                                ":expected", AttributeValue.fromN(Integer.toString(expectedCursor))))
                        .build()).build(),
                TransactWriteItem.builder().put(Put.builder()
                        .tableName(tableName)
                        .item(toAttributes(outbox))
                        .conditionExpression("attribute_not_exists(#pk)")
                        .expressionAttributeNames(Map.of("#pk", "pk"))
                        .build()).build());
        try {
            client.transactWriteItems(TransactWriteItemsRequest.builder().transactItems(writes).build());
            return true;
        } catch (software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException e) {
            return false;
        }
    }

    @Override
    public Optional<SecretSantaAssignment> findAssignment(String eventId, String drawId, String giverUserId) {
        DynamoSecretSantaItem item = table.getItem(key(
                partition(eventId, shardFor(giverUserId)),
                "ASSIGNMENT#" + drawId + "#" + giverUserId));
        return item == null ? Optional.empty()
                : Optional.of(read(item.getPayload(), SecretSantaAssignment.class));
    }

    @Override
    public List<SecretSantaAssignment> listAssignments(String eventId, String drawId) {
        List<SecretSantaAssignment> result = new ArrayList<>();
        for (int shard = 0; shard < SHARDS; shard++) {
            queryPartition(partition(eventId, shard), "ASSIGNMENT#" + drawId + "#")
                    .forEach(item -> result.add(read(item.getPayload(), SecretSantaAssignment.class)));
        }
        return result;
    }

    @Override
    public boolean saveOutbox(String eventId, String drawId, String userId, String type, String email) {
        int shard = shardFor(userId);
        Map<String, String> message = Map.of(
                "eventId", eventId,
                "drawId", drawId,
                "userId", userId,
                "type", type,
                "email", email == null ? "" : email);
        DynamoSecretSantaItem item = item(
                partition(eventId, shard),
                "OUTBOX#" + drawId + "#" + type + "#" + userId,
                "OUTBOX",
                message,
                0L);
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoSecretSantaItem.class)
                    .item(item)
                    .conditionExpression(Expression.builder()
                            .expression("attribute_not_exists(#pk)")
                            .expressionNames(Map.of("#pk", "pk"))
                            .build())
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false;
        }
    }

    @Override
    public String claimNotification(String eventId, String drawId, String userId, String type, String email) {
        long now = System.currentTimeMillis();
        String token = UUID.randomUUID().toString();
        String pk = partition(eventId, shardFor(userId));
        String sk = "DELIVERY#" + drawId + "#" + type + "#" + userId;
        Map<String, String> payload = Map.of(
                "eventId", eventId, "drawId", drawId, "userId", userId,
                "type", type, "email", email == null ? "" : email);
        try {
            client.updateItem(UpdateItemRequest.builder()
                    .tableName(tableName)
                    .key(Map.of("pk", AttributeValue.fromS(pk), "sk", AttributeValue.fromS(sk)))
                    .updateExpression("SET #status = :sending, #lease = :lease, #token = :token, #payload = :payload, #entityType = :entity ADD #attempts :one")
                    .conditionExpression("attribute_not_exists(#pk) OR #status = :failed OR (#status = :sending AND #lease < :now)")
                    .expressionAttributeNames(Map.of(
                            "#pk", "pk", "#status", "status", "#lease", "leaseUntil",
                            "#token", "leaseToken", "#payload", "payload", "#entityType", "entityType",
                            "#attempts", "attempts"))
                    .expressionAttributeValues(Map.of(
                            ":sending", AttributeValue.fromS("SENDING"),
                            ":failed", AttributeValue.fromS("FAILED"),
                            ":lease", AttributeValue.fromN(Long.toString(now + 300_000)),
                            ":now", AttributeValue.fromN(Long.toString(now)),
                            ":token", AttributeValue.fromS(token),
                            ":payload", AttributeValue.fromS(write(payload)),
                            ":entity", AttributeValue.fromS("DELIVERY"),
                            ":one", AttributeValue.fromN("1")))
                    .build());
            return token;
        } catch (software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException e) {
            return null;
        }
    }

    @Override
    public void completeNotification(
            String eventId,
            String drawId,
            String userId,
            String type,
            String leaseToken,
            String status
    ) {
        client.updateItem(UpdateItemRequest.builder()
                .tableName(tableName)
                .key(Map.of(
                        "pk", AttributeValue.fromS(partition(eventId, shardFor(userId))),
                        "sk", AttributeValue.fromS("DELIVERY#" + drawId + "#" + type + "#" + userId)))
                .updateExpression("SET #status = :status, #updatedAt = :updatedAt REMOVE #lease")
                .conditionExpression("#token = :token AND #status = :sending")
                .expressionAttributeNames(Map.of(
                        "#status", "status", "#updatedAt", "updatedAt",
                        "#lease", "leaseUntil", "#token", "leaseToken"))
                .expressionAttributeValues(Map.of(
                        ":status", AttributeValue.fromS(status),
                        ":updatedAt", AttributeValue.fromN(Long.toString(System.currentTimeMillis())),
                        ":token", AttributeValue.fromS(leaseToken),
                        ":sending", AttributeValue.fromS("SENDING")))
                .build());
    }

    @Override
    public Map<String, Integer> notificationSummary(String eventId, String drawId) {
        Map<String, Integer> counts = new HashMap<>();
        for (int shard = 0; shard < SHARDS; shard++) {
            for (DynamoSecretSantaItem item : queryPartition(
                    partition(eventId, shard), "DELIVERY#" + drawId + "#")) {
                String value = item.getStatus() == null ? "PENDING" : item.getStatus();
                counts.merge(value, 1, Integer::sum);
            }
            int leftCount = queryPartition(
                    partition(eventId, shard), "OUTBOX#" + drawId + "#MEMBER_LEFT#").size();
            if (leftCount > 0) counts.merge("MEMBER_LEFT", leftCount, Integer::sum);
        }
        return Map.copyOf(counts);
    }

    @Override
    public void deleteByEventId(String eventId) {
        for (int shard = 0; shard < SHARDS; shard++) {
            List<DynamoSecretSantaItem> rows = queryPartition(partition(eventId, shard), null);
            List<WriteRequest> batch = new ArrayList<>(25);
            for (DynamoSecretSantaItem row : rows) {
                batch.add(WriteRequest.builder().deleteRequest(
                        software.amazon.awssdk.services.dynamodb.model.DeleteRequest.builder()
                                .key(Map.of(
                                        "pk", AttributeValue.fromS(row.getPk()),
                                        "sk", AttributeValue.fromS(row.getSk())))
                                .build()).build());
                if (batch.size() == 25) {
                    flush(batch);
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) flush(batch);
        }
    }

    private List<DynamoSecretSantaItem> queryPartition(String pk, String sortPrefix) {
        QueryRequest request = partitionQueryRequest(tableName, pk, sortPrefix);
        List<DynamoSecretSantaItem> result = new ArrayList<>();
        client.queryPaginator(request).items().forEach(row -> result.add(fromAttributes(row)));
        return result;
    }

    static QueryRequest partitionQueryRequest(String tableName, String pk, String sortPrefix) {
        boolean hasSortPrefix = sortPrefix != null;
        String condition = hasSortPrefix ? "#pk = :pk AND begins_with(#sk, :prefix)" : "#pk = :pk";
        Map<String, String> names = new HashMap<>();
        names.put("#pk", "pk");
        Map<String, AttributeValue> values = new HashMap<>();
        values.put(":pk", AttributeValue.fromS(pk));
        if (hasSortPrefix) {
            names.put("#sk", "sk");
            values.put(":prefix", AttributeValue.fromS(sortPrefix));
        }
        return QueryRequest.builder()
                .tableName(tableName)
                .keyConditionExpression(condition)
                .expressionAttributeNames(names)
                .expressionAttributeValues(values)
                .consistentRead(true)
                .build();
    }

    private void flush(List<WriteRequest> requests) {
        Map<String, List<WriteRequest>> pending = new HashMap<>();
        pending.put(tableName, new ArrayList<>(requests));
        int attempt = 0;
        while (!pending.isEmpty() && attempt++ < 8) {
            var response = client.batchWriteItem(BatchWriteItemRequest.builder()
                    .requestItems(pending)
                    .build());
            pending = response.unprocessedItems();
            if (!pending.isEmpty()) {
                try {
                    Thread.sleep(Math.min(1000L, 25L << attempt));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while writing Secret Santa rows", e);
                }
            }
        }
        if (!pending.isEmpty()) throw new IllegalStateException("Secret Santa writes remain unprocessed");
    }

    private DynamoSecretSantaItem gameItem(SecretSantaGame game) {
        DynamoSecretSantaItem item = item(partition(game.eventId(), 0), "GAME", "GAME", game, game.version());
        item.setGameStatus(game.status().name());
        item.setCurrentDrawId(game.currentDrawId());
        return item;
    }

    private DynamoSecretSantaItem item(String pk, String sk, String type, Object value, long version) {
        DynamoSecretSantaItem item = new DynamoSecretSantaItem();
        item.setPk(pk);
        item.setSk(sk);
        item.setEntityType(type);
        item.setPayload(write(value));
        item.setVersion(version);
        return item;
    }

    private Map<String, AttributeValue> toAttributes(DynamoSecretSantaItem item) {
        Map<String, AttributeValue> attributes = new HashMap<>();
        attributes.put("pk", AttributeValue.fromS(item.getPk()));
        attributes.put("sk", AttributeValue.fromS(item.getSk()));
        attributes.put("entityType", AttributeValue.fromS(item.getEntityType()));
        attributes.put("payload", AttributeValue.fromS(item.getPayload()));
        attributes.put("version", AttributeValue.fromN(Long.toString(item.getVersion())));
        if (item.getGameStatus() != null) {
            attributes.put("gameStatus", AttributeValue.fromS(item.getGameStatus()));
        }
        if (item.getCurrentDrawId() != null) {
            attributes.put("currentDrawId", AttributeValue.fromS(item.getCurrentDrawId()));
        }
        if (item.getStatus() != null) attributes.put("status", AttributeValue.fromS(item.getStatus()));
        return attributes;
    }

    private DynamoSecretSantaItem fromAttributes(Map<String, AttributeValue> attributes) {
        DynamoSecretSantaItem item = new DynamoSecretSantaItem();
        item.setPk(attributes.get("pk").s());
        item.setSk(attributes.get("sk").s());
        item.setEntityType(attributes.get("entityType").s());
        item.setPayload(attributes.get("payload").s());
        item.setVersion(Long.parseLong(attributes.get("version").n()));
        if (attributes.containsKey("gameStatus")) {
            item.setGameStatus(attributes.get("gameStatus").s());
        }
        if (attributes.containsKey("currentDrawId")) {
            item.setCurrentDrawId(attributes.get("currentDrawId").s());
        }
        if (attributes.containsKey("status")) item.setStatus(attributes.get("status").s());
        return item;
    }

    private Key key(String pk, String sk) {
        return Key.builder().partitionValue(pk).sortValue(sk).build();
    }

    private static String partition(String eventId, int shard) {
        return "EVENT#" + eventId + "#SHARD#" + String.format("%02d", shard);
    }

    private static int shardFor(String userId) {
        return Math.floorMod(userId.hashCode(), SHARDS);
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize Secret Santa data", e);
        }
    }

    private <T> T read(String value, Class<T> type) {
        try {
            return objectMapper.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not deserialize Secret Santa data", e);
        }
    }
}
