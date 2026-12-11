package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.domain.invitations.Invitation;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.Delete;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;

@Repository
public class DynamoDbMasterCollaboratorsRepository implements MasterCollaboratorsRepository {

    private static final int REPLICAS = 16;
    private static final String BY_MASTER_INDEX = "byMasterShard";
    private static final String BY_USER_INDEX = "byUser";

    private final DynamoDbClient dynamoDbClient;
    private final DynamoDbTable<DynamoMasterCollaboratorItem> table;
    private final String tableName;
    private final String auditTableName;
    private final String invitationsTableName;
    private final Timer accessLookupTimer;
    private final Timer assignmentWriteTimer;
    private final Counter accessGrantedCounter;
    private final Counter accessDeniedCounter;

    public DynamoDbMasterCollaboratorsRepository(
            DynamoDbClient dynamoDbClient,
            DynamoDbEnhancedClient enhancedClient,
            MeterRegistry meterRegistry,
            @Value("${ones.dynamodb.master-collaborators-table-name:ones-master-collaborators}") String tableName,
            @Value("${ones.dynamodb.master-audit-table-name:ones-master-audit}") String auditTableName,
            @Value("${ones.dynamodb.invitations-table-name:ones-dev-event-invitations}") String invitationsTableName
    ) {
        this.dynamoDbClient = dynamoDbClient;
        this.tableName = tableName;
        this.auditTableName = auditTableName;
        this.invitationsTableName = invitationsTableName;
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoMasterCollaboratorItem.class));
        this.accessLookupTimer = Timer.builder("ones.master.collaborator.authorization.latency")
                .register(meterRegistry);
        this.assignmentWriteTimer = Timer.builder("ones.master.collaborator.assignment.latency")
                .register(meterRegistry);
        this.accessGrantedCounter = Counter.builder("ones.master.collaborator.authorization")
                .tag("result", "granted").register(meterRegistry);
        this.accessDeniedCounter = Counter.builder("ones.master.collaborator.authorization")
                .tag("result", "denied").register(meterRegistry);
    }

    @Override
    public void assignPhotographer(String eventId, String userId, Instant assignedAt) {
        assignPhotographer(eventId, userId, assignedAt, null);
    }

    @Override
    public void assignPhotographer(
            String eventId,
            String userId,
            Instant assignedAt,
            com.ones.api.domain.masterevents.MasterAuditEntry auditEntry
    ) {
        assignPhotographer(eventId, userId, assignedAt, auditEntry, null);
    }

    @Override
    public void assignPhotographer(
            String eventId,
            String userId,
            Instant assignedAt,
            com.ones.api.domain.masterevents.MasterAuditEntry auditEntry,
            Invitation guestMembership
    ) {
        assignmentWriteTimer.record(() -> {
            String createdAt = assignedAt.toString();
            List<TransactWriteItem> writes = new ArrayList<>(REPLICAS + 2);
            for (int replica = 0; replica < REPLICAS; replica++) {
                Map<String, AttributeValue> item = collaboratorItem(
                        eventId, userId, "PHOTOGRAPHER", createdAt, replica);
                writes.add(TransactWriteItem.builder()
                        .put(Put.builder().tableName(tableName).item(item).build())
                        .build());
            }
            if (auditEntry != null) writes.add(auditPut(auditEntry));
            if (guestMembership != null) {
                writes.add(TransactWriteItem.builder()
                        .put(photographerGuestPut(guestMembership))
                        .build());
            }
            dynamoDbClient.transactWriteItems(TransactWriteItemsRequest.builder()
                    .transactItems(writes)
                    .build());
        });
    }

    @Override
    public void revoke(String eventId, String userId) {
        revoke(eventId, userId, null);
    }

    @Override
    public void revoke(
            String eventId,
            String userId,
            com.ones.api.domain.masterevents.MasterAuditEntry auditEntry
    ) {
        revoke(eventId, userId, auditEntry, null);
    }

    @Override
    public void revoke(
            String eventId,
            String userId,
            com.ones.api.domain.masterevents.MasterAuditEntry auditEntry,
            String guestEmail
    ) {
        List<TransactWriteItem> writes = new ArrayList<>(REPLICAS + 2);
        for (int replica = 0; replica < REPLICAS; replica++) {
            String key = collaboratorKey(eventId, userId, replica);
            writes.add(TransactWriteItem.builder()
                    .delete(Delete.builder()
                            .tableName(tableName)
                            .key(Map.of("collaboratorKey", AttributeValue.builder().s(key).build()))
                            .build())
                    .build());
        }
        if (auditEntry != null) writes.add(auditPut(auditEntry));
        if (guestEmail != null && !guestEmail.isBlank()) {
            writes.add(TransactWriteItem.builder()
                    .delete(Delete.builder()
                            .tableName(invitationsTableName)
                            .key(Map.of(
                                    "inviteeEmail", string(guestEmail.trim().toLowerCase(java.util.Locale.ROOT)),
                                    "eventId", string(eventId)))
                            .build())
                    .build());
        }
        dynamoDbClient.transactWriteItems(TransactWriteItemsRequest.builder()
                .transactItems(writes)
                .build());
    }

    private TransactWriteItem auditPut(com.ones.api.domain.masterevents.MasterAuditEntry auditEntry) {
        return TransactWriteItem.builder().put(Put.builder()
                .tableName(auditTableName)
                .item(DynamoDbMasterCommercialRepository.auditItem(auditEntry))
                .conditionExpression("attribute_not_exists(auditId)")
                .build()).build();
    }

    private Put photographerGuestPut(Invitation invitation) {
        Map<String, AttributeValue> item = new LinkedHashMap<>();
        item.put("inviteeEmail", string(invitation.getInviteeEmail()));
        item.put("eventId", string(invitation.getEventId()));
        item.put("inviteeUserId", string(invitation.getInviteeUserId()));
        item.put("eventOwnerId", string(invitation.getEventOwnerId()));
        item.put("status", string(invitation.getStatus().name()));
        item.put("createdAt", string(invitation.getCreatedAt().toString()));
        item.put("updatedAt", string(invitation.getUpdatedAt().toString()));
        item.put("eventTitle", string(invitation.getEventTitle()));
        if (invitation.getEventLocation() != null) {
            item.put("eventLocation", string(invitation.getEventLocation()));
        }
        item.put("eventStartAt", string(invitation.getEventStartAt().toString()));
        item.put("eventEndAt", string(invitation.getEventEndAt().toString()));
        return Put.builder()
                .tableName(invitationsTableName)
                .item(item)
                .build();
    }

    @Override
    public boolean hasPhotographerAccess(String eventId, String userId) {
        return accessLookupTimer.record(() -> {
            int replica = ThreadLocalRandom.current().nextInt(REPLICAS);
            Map<String, AttributeValue> response = dynamoDbClient.getItem(GetItemRequest.builder()
                    .tableName(tableName)
                    .key(Map.of("collaboratorKey",
                            AttributeValue.builder().s(collaboratorKey(eventId, userId, replica)).build()))
                    .consistentRead(true)
                    .projectionExpression("role")
                    .build()).item();
            boolean allowed = response != null
                    && "PHOTOGRAPHER".equals(Optional.ofNullable(response.get("role"))
                            .map(AttributeValue::s).orElse(null));
            (allowed ? accessGrantedCounter : accessDeniedCounter).increment();
            return allowed;
        });
    }

    @Override
    public List<Collaborator> listByMasterEventId(String eventId, int limit) {
        int pageSize = Math.max(1, Math.min(limit, 100));
        DynamoDbIndex<DynamoMasterCollaboratorItem> index = table.index(BY_MASTER_INDEX);
        Map<String, Collaborator> unique = new LinkedHashMap<>();
        for (int replica = 0; replica < REPLICAS; replica++) {
            QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder()
                            .partitionValue("MASTER#" + eventId + "#SHARD#" + replica)
                            .build()))
                    .limit(pageSize)
                    .build();
            PageIterable<DynamoMasterCollaboratorItem> pages = PageIterable.create(index.query(request));
            pages.iterator().next().items().stream()
                    .map(DynamoDbMasterCollaboratorsRepository::toDomain)
                    .forEach(collaborator -> unique.putIfAbsent(collaborator.userId(), collaborator));
        }
        return unique.values().stream()
                .sorted(Comparator.comparing(Collaborator::userId))
                .limit(pageSize)
                .toList();
    }

    @Override
    public List<Collaborator> listByUserId(String userId, int limit) {
        DynamoDbIndex<DynamoMasterCollaboratorItem> index = table.index(BY_USER_INDEX);
        QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(userId).build()))
                .limit(Math.max(1, Math.min(limit, 100)))
                .build();
        return PageIterable.create(index.query(request)).iterator().next().items().stream()
                .map(DynamoDbMasterCollaboratorsRepository::toDomain)
                .toList();
    }

    private static Map<String, AttributeValue> collaboratorItem(
            String eventId,
            String userId,
            String role,
            String assignedAt,
            int replica
    ) {
        Map<String, AttributeValue> item = new LinkedHashMap<>();
        item.put("collaboratorKey", string(collaboratorKey(eventId, userId, replica)));
        item.put("eventId", string(eventId));
        item.put("userId", string(userId));
        item.put("role", string(role));
        item.put("assignedAt", string(assignedAt));
        item.put("gsi1pk", string("MASTER#" + eventId + "#SHARD#" + replica));
        item.put("gsi1sk", string(userId));
        if (replica == 0) {
            item.put("gsi2pk", string(userId));
            item.put("gsi2sk", string(eventId));
        }
        return item;
    }

    private static AttributeValue string(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private static String collaboratorKey(String eventId, String userId, int replica) {
        return "MASTER#" + eventId + "#USER#" + userId + "#COPY#" + replica;
    }

    private static Collaborator toDomain(DynamoMasterCollaboratorItem item) {
        return new Collaborator(item.getEventId(), item.getUserId(), item.getRole(),
                Instant.parse(item.getAssignedAt()));
    }
}
