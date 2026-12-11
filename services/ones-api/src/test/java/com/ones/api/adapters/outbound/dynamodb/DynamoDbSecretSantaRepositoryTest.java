package com.ones.api.adapters.outbound.dynamodb;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.Test;

class DynamoDbSecretSantaRepositoryTest {

    @Test
    void queryWithoutSortPrefixOmitsUnusedSortKeyAlias() {
        var request = DynamoDbSecretSantaRepository.partitionQueryRequest(
                "secret-santa", "EVENT#1#SHARD#0", null);

        assertEquals("#pk = :pk", request.keyConditionExpression());
        assertEquals(Map.of("#pk", "pk"), request.expressionAttributeNames());
        assertEquals("EVENT#1#SHARD#0", request.expressionAttributeValues().get(":pk").s());
    }

    @Test
    void queryWithSortPrefixIncludesItsAliasAndValue() {
        var request = DynamoDbSecretSantaRepository.partitionQueryRequest(
                "secret-santa", "EVENT#1#SHARD#0", "OUTBOX#DRAW#");

        assertEquals("#pk = :pk AND begins_with(#sk, :prefix)", request.keyConditionExpression());
        assertEquals(Map.of("#pk", "pk", "#sk", "sk"), request.expressionAttributeNames());
        assertEquals("OUTBOX#DRAW#", request.expressionAttributeValues().get(":prefix").s());
    }
}
