package com.ones.api.adapters.outbound.dynamodb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.ones.api.domain.invitations.Invitation;
import com.ones.api.domain.masterevents.MasterAuditEntry;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;

class DynamoDbMasterCollaboratorsRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void assignmentWritesPhotographerAndGuestMembershipInOneTransaction() {
        DynamoDbClient dynamoDb = mock(DynamoDbClient.class);
        var repository = new DynamoDbMasterCollaboratorsRepository(
                dynamoDb,
                mock(DynamoDbEnhancedClient.class),
                new SimpleMeterRegistry(),
                "collaborators",
                "audit",
                "invitations");

        repository.assignPhotographer(
                "master-1",
                "user-1",
                NOW,
                audit("assigned"),
                guestMembership());

        var request = capturedTransaction(dynamoDb);
        assertEquals(18, request.transactItems().size());
        assertTrue(request.transactItems().stream()
                .map(TransactWriteItem::put)
                .filter(put -> put != null && "invitations".equals(put.tableName()))
                .anyMatch(put -> "accepted".equals(put.item().get("status").s())
                        && "photographer@example.com".equals(put.item().get("inviteeEmail").s())));
    }

    @Test
    void revocationRemovesPhotographerAndGuestMembershipInOneTransaction() {
        DynamoDbClient dynamoDb = mock(DynamoDbClient.class);
        var repository = new DynamoDbMasterCollaboratorsRepository(
                dynamoDb,
                mock(DynamoDbEnhancedClient.class),
                new SimpleMeterRegistry(),
                "collaborators",
                "audit",
                "invitations");

        repository.revoke("master-1", "user-1", audit("revoked"), "photographer@example.com");

        var request = capturedTransaction(dynamoDb);
        assertEquals(18, request.transactItems().size());
        assertTrue(request.transactItems().stream()
                .map(TransactWriteItem::delete)
                .filter(delete -> delete != null && "invitations".equals(delete.tableName()))
                .anyMatch(delete -> "photographer@example.com".equals(
                        delete.key().get("inviteeEmail").s())));
    }

    private static TransactWriteItemsRequest capturedTransaction(DynamoDbClient dynamoDb) {
        var captor = org.mockito.ArgumentCaptor.forClass(TransactWriteItemsRequest.class);
        verify(dynamoDb).transactWriteItems(captor.capture());
        return captor.getValue();
    }

    private static Invitation guestMembership() {
        return new Invitation(
                "master-1",
                "photographer@example.com",
                "user-1",
                "owner-1",
                Invitation.Status.accepted,
                NOW,
                NOW,
                "Race",
                "Bogota",
                NOW,
                NOW.plusSeconds(3600));
    }

    private static MasterAuditEntry audit(String action) {
        return new MasterAuditEntry(
                "audit-" + action,
                "master-1",
                null,
                null,
                "admin-1",
                "admin@ones.events",
                "COLLABORATOR",
                "user-1",
                action,
                null,
                action,
                null,
                "SUCCESS",
                NOW);
    }
}
