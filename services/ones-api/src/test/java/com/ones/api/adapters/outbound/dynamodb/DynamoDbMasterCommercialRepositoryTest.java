package com.ones.api.adapters.outbound.dynamodb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.ones.api.domain.masterevents.MasterPackageRequest;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

class DynamoDbMasterCommercialRepositoryTest {

    @Test
    void firstPageQueryDoesNotSendUnusedSortKeyAlias() {
        DynamoDbClient dynamo = mock(DynamoDbClient.class);
        when(dynamo.query(any(QueryRequest.class))).thenReturn(
                QueryResponse.builder().items(List.of()).lastEvaluatedKey(Map.of()).build());
        var repository = repository(dynamo);

        repository.listByMasterAndStatus("master-1", MasterPackageRequest.Status.PENDING, 20, null);

        var queries = org.mockito.ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamo, times(16)).query(queries.capture());
        for (QueryRequest query : queries.getAllValues()) {
            assertEquals("#pk = :pk", query.keyConditionExpression());
            assertEquals(Map.of("#pk", "gsi1pk"), query.expressionAttributeNames());
            assertEquals(Set.of(":pk"), query.expressionAttributeValues().keySet());
        }
    }

    @Test
    void cursorQueryIncludesTheSortKeyAliasAndValue() {
        DynamoDbClient dynamo = mock(DynamoDbClient.class);
        when(dynamo.query(any(QueryRequest.class))).thenReturn(
                QueryResponse.builder().items(List.of()).lastEvaluatedKey(Map.of()).build());
        var repository = repository(dynamo);

        repository.listByMasterAndStatus("master-1", MasterPackageRequest.Status.PENDING, 20, "cursor");

        var query = org.mockito.ArgumentCaptor.forClass(QueryRequest.class);
        verify(dynamo, times(16)).query(query.capture());
        QueryRequest first = query.getAllValues().get(0);
        assertEquals("#pk = :pk AND #sk < :after", first.keyConditionExpression());
        assertEquals(Map.of("#pk", "gsi1pk", "#sk", "gsi1sk"), first.expressionAttributeNames());
        assertEquals("cursor", first.expressionAttributeValues().get(":after").s());
    }

    @Test
    void ownerListReadsNumericRevisionAttribute() {
        DynamoDbClient dynamo = mock(DynamoDbClient.class);
        stubRequestOnFirstShard(dynamo);
        var repository = repository(dynamo);

        var page = repository.listByOwnerAndClone("owner-1", "clone-1", 20, null);

        assertEquals(1, page.items().size());
        assertEquals(1L, page.items().get(0).revision());
    }

    @Test
    void masterAdminListReadsNumericRevisionAttribute() {
        DynamoDbClient dynamo = mock(DynamoDbClient.class);
        stubRequestOnFirstShard(dynamo);
        var repository = repository(dynamo);

        var page = repository.listByMasterAndStatus(
                "master-1", MasterPackageRequest.Status.PENDING, 20, null);

        assertEquals(1, page.items().size());
        assertEquals(1L, page.items().get(0).revision());
    }

    private static void stubRequestOnFirstShard(DynamoDbClient dynamo) {
        when(dynamo.query(any(QueryRequest.class))).thenAnswer(invocation -> {
            QueryRequest request = invocation.getArgument(0);
            String partition = request.expressionAttributeValues().get(":pk").s();
            List<Map<String, AttributeValue>> items = partition.endsWith("#SHARD#0")
                    ? List.of(requestItem())
                    : List.of();
            return QueryResponse.builder().items(items).lastEvaluatedKey(Map.of()).build();
        });
    }

    private static Map<String, AttributeValue> requestItem() {
        String timestamp = "2026-12-11T05:21:57.775262075Z";
        return Map.ofEntries(
                Map.entry("requestId", stringValue("request-1")),
                Map.entry("masterEventId", stringValue("master-1")),
                Map.entry("cloneEventId", stringValue("clone-1")),
                Map.entry("requesterId", stringValue("owner-1")),
                Map.entry("bibNumbers", AttributeValue.builder().ss("1050").build()),
                Map.entry("status", stringValue("PENDING")),
                Map.entry("packageName", stringValue("Official package")),
                Map.entry("packagePrice", stringValue("10")),
                Map.entry("packageCurrency", stringValue("COP")),
                Map.entry("createdAt", stringValue(timestamp)),
                Map.entry("updatedAt", stringValue(timestamp)),
                Map.entry("revision", AttributeValue.builder().n("1").build()),
                Map.entry("idempotencyFingerprint", stringValue("fingerprint")));
    }

    private static AttributeValue stringValue(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private static DynamoDbMasterCommercialRepository repository(DynamoDbClient dynamo) {
        return new DynamoDbMasterCommercialRepository(
                dynamo,
                new SimpleMeterRegistry(),
                "master-requests",
                "master-audit",
                "master-approvals");
    }

}
