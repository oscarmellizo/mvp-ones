package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.photobatches.ports.PhotoBatchesRepository;
import com.ones.api.domain.photos.PhotoBatch;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

@Repository
public class DynamoDbPhotoBatchesRepository implements PhotoBatchesRepository {
    private final DynamoDbTable<DynamoPhotoBatchItem> table;
    private final DynamoDbClient dynamoDbClient;
    private final String tableName;

    public DynamoDbPhotoBatchesRepository(
            DynamoDbEnhancedClient enhancedClient,
            DynamoDbClient dynamoDbClient,
            @Value("${ones.dynamodb.photo-batches-table-name:ones-photo-batches}") String tableName
    ) {
        this.dynamoDbClient = dynamoDbClient;
        this.tableName = tableName;
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoPhotoBatchItem.class));
    }

    @Override
    public PhotoBatch create(PhotoBatch batch) {
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoPhotoBatchItem.class)
                    .item(toItem(batch))
                    .conditionExpression(Expression.builder().expression("attribute_not_exists(batchId)").build())
                    .build());
            return batch;
        } catch (ConditionalCheckFailedException e) {
            throw new IllegalStateException("Photo batch id already exists", e);
        }
    }

    @Override
    public Optional<PhotoBatch> findById(String batchId) {
        return Optional.ofNullable(table.getItem(Key.builder().partitionValue(batchId).build()))
                .map(DynamoDbPhotoBatchesRepository::toDomain);
    }

    @Override
    public boolean markQueued(String batchId, String expectedStatus, String updatedAt) {
        return updateStatus(batchId, expectedStatus, "QUEUED", updatedAt);
    }

    @Override
    public boolean markCancelled(String batchId, String uploaderUserId, String updatedAt) {
        try {
            dynamoDbClient.updateItem(UpdateItemRequest.builder()
                    .tableName(tableName)
                    .key(Map.of("batchId", AttributeValue.fromS(batchId)))
                    .updateExpression("SET #status = :cancelled, updatedAt = :updatedAt")
                    .conditionExpression("uploaderUserId = :uploader AND #status = :uploading")
                    .expressionAttributeNames(Map.of("#status", "status"))
                    .expressionAttributeValues(Map.of(
                            ":cancelled", AttributeValue.fromS("CANCELLED"),
                            ":updatedAt", AttributeValue.fromS(updatedAt),
                            ":uploader", AttributeValue.fromS(uploaderUserId),
                            ":uploading", AttributeValue.fromS("UPLOADING")))
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false;
        }
    }

    private boolean updateStatus(String batchId, String expectedStatus, String nextStatus, String updatedAt) {
        try {
            dynamoDbClient.updateItem(UpdateItemRequest.builder()
                    .tableName(tableName)
                    .key(Map.of("batchId", AttributeValue.fromS(batchId)))
                    .updateExpression("SET #status = :next, updatedAt = :updatedAt")
                    .conditionExpression("#status = :expected")
                    .expressionAttributeNames(Map.of("#status", "status"))
                    .expressionAttributeValues(Map.of(
                            ":next", AttributeValue.fromS(nextStatus),
                            ":updatedAt", AttributeValue.fromS(updatedAt),
                            ":expected", AttributeValue.fromS(expectedStatus)))
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false;
        }
    }

    private static DynamoPhotoBatchItem toItem(PhotoBatch batch) {
        DynamoPhotoBatchItem item = new DynamoPhotoBatchItem();
        item.setBatchId(batch.batchId());
        item.setEventId(batch.eventId());
        item.setUploaderUserId(batch.uploaderUserId());
        item.setEventCreatedSortKey(batch.createdAt() + "#" + batch.batchId());
        item.setUploaderCreatedSortKey(batch.createdAt() + "#" + batch.batchId());
        item.setObjectKey(batch.objectKey());
        item.setMultipartUploadId(batch.multipartUploadId());
        item.setOriginalFilename(batch.originalFilename());
        item.setCompressedSizeBytes(batch.compressedSizeBytes());
        item.setProfessionalUploader(batch.professionalUploader());
        item.setStatus(batch.status());
        item.setAcceptedCount(batch.acceptedCount());
        item.setSkippedCount(batch.skippedCount());
        item.setFailedCount(batch.failedCount());
        item.setTotalEntries(batch.totalEntries());
        item.setErrorSummary(batch.errorSummary());
        item.setCreatedAt(batch.createdAt().toString());
        item.setUpdatedAt(batch.updatedAt().toString());
        return item;
    }

    private static PhotoBatch toDomain(DynamoPhotoBatchItem item) {
        return new PhotoBatch(
                item.getBatchId(), item.getEventId(), item.getUploaderUserId(), item.getObjectKey(),
                item.getMultipartUploadId(), item.getOriginalFilename(),
                item.getCompressedSizeBytes() == null ? 0L : item.getCompressedSizeBytes(),
                Boolean.TRUE.equals(item.getProfessionalUploader()),
                item.getStatus(),
                item.getAcceptedCount() == null ? 0 : item.getAcceptedCount(),
                item.getSkippedCount() == null ? 0 : item.getSkippedCount(),
                item.getFailedCount() == null ? 0 : item.getFailedCount(),
                item.getTotalEntries() == null ? 0 : item.getTotalEntries(),
                item.getErrorSummary(),
                item.getCreatedAt() == null ? Instant.EPOCH : Instant.parse(item.getCreatedAt()),
                item.getUpdatedAt() == null ? Instant.EPOCH : Instant.parse(item.getUpdatedAt())
        );
    }
}
