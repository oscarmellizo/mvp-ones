package com.ones.api.adapters.outbound.dynamodb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterBibDetection;

import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;

class DynamoDbMasterDetectionRepositoryTest {
    @Test
    void listUsesShardedStatusIndexAndReturnsCursor() {
        DynamoDbClient dynamo = mock(DynamoDbClient.class);
        var item = Map.of(
                "detectionId", s("detection-1"),
                "masterEventId", s("master-1"),
                "photoId", s("photo-1"),
                "bibNumber", s("123"),
                "detectedBib", s("123"),
                "confidence", n("99.2"),
                "status", s(MasterBibDetection.REVIEW_REQUIRED),
                "capturedAt", s("2026-06-01T12:00:00Z"),
                "revision", n("1"));
        var lastKey = Map.of(
                "detectionId", s("detection-1"),
                "gsi3pk", s("MASTER#master-1#STATUS#REVIEW_REQUIRED#SHARD#0"),
                "gsi3sk", s("2026-06-01T12:00:00Z#detection-1"));
        when(dynamo.query(any(QueryRequest.class))).thenReturn(
                QueryResponse.builder().items(item).lastEvaluatedKey(lastKey).build());
        var repository = new DynamoDbMasterDetectionRepository(dynamo, "detections", "audit");

        var page = repository.list("master-1", MasterBibDetection.REVIEW_REQUIRED, 10, null);

        assertEquals(1, page.items().size());
        assertEquals("123", page.items().get(0).bibNumber());
        assertNotNull(page.nextCursor());
        var query = org.mockito.ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamo).query(query.capture());
        assertEquals("byMasterStatus", query.getValue().indexName());
        assertTrue(query.getValue().keyConditionExpression().contains("gsi3pk"));
    }

    @Test
    void reviewWritesDetectionAndAuditAtomically() {
        DynamoDbClient dynamo = mock(DynamoDbClient.class);
        var repository = new DynamoDbMasterDetectionRepository(dynamo, "detections", "audit");
        Instant now = Instant.parse("2026-06-01T12:00:00Z");
        var current = new MasterBibDetection(
                "detection-1", "master-1", "photo-1", "123", "123", 99,
                MasterBibDetection.REVIEW_REQUIRED, now, 1);
        var updated = new MasterBibDetection(
                "detection-1", "master-1", "photo-1", "123", "123", 99,
                MasterBibDetection.MATCHABLE, now, 2);
        var audit = new MasterAuditEntry(
                "detection-1#REV#2", "master-1", null, null, "admin-1",
                "admin@example.com", "BIB_DETECTION", "detection-1",
                "BIB_DETECTION_APPROVED", MasterBibDetection.REVIEW_REQUIRED,
                MasterBibDetection.MATCHABLE, "123", "SUCCESS", now, "photo-1");

        assertTrue(repository.review(current, updated, audit));

        var transaction = org.mockito.ArgumentCaptor.forClass(TransactWriteItemsRequest.class);
        verify(dynamo).transactWriteItems(transaction.capture());
        assertEquals(2, transaction.getValue().transactItems().size());
        assertNotNull(transaction.getValue().transactItems().get(0).update());
        assertNotNull(transaction.getValue().transactItems().get(1).put());
    }

    private static AttributeValue s(String value) {
        return AttributeValue.fromS(value);
    }

    private static AttributeValue n(String value) {
        return AttributeValue.fromN(value);
    }
}
