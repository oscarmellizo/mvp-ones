package com.ones.api.adapters.outbound.dynamodb;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbAttribute;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;

@DynamoDbBean
public class DynamoPhotoBatchItem {
    private String batchId;
    private String eventId;
    private String eventCreatedSortKey;
    private String uploaderUserId;
    private String uploaderCreatedSortKey;
    private String objectKey;
    private String multipartUploadId;
    private String originalFilename;
    private Long compressedSizeBytes;
    private Boolean professionalUploader;
    private String status;
    private Integer acceptedCount;
    private Integer skippedCount;
    private Integer failedCount;
    private Integer totalEntries;
    private String errorSummary;
    private String createdAt;
    private String updatedAt;

    @DynamoDbPartitionKey
    public String getBatchId() { return batchId; }
    public void setBatchId(String batchId) { this.batchId = batchId; }

    @DynamoDbSecondaryPartitionKey(indexNames = {"byEventId"})
    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    @DynamoDbSecondarySortKey(indexNames = {"byEventId"})
    public String getEventCreatedSortKey() { return eventCreatedSortKey; }
    public void setEventCreatedSortKey(String eventCreatedSortKey) { this.eventCreatedSortKey = eventCreatedSortKey; }

    @DynamoDbSecondaryPartitionKey(indexNames = {"byUploader"})
    public String getUploaderUserId() { return uploaderUserId; }
    public void setUploaderUserId(String uploaderUserId) { this.uploaderUserId = uploaderUserId; }

    @DynamoDbSecondarySortKey(indexNames = {"byUploader"})
    public String getUploaderCreatedSortKey() { return uploaderCreatedSortKey; }
    public void setUploaderCreatedSortKey(String uploaderCreatedSortKey) { this.uploaderCreatedSortKey = uploaderCreatedSortKey; }

    @DynamoDbAttribute("objectKey")
    public String getObjectKey() { return objectKey; }
    public void setObjectKey(String objectKey) { this.objectKey = objectKey; }

    @DynamoDbAttribute("multipartUploadId")
    public String getMultipartUploadId() { return multipartUploadId; }
    public void setMultipartUploadId(String multipartUploadId) { this.multipartUploadId = multipartUploadId; }

    @DynamoDbAttribute("originalFilename")
    public String getOriginalFilename() { return originalFilename; }
    public void setOriginalFilename(String originalFilename) { this.originalFilename = originalFilename; }

    @DynamoDbAttribute("compressedSizeBytes")
    public Long getCompressedSizeBytes() { return compressedSizeBytes; }
    public void setCompressedSizeBytes(Long compressedSizeBytes) { this.compressedSizeBytes = compressedSizeBytes; }

    @DynamoDbAttribute("professionalUploader")
    public Boolean getProfessionalUploader() { return professionalUploader; }
    public void setProfessionalUploader(Boolean professionalUploader) {
        this.professionalUploader = professionalUploader;
    }

    @DynamoDbAttribute("status")
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    @DynamoDbAttribute("acceptedCount")
    public Integer getAcceptedCount() { return acceptedCount; }
    public void setAcceptedCount(Integer acceptedCount) { this.acceptedCount = acceptedCount; }

    @DynamoDbAttribute("skippedCount")
    public Integer getSkippedCount() { return skippedCount; }
    public void setSkippedCount(Integer skippedCount) { this.skippedCount = skippedCount; }

    @DynamoDbAttribute("failedCount")
    public Integer getFailedCount() { return failedCount; }
    public void setFailedCount(Integer failedCount) { this.failedCount = failedCount; }

    @DynamoDbAttribute("totalEntries")
    public Integer getTotalEntries() { return totalEntries; }
    public void setTotalEntries(Integer totalEntries) { this.totalEntries = totalEntries; }

    @DynamoDbAttribute("errorSummary")
    public String getErrorSummary() { return errorSummary; }
    public void setErrorSummary(String errorSummary) { this.errorSummary = errorSummary; }

    @DynamoDbAttribute("createdAt")
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    @DynamoDbAttribute("updatedAt")
    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
