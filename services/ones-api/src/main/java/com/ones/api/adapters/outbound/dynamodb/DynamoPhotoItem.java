package com.ones.api.adapters.outbound.dynamodb;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbAttribute;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;

@DynamoDbBean
public class DynamoPhotoItem {

    private String photoId;

    private String eventId;
    private String eventSortKey;
    private String ownerType;
    private String ownerId;

    private String guestId;

    private String createdAt;
    private String uploadedAt;

    private String status;

    private String s3KeyOriginal;
    private String s3KeyMedium;
    private String s3KeySmall;

    private String ownerName;
    private String origin;

    private String sharedByUserId;
    private String sharedByName;
    private Boolean shared;
    private Integer processingAttempts;
    private String processingErrorCode;
    private Long processingLeaseUntilEpoch;
    private Long processingRetryAtEpoch;

    @DynamoDbPartitionKey
    @DynamoDbAttribute("photoId")
    public String getPhotoId() {
        return photoId;
    }

    public void setPhotoId(String photoId) {
        this.photoId = photoId;
    }

    @DynamoDbAttribute("eventId")
    @DynamoDbSecondaryPartitionKey(indexNames = {"byEventId"})
    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    @DynamoDbAttribute("eventSortKey")
    @DynamoDbSecondarySortKey(indexNames = {"byEventId"})
    public String getEventSortKey() {
        return eventSortKey;
    }

    public void setEventSortKey(String eventSortKey) {
        this.eventSortKey = eventSortKey;
    }

    @DynamoDbAttribute("ownerType")
    public String getOwnerType() {
        return ownerType;
    }

    public void setOwnerType(String ownerType) {
        this.ownerType = ownerType;
    }

    @DynamoDbAttribute("ownerId")
    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    @DynamoDbAttribute("guestId")
    @DynamoDbSecondaryPartitionKey(indexNames = {"byGuestId"})
    public String getGuestId() {
        return guestId;
    }

    public void setGuestId(String guestId) {
        this.guestId = guestId;
    }

    @DynamoDbAttribute("createdAt")
    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    @DynamoDbAttribute("uploadedAt")
    public String getUploadedAt() {
        return uploadedAt;
    }

    public void setUploadedAt(String uploadedAt) {
        this.uploadedAt = uploadedAt;
    }

    @DynamoDbAttribute("status")
    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    @DynamoDbAttribute("s3KeyOriginal")
    public String getS3KeyOriginal() {
        return s3KeyOriginal;
    }

    public void setS3KeyOriginal(String s3KeyOriginal) {
        this.s3KeyOriginal = s3KeyOriginal;
    }

    @DynamoDbAttribute("s3KeyMedium")
    public String getS3KeyMedium() {
        return s3KeyMedium;
    }

    public void setS3KeyMedium(String s3KeyMedium) {
        this.s3KeyMedium = s3KeyMedium;
    }

    @DynamoDbAttribute("s3KeySmall")
    public String getS3KeySmall() {
        return s3KeySmall;
    }

    public void setS3KeySmall(String s3KeySmall) {
        this.s3KeySmall = s3KeySmall;
    }

    @DynamoDbAttribute("ownerName")
    public String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(String ownerName) {
        this.ownerName = ownerName;
    }

    @DynamoDbAttribute("origin")
    public String getOrigin() {
        return origin;
    }

    public void setOrigin(String origin) {
        this.origin = origin;
    }

    @DynamoDbAttribute("sharedByUserId")
    public String getSharedByUserId() {
        return sharedByUserId;
    }

    public void setSharedByUserId(String sharedByUserId) {
        this.sharedByUserId = sharedByUserId;
    }

    @DynamoDbAttribute("sharedByName")
    public String getSharedByName() {
        return sharedByName;
    }

    public void setSharedByName(String sharedByName) {
        this.sharedByName = sharedByName;
    }

    @DynamoDbAttribute("shared")
    public Boolean getShared() {
        return shared;
    }

    public void setShared(Boolean shared) {
        this.shared = shared;
    }

    @DynamoDbAttribute("processingAttempts")
    public Integer getProcessingAttempts() {
        return processingAttempts;
    }

    public void setProcessingAttempts(Integer processingAttempts) {
        this.processingAttempts = processingAttempts;
    }

    @DynamoDbAttribute("processingErrorCode")
    public String getProcessingErrorCode() {
        return processingErrorCode;
    }

    public void setProcessingErrorCode(String processingErrorCode) {
        this.processingErrorCode = processingErrorCode;
    }

    @DynamoDbAttribute("processingLeaseUntilEpoch")
    public Long getProcessingLeaseUntilEpoch() {
        return processingLeaseUntilEpoch;
    }

    public void setProcessingLeaseUntilEpoch(Long processingLeaseUntilEpoch) {
        this.processingLeaseUntilEpoch = processingLeaseUntilEpoch;
    }

    @DynamoDbAttribute("processingRetryAtEpoch")
    public Long getProcessingRetryAtEpoch() {
        return processingRetryAtEpoch;
    }

    public void setProcessingRetryAtEpoch(Long processingRetryAtEpoch) {
        this.processingRetryAtEpoch = processingRetryAtEpoch;
    }
}
