package com.ones.api.adapters.outbound.dynamodb;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbAttribute;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

@DynamoDbBean
public class DynamoEventProfessionalItem {
    private String eventId;
    private String associationKey;
    private String ownerType;
    private String ownerId;
    private String role;
    private String assignedBy;
    private String notifiedUserId;
    private String assignedAt;
    private String recipientSortKey;
    private Boolean notificationEmailSent;
    private Long notificationEmailClaimedUntil;

    @DynamoDbPartitionKey
    @DynamoDbSecondarySortKey(indexNames = "byRecipient")
    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    @DynamoDbSortKey
    public String getAssociationKey() { return associationKey; }
    public void setAssociationKey(String associationKey) { this.associationKey = associationKey; }

    @DynamoDbAttribute("ownerType")
    public String getOwnerType() { return ownerType; }
    public void setOwnerType(String ownerType) { this.ownerType = ownerType; }

    @DynamoDbAttribute("ownerId")
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }

    @DynamoDbAttribute("role")
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    @DynamoDbAttribute("assignedBy")
    public String getAssignedBy() { return assignedBy; }
    public void setAssignedBy(String assignedBy) { this.assignedBy = assignedBy; }

    @DynamoDbSecondaryPartitionKey(indexNames = "byRecipient")
    @DynamoDbSecondarySortKey(indexNames = "byEventRecipient")
    public String getNotifiedUserId() { return notifiedUserId; }
    public void setNotifiedUserId(String notifiedUserId) { this.notifiedUserId = notifiedUserId; }

    @DynamoDbAttribute("assignedAt")
    public String getAssignedAt() { return assignedAt; }
    public void setAssignedAt(String assignedAt) { this.assignedAt = assignedAt; }

    @DynamoDbSecondarySortKey(indexNames = "byRecipient")
    public String getRecipientSortKey() { return recipientSortKey; }
    public void setRecipientSortKey(String recipientSortKey) { this.recipientSortKey = recipientSortKey; }

    @DynamoDbAttribute("notificationEmailSent")
    public Boolean getNotificationEmailSent() { return notificationEmailSent; }
    public void setNotificationEmailSent(Boolean notificationEmailSent) {
        this.notificationEmailSent = notificationEmailSent;
    }

    @DynamoDbAttribute("notificationEmailClaimedUntil")
    public Long getNotificationEmailClaimedUntil() { return notificationEmailClaimedUntil; }
    public void setNotificationEmailClaimedUntil(Long notificationEmailClaimedUntil) {
        this.notificationEmailClaimedUntil = notificationEmailClaimedUntil;
    }
}
