package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.eventprofessionals.ports.EventProfessionalsRepository;
import com.ones.api.domain.professionalprofiles.EventProfessionalAssociation;
import com.ones.api.domain.professionalprofiles.ProfessionalRole;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

@Repository
public class DynamoDbEventProfessionalsRepository implements EventProfessionalsRepository {
    private final DynamoDbTable<DynamoEventProfessionalItem> table;
    private final DynamoDbClient dynamoDbClient;
    private final String tableName;

    public DynamoDbEventProfessionalsRepository(
            DynamoDbEnhancedClient client,
            DynamoDbClient dynamoDbClient,
            @Value("${ones.dynamodb.event-professionals-table-name:ones-dev-event-professionals}") String tableName
    ) {
        this.dynamoDbClient = dynamoDbClient;
        this.tableName = tableName;
        table = client.table(tableName, TableSchema.fromBean(DynamoEventProfessionalItem.class));
    }

    @Override
    public Optional<EventProfessionalAssociation> find(String eventId, String associationKey) {
        return Optional.ofNullable(table.getItem(Key.builder()
                        .partitionValue(eventId).sortValue(associationKey).build()))
                .map(DynamoDbEventProfessionalsRepository::toDomain);
    }

    @Override
    public EventProfessionalAssociation add(EventProfessionalAssociation association) {
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoEventProfessionalItem.class)
                    .item(toItem(association))
                    .conditionExpression(Expression.builder()
                            .expression("attribute_not_exists(eventId) AND attribute_not_exists(associationKey)")
                            .build())
                    .build());
            return association;
        } catch (ConditionalCheckFailedException e) {
            return find(association.eventId(), association.associationKey()).orElseThrow(
                    () -> new IllegalStateException("Event professional association write conflicted", e));
        }
    }

    @Override
    public void remove(String eventId, String associationKey) {
        table.deleteItem(Key.builder().partitionValue(eventId).sortValue(associationKey).build());
    }

    @Override
    public List<EventProfessionalAssociation> listByEvent(String eventId, int limit) {
        return PageIterable.create(table.query(r -> r.queryConditional(QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(eventId).build()))
                        .limit(normalizeLimit(limit))))
                .items()
                .stream()
                .limit(normalizeLimit(limit))
                .map(DynamoDbEventProfessionalsRepository::toDomain)
                .toList();
    }

    @Override
    public List<EventProfessionalAssociation> listNotifications(String userId, int limit) {
        DynamoDbIndex<DynamoEventProfessionalItem> index = table.index("byRecipient");
        return PageIterable.create(index.query(r -> r.queryConditional(QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(userId).build()))
                        .limit(normalizeLimit(limit))
                        .scanIndexForward(false)))
                .items()
                .stream()
                .limit(normalizeLimit(limit))
                .map(DynamoDbEventProfessionalsRepository::toDomain)
                .toList();
    }

    @Override
    public boolean hasRecipientAssociation(String eventId, String userId) {
        DynamoDbIndex<DynamoEventProfessionalItem> index = table.index("byEventRecipient");
        return index.query(r -> r.queryConditional(QueryConditional.keyEqualTo(
                        Key.builder().partitionValue(eventId).sortValue(userId).build()))
                        .limit(1))
                .stream()
                .flatMap(page -> page.items().stream())
                .findFirst()
                .isPresent();
    }

    @Override
    public boolean isNotificationEmailSent(String eventId, String associationKey) {
        var item = table.getItem(r -> r.key(Key.builder()
                .partitionValue(eventId).sortValue(associationKey).build()).consistentRead(true));
        return item != null && Boolean.TRUE.equals(item.getNotificationEmailSent());
    }

    @Override
    public boolean claimNotificationEmail(
            String eventId, String associationKey, Instant now, Instant claimedUntil
    ) {
        try {
            dynamoDbClient.updateItem(UpdateItemRequest.builder()
                    .tableName(tableName)
                    .key(java.util.Map.of(
                            "eventId", AttributeValue.fromS(eventId),
                            "associationKey", AttributeValue.fromS(associationKey)))
                    .updateExpression("SET notificationEmailClaimedUntil = :lease")
                    .conditionExpression("attribute_exists(eventId) "
                            + "AND (attribute_not_exists(notificationEmailSent) OR notificationEmailSent = :false) "
                            + "AND (attribute_not_exists(notificationEmailClaimedUntil) "
                            + "OR notificationEmailClaimedUntil <= :now)")
                    .expressionAttributeValues(java.util.Map.of(
                            ":lease", AttributeValue.fromN(Long.toString(claimedUntil.toEpochMilli())),
                            ":now", AttributeValue.fromN(Long.toString(now.toEpochMilli())),
                            ":false", AttributeValue.fromBool(false)))
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false;
        }
    }

    @Override
    public void releaseNotificationEmailClaim(String eventId, String associationKey) {
        dynamoDbClient.updateItem(UpdateItemRequest.builder()
                .tableName(tableName)
                .key(java.util.Map.of(
                        "eventId", AttributeValue.fromS(eventId),
                        "associationKey", AttributeValue.fromS(associationKey)))
                .updateExpression("REMOVE notificationEmailClaimedUntil")
                .conditionExpression("attribute_exists(eventId) AND "
                        + "(attribute_not_exists(notificationEmailSent) OR notificationEmailSent = :false)")
                .expressionAttributeValues(java.util.Map.of(
                        ":false", AttributeValue.fromBool(false)))
                .build());
    }

    @Override
    public void markNotificationEmailSent(String eventId, String associationKey) {
        dynamoDbClient.updateItem(UpdateItemRequest.builder()
                .tableName(tableName)
                .key(java.util.Map.of(
                        "eventId", AttributeValue.fromS(eventId),
                        "associationKey", AttributeValue.fromS(associationKey)))
                .updateExpression("SET notificationEmailSent = :sent REMOVE notificationEmailClaimedUntil")
                .conditionExpression("attribute_exists(eventId)")
                .expressionAttributeValues(java.util.Map.of(":sent", AttributeValue.fromBool(true)))
                .build());
    }

    private static int normalizeLimit(int limit) {
        return limit <= 0 ? 50 : Math.min(limit, 100);
    }

    private static DynamoEventProfessionalItem toItem(EventProfessionalAssociation value) {
        DynamoEventProfessionalItem item = new DynamoEventProfessionalItem();
        item.setEventId(value.eventId());
        item.setAssociationKey(value.associationKey());
        item.setOwnerType(value.ownerType());
        item.setOwnerId(value.ownerId());
        item.setRole(value.role().name());
        item.setAssignedBy(value.assignedBy());
        item.setNotifiedUserId(value.notifiedUserId());
        item.setAssignedAt(value.assignedAt().toString());
        item.setRecipientSortKey(value.assignedAt() + "#" + value.eventId() + "#" + value.associationKey());
        return item;
    }

    private static EventProfessionalAssociation toDomain(DynamoEventProfessionalItem item) {
        return new EventProfessionalAssociation(item.getEventId(), item.getAssociationKey(), item.getOwnerType(),
                item.getOwnerId(), ProfessionalRole.valueOf(item.getRole()), item.getAssignedBy(),
                item.getNotifiedUserId(), item.getAssignedAt() == null ? Instant.EPOCH : Instant.parse(item.getAssignedAt()));
    }
}
