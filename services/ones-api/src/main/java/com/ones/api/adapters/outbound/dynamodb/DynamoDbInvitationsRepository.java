package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.configuration.CacheConfig;
import com.ones.api.domain.invitations.Invitation;
import com.ones.api.application.secret_santa.SecretSantaConflictException;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ScanEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.ConditionCheck;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.Update;

@Repository
public class DynamoDbInvitationsRepository implements InvitationsRepository {

    private static final Logger log = LoggerFactory.getLogger(DynamoDbInvitationsRepository.class);

    private final DynamoDbTable<DynamoInvitationItem> table;
    private final Counter scanFallbackCounter;
    private final boolean failOnScanFallback;
    private final DynamoDbClient rawClient;
    private final String rawTableName;
    private final String secretSantaTableName;

    @Autowired
    public DynamoDbInvitationsRepository(
            DynamoDbEnhancedClient enhancedClient,
            DynamoDbClient rawClient,
            MeterRegistry meterRegistry,
            @Value("${ones.dynamodb.invitations-table-name:ones-dev-event-invitations}") String tableName,
            @Value("${ones.dynamodb.fail-on-scan-fallback:false}") boolean failOnScanFallback,
            @Value("${ones.dynamodb.secret-santa-table-name:ones-secret-santa}") String secretSantaTableName
    ) {
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoInvitationItem.class));
        this.rawClient = rawClient;
        this.rawTableName = tableName;
        this.secretSantaTableName = secretSantaTableName;
        this.scanFallbackCounter = Counter.builder("ones.dynamodb.scan_fallback")
                .tag("repository", "invitations")
                .tag("operation", "listByEventId")
                .register(meterRegistry);
        this.failOnScanFallback = failOnScanFallback;
    }

    public DynamoDbInvitationsRepository(
            DynamoDbEnhancedClient enhancedClient,
            MeterRegistry meterRegistry,
            String tableName,
            boolean failOnScanFallback
    ) {
        this(enhancedClient, null, meterRegistry, tableName, failOnScanFallback, "");
    }

    @Override
    public Optional<Invitation> findByInviteeEmailAndEventId(String inviteeEmail, String eventId) {
        if (inviteeEmail == null || inviteeEmail.isBlank() || eventId == null || eventId.isBlank()) {
            return Optional.empty();
        }
        DynamoInvitationItem item = table.getItem(r -> r.key(Key.builder()
                .partitionValue(inviteeEmail.trim().toLowerCase())
                .sortValue(eventId.trim())
                .build()).consistentRead(true));
        return Optional.ofNullable(item).map(DynamoDbInvitationsRepository::toDomain);
    }

    @Override
    @CacheEvict(
            cacheNames = CacheConfig.INVITATIONS_BY_EVENT_CACHE,
            allEntries = true
    )
    public Invitation upsert(Invitation invitation) {
        if (!putWithMembershipFence(invitation)) {
            if (!recordPostDrawDeparture(invitation)) {
                table.putItem(toItem(invitation));
            }
        }
        return invitation;
    }

    private boolean recordPostDrawDeparture(Invitation invitation) {
        if (rawClient == null || secretSantaTableName == null || secretSantaTableName.isBlank()) return false;
        Invitation previous = findByInviteeEmailAndEventId(
                invitation.getInviteeEmail(), invitation.getEventId()).orElse(null);
        if (previous == null
                || previous.getStatus() != Invitation.Status.accepted
                || invitation.getStatus() == Invitation.Status.accepted) {
            return false;
        }

        String gamePk = secretSantaPartition(invitation.getEventId(), 0);
        try {
            var gameResponse = rawClient.getItem(r -> r
                    .tableName(secretSantaTableName)
                    .key(Map.of(
                            "pk", AttributeValue.fromS(gamePk),
                            "sk", AttributeValue.fromS("GAME")))
                    .consistentRead(true));
            if (!gameResponse.hasItem()) return false;
            Map<String, AttributeValue> game = gameResponse.item();
            if (!"DRAWN".equals(game.getOrDefault("gameStatus", AttributeValue.fromS("")).s())
                    || !game.containsKey("currentDrawId")) {
                return false;
            }

            String drawId = game.get("currentDrawId").s();
            String identity = invitation.getInviteeUserId() == null
                    ? invitation.getInviteeEmail().trim().toLowerCase(Locale.ROOT)
                    : invitation.getInviteeUserId();
            String alertId = UUID.nameUUIDFromBytes(
                    (invitation.getEventId() + ":" + drawId + ":" + identity)
                            .getBytes(StandardCharsets.UTF_8)).toString();
            int shard = Math.floorMod(identity.hashCode(), 16);
            String alertPk = secretSantaPartition(invitation.getEventId(), shard);
            String alertSk = "OUTBOX#" + drawId + "#MEMBER_LEFT#" + alertId;
            String payload = "{\"eventId\":\"" + invitation.getEventId()
                    + "\",\"drawId\":\"" + drawId + "\",\"type\":\"MEMBER_LEFT\"}";
            Map<String, AttributeValue> alert = Map.of(
                    "pk", AttributeValue.fromS(alertPk),
                    "sk", AttributeValue.fromS(alertSk),
                    "entityType", AttributeValue.fromS("OUTBOX"),
                    "payload", AttributeValue.fromS(payload),
                    "version", AttributeValue.fromN("0"));

            rawClient.transactWriteItems(TransactWriteItemsRequest.builder()
                    .transactItems(
                            TransactWriteItem.builder().put(Put.builder()
                                    .tableName(rawTableName)
                                    .item(invitationAttributes(toItem(invitation)))
                                    .build()).build(),
                            TransactWriteItem.builder().put(Put.builder()
                                    .tableName(secretSantaTableName)
                                    .item(alert)
                                    .conditionExpression("attribute_not_exists(#pk)")
                                    .expressionAttributeNames(Map.of("#pk", "pk"))
                                    .build()).build(),
                            TransactWriteItem.builder().conditionCheck(ConditionCheck.builder()
                                    .tableName(secretSantaTableName)
                                    .key(Map.of(
                                            "pk", AttributeValue.fromS(gamePk),
                                            "sk", AttributeValue.fromS("GAME")))
                                    .conditionExpression("#gameStatus = :drawn AND #drawId = :drawId")
                                    .expressionAttributeNames(Map.of(
                                            "#gameStatus", "gameStatus",
                                            "#drawId", "currentDrawId"))
                                    .expressionAttributeValues(Map.of(
                                            ":drawn", AttributeValue.fromS("DRAWN"),
                                            ":drawId", AttributeValue.fromS(drawId)))
                                    .build()).build())
                    .build());
            return true;
        } catch (ResourceNotFoundException
                | software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException e) {
            return false;
        }
    }

    private boolean putWithMembershipFence(Invitation invitation) {
        if (rawClient == null || secretSantaTableName == null || secretSantaTableName.isBlank()) return false;
        String gamePk = secretSantaPartition(invitation.getEventId(), 0);
        try {
            var gameResponse = rawClient.getItem(r -> r
                    .tableName(secretSantaTableName)
                    .key(java.util.Map.of(
                            "pk", AttributeValue.fromS(gamePk),
                            "sk", AttributeValue.fromS("GAME")))
                    .consistentRead(true));
            if (!gameResponse.hasItem()) return false;
            String status = gameResponse.item().containsKey("gameStatus")
                    ? gameResponse.item().get("gameStatus").s()
                    : "OPEN";
            if ("DRAWING".equals(status)) {
                throw new SecretSantaConflictException("Membership is frozen while the draw is processing");
            }
            if (!"OPEN".equals(status)) return false;

            String fenceUser = invitation.getInviteeUserId() != null
                    ? invitation.getInviteeUserId()
                    : invitation.getInviteeEmail().toLowerCase(Locale.ROOT);
            int shard = Math.floorMod(fenceUser.hashCode(), 16);
            String gatePk = secretSantaPartition(invitation.getEventId(), shard);
            var gateResponse = rawClient.getItem(r -> r
                    .tableName(secretSantaTableName)
                    .key(java.util.Map.of(
                            "pk", AttributeValue.fromS(gatePk),
                            "sk", AttributeValue.fromS("MEMBERSHIP_GATE")))
                    .consistentRead(true));
            if (!gateResponse.hasItem()) return false;
            long expectedEpoch = Long.parseLong(gateResponse.item().get("version").n());

            rawClient.transactWriteItems(TransactWriteItemsRequest.builder()
                    .transactItems(
                            TransactWriteItem.builder().put(Put.builder()
                                    .tableName(rawTableName)
                                    .item(invitationAttributes(toItem(invitation)))
                                    .build()).build(),
                            TransactWriteItem.builder().update(Update.builder()
                                    .tableName(secretSantaTableName)
                                    .key(java.util.Map.of(
                                            "pk", AttributeValue.fromS(gatePk),
                                            "sk", AttributeValue.fromS("MEMBERSHIP_GATE")))
                                    .updateExpression("ADD #version :one")
                                    .conditionExpression("#version = :expected")
                                    .expressionAttributeNames(java.util.Map.of("#version", "version"))
                                    .expressionAttributeValues(java.util.Map.of(
                                            ":one", AttributeValue.fromN("1"),
                                            ":expected", AttributeValue.fromN(Long.toString(expectedEpoch))))
                                    .build()).build(),
                            TransactWriteItem.builder().conditionCheck(ConditionCheck.builder()
                                    .tableName(secretSantaTableName)
                                    .key(java.util.Map.of(
                                            "pk", AttributeValue.fromS(gamePk),
                                            "sk", AttributeValue.fromS("GAME")))
                                    .conditionExpression("#gameStatus = :open")
                                    .expressionAttributeNames(java.util.Map.of("#gameStatus", "gameStatus"))
                                    .expressionAttributeValues(java.util.Map.of(
                                            ":open", AttributeValue.fromS("OPEN")))
                                    .build()).build())
                    .build());
            return true;
        } catch (ResourceNotFoundException e) {
            return false;
        } catch (software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException e) {
            throw new SecretSantaConflictException(
                    "Membership changed concurrently with the Secret Santa draw");
        }
    }

    private java.util.Map<String, AttributeValue> invitationAttributes(DynamoInvitationItem item) {
        java.util.Map<String, AttributeValue> values = new java.util.HashMap<>();
        putString(values, "inviteeEmail", item.getInviteeEmail());
        putString(values, "eventId", item.getEventId());
        putString(values, "inviteeUserId", item.getInviteeUserId());
        putString(values, "eventOwnerId", item.getEventOwnerId());
        putString(values, "status", item.getStatus());
        putString(values, "createdAt", item.getCreatedAt());
        putString(values, "updatedAt", item.getUpdatedAt());
        putString(values, "eventTitle", item.getEventTitle());
        putString(values, "eventLocation", item.getEventLocation());
        putString(values, "eventStartAt", item.getEventStartAt());
        putString(values, "eventEndAt", item.getEventEndAt());
        if (item.getExpiresAt() != null) {
            values.put("expiresAt", AttributeValue.fromN(Long.toString(item.getExpiresAt())));
        }
        return values;
    }

    private static void putString(
            java.util.Map<String, AttributeValue> target,
            String key,
            String value
    ) {
        if (value != null) target.put(key, AttributeValue.fromS(value));
    }

    private static String secretSantaPartition(String eventId, int shard) {
        return "EVENT#" + eventId + "#SHARD#" + String.format("%02d", shard);
    }

    @Override
    public List<Invitation> listByInviteeEmail(String inviteeEmail, int limit) {
        if (inviteeEmail == null || inviteeEmail.isBlank()) {
            return List.of();
        }

        int resolvedLimit = limit <= 0 ? 50 : Math.min(limit, 200);

        QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(inviteeEmail.trim().toLowerCase())
                        .build()))
                .limit(resolvedLimit)
                .scanIndexForward(false)
                .build();

        return table.query(request)
                .items()
                .stream()
                .map(DynamoDbInvitationsRepository::toDomain)
                .toList();
    }

    @Override
    @Cacheable(
            cacheNames = CacheConfig.INVITATIONS_BY_EVENT_CACHE,
            key = "#eventId + ':' + #limit",
            sync = true
    )
    public List<Invitation> listByEventId(String eventId, int limit) {
        if (eventId == null || eventId.isBlank()) {
            return List.of();
        }

        String normalizedEventId = eventId.trim();
        int resolvedLimit = limit <= 0 ? 50 : Math.min(limit, 200);
        try {
            DynamoDbIndex<DynamoInvitationItem> index = table.index("byEventId");
            QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                            .partitionValue(normalizedEventId)
                            .build()))
                    .limit(resolvedLimit)
                    .build();

            List<Invitation> out = new ArrayList<>();
            for (var page : index.query(request)) {
                for (var item : page.items()) {
                    out.add(toDomain(item));
                }
            }
            return out;
        } catch (ResourceNotFoundException e) {
            log.warn("Falling back to DynamoDB Scan for listByEventId; consider creating GSI byEventId (eventId={}, limit={})",
                    normalizedEventId,
                    resolvedLimit);
            if (failOnScanFallback) {
                throw new IllegalStateException("DynamoDB Scan fallback disabled for invitations.listByEventId; missing GSI byEventId", e);
            }
            scanFallbackCounter.increment();
            return scanByEventId(normalizedEventId, resolvedLimit);
        } catch (Exception e) {
            String msg = e.getMessage();
            if (msg != null && msg.toLowerCase().contains("byeventid")) {
                log.warn("Falling back to DynamoDB Scan for listByEventId; consider creating GSI byEventId (eventId={}, limit={})",
                        normalizedEventId,
                        resolvedLimit);
                if (failOnScanFallback) {
                    throw new IllegalStateException("DynamoDB Scan fallback disabled for invitations.listByEventId; missing GSI byEventId", e);
                }
                scanFallbackCounter.increment();
                return scanByEventId(normalizedEventId, resolvedLimit);
            }
            throw e;
        }
    }

    @Override
    public List<Invitation> listAllByEventId(String eventId) {
        if (eventId == null || eventId.isBlank()) return List.of();
        String normalizedEventId = eventId.trim();
        try {
            DynamoDbIndex<DynamoInvitationItem> index = table.index("byEventId");
            QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                            .partitionValue(normalizedEventId)
                            .build()))
                    .build();
            List<Invitation> out = new ArrayList<>();
            for (var page : index.query(request)) {
                for (var item : page.items()) out.add(toDomain(item));
            }
            return List.copyOf(out);
        } catch (ResourceNotFoundException e) {
            throw new IllegalStateException("Secret Santa requires the invitations byEventId index", e);
        }
    }

    private List<Invitation> scanByEventId(String eventId, int limit) {
        Expression filter = Expression.builder()
                .expression("eventId = :eid")
                .putExpressionValue(":eid", AttributeValue.builder().s(eventId).build())
                .build();

        ScanEnhancedRequest request = ScanEnhancedRequest.builder()
                .filterExpression(filter)
                .limit(limit)
                .build();

        return table.scan(request)
                .items()
                .stream()
                .map(DynamoDbInvitationsRepository::toDomain)
                .toList();
    }

    @Override
    @CacheEvict(
            cacheNames = CacheConfig.INVITATIONS_BY_EVENT_CACHE,
            allEntries = true
    )
    public void delete(String inviteeEmail, String eventId) {
        if (inviteeEmail == null || inviteeEmail.isBlank() || eventId == null || eventId.isBlank()) {
            return;
        }
        Key key = Key.builder()
                .partitionValue(inviteeEmail.trim().toLowerCase())
                .sortValue(eventId.trim())
                .build();
        DynamoInvitationItem existing = table.getItem(r -> r.key(key).consistentRead(true));
        if (existing != null && Invitation.Status.accepted.name().equals(existing.getStatus())) {
            Invitation previous = toDomain(existing);
            Invitation rejected = new Invitation(
                    previous.getEventId(),
                    previous.getInviteeEmail(),
                    previous.getInviteeUserId(),
                    previous.getEventOwnerId(),
                    Invitation.Status.rejected,
                    previous.getCreatedAt(),
                    Instant.now(),
                    previous.getEventTitle(),
                    previous.getEventLocation(),
                    previous.getEventStartAt(),
                    previous.getEventEndAt());
            if (recordPostDrawDeparture(rejected)) {
                table.deleteItem(key);
                return;
            }
        }
        table.deleteItem(key);
    }

    @Override
    @CacheEvict(
            cacheNames = CacheConfig.INVITATIONS_BY_EVENT_CACHE,
            allEntries = true
    )
    public void deleteAllByEventId(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return;
        }
        String normalizedEventId = eventId.trim();
        try {
            DynamoDbIndex<DynamoInvitationItem> index = table.index("byEventId");
            QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                            .partitionValue(normalizedEventId)
                            .build()))
                    .build();
            for (var page : index.query(request)) {
                for (var item : page.items()) {
                    table.deleteItem(Key.builder()
                            .partitionValue(item.getInviteeEmail())
                            .sortValue(item.getEventId())
                            .build());
                }
            }
        } catch (ResourceNotFoundException e) {
            log.warn("[deleteAllByEventId] GSI byEventId not found, skipping deletion for eventId={}", normalizedEventId);
        }
    }

    @Override
    public List<Invitation> listAcceptedByInviteeEmail(String inviteeEmail, int limit) {
        return listByInviteeEmail(inviteeEmail, limit).stream()
                .filter(i -> i.getStatus() == Invitation.Status.accepted)
                .toList();
    }

    private static DynamoInvitationItem toItem(Invitation inv) {
        DynamoInvitationItem item = new DynamoInvitationItem();
        item.setInviteeEmail(inv.getInviteeEmail());
        item.setEventId(inv.getEventId());
        item.setInviteeUserId(inv.getInviteeUserId());
        item.setEventOwnerId(inv.getEventOwnerId());
        item.setStatus(inv.getStatus().name());
        item.setCreatedAt(inv.getCreatedAt().toString());
        item.setUpdatedAt(inv.getUpdatedAt().toString());
        item.setEventTitle(inv.getEventTitle());
        item.setEventLocation(inv.getEventLocation());
        item.setEventStartAt(inv.getEventStartAt().toString());
        item.setEventEndAt(inv.getEventEndAt().toString());
        item.setExpiresAt(computeExpiresAt(inv));
        return item;
    }

    private static Long computeExpiresAt(Invitation inv) {
        if (inv == null) return null;
        try {
            if (inv.getStatus() == Invitation.Status.invited) {
                Instant end = inv.getEventEndAt();
                if (end == null) return null;
                return end.plus(7, ChronoUnit.DAYS).getEpochSecond();
            }
            Instant updated = inv.getUpdatedAt();
            if (updated == null) return null;
            return updated.getEpochSecond();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Invitation toDomain(DynamoInvitationItem item) {
        Instant createdAt = item.getCreatedAt() != null ? Instant.parse(item.getCreatedAt()) : Instant.EPOCH;
        Instant updatedAt = item.getUpdatedAt() != null ? Instant.parse(item.getUpdatedAt()) : createdAt;
        Instant startAt = item.getEventStartAt() != null ? Instant.parse(item.getEventStartAt()) : createdAt;
        Instant endAt = item.getEventEndAt() != null ? Instant.parse(item.getEventEndAt()) : startAt;

        Invitation.Status status;
        try {
            status = Invitation.Status.valueOf(item.getStatus());
        } catch (Exception e) {
            status = Invitation.Status.invited;
        }

        return new Invitation(
                item.getEventId(),
                item.getInviteeEmail(),
                item.getInviteeUserId(),
                item.getEventOwnerId(),
                status,
                createdAt,
                updatedAt,
                item.getEventTitle() != null ? item.getEventTitle() : "",
                item.getEventLocation(),
                startAt,
                endAt
        );
    }
}
