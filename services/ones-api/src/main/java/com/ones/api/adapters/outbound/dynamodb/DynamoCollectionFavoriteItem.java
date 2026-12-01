package com.ones.api.adapters.outbound.dynamodb;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

@DynamoDbBean
public class DynamoCollectionFavoriteItem {
    private String userId;
    private String collectionId;
    private String collectionShardKey;
    private String createdAt;

    @DynamoDbPartitionKey
    @DynamoDbSecondarySortKey(indexNames = "byCollectionShard")
    public String getUserId() { return userId; }
    public void setUserId(String value) { userId = value; }

    @DynamoDbSortKey
    public String getCollectionId() { return collectionId; }
    public void setCollectionId(String value) { collectionId = value; }

    @DynamoDbSecondaryPartitionKey(indexNames = "byCollectionShard")
    public String getCollectionShardKey() { return collectionShardKey; }
    public void setCollectionShardKey(String value) { collectionShardKey = value; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String value) { createdAt = value; }
}
