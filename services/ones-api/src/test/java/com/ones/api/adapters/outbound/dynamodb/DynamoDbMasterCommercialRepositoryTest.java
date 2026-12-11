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

    private static DynamoDbMasterCommercialRepository repository(DynamoDbClient dynamo) {
        return new DynamoDbMasterCommercialRepository(
                dynamo,
                new SimpleMeterRegistry(),
                "master-requests",
                "master-audit",
                "master-approvals");
    }

}
