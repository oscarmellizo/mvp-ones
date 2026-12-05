package com.ones.api.adapters.outbound.dynamodb;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbAttribute;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondaryPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSecondarySortKey;

@DynamoDbBean
public class DynamoMasterDiscoveryItem {

    private String eventId;
    private String type;
    private String title;
    private String description;
    private String location;
    private String startAt;
    private String endAt;
    private Long revision;
    private String packageName;
    private String packagePrice;
    private String packageCurrency;
    private String salesCloseAt;
    private String gsi1pk;
    private String gsi1sk;

    @DynamoDbPartitionKey
    @DynamoDbAttribute("eventId")
    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    @DynamoDbAttribute("type")
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    @DynamoDbAttribute("title")
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    @DynamoDbAttribute("description")
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    @DynamoDbAttribute("location")
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    @DynamoDbAttribute("startAt")
    public String getStartAt() { return startAt; }
    public void setStartAt(String startAt) { this.startAt = startAt; }

    @DynamoDbAttribute("endAt")
    public String getEndAt() { return endAt; }
    public void setEndAt(String endAt) { this.endAt = endAt; }

    @DynamoDbAttribute("revision")
    public Long getRevision() { return revision; }
    public void setRevision(Long revision) { this.revision = revision; }

    @DynamoDbAttribute("packageName")
    public String getPackageName() { return packageName; }
    public void setPackageName(String packageName) { this.packageName = packageName; }

    @DynamoDbAttribute("packagePrice")
    public String getPackagePrice() { return packagePrice; }
    public void setPackagePrice(String packagePrice) { this.packagePrice = packagePrice; }

    @DynamoDbAttribute("packageCurrency")
    public String getPackageCurrency() { return packageCurrency; }
    public void setPackageCurrency(String packageCurrency) { this.packageCurrency = packageCurrency; }

    @DynamoDbAttribute("salesCloseAt")
    public String getSalesCloseAt() { return salesCloseAt; }
    public void setSalesCloseAt(String salesCloseAt) { this.salesCloseAt = salesCloseAt; }

    @DynamoDbSecondaryPartitionKey(indexNames = "byDiscovery")
    @DynamoDbAttribute("gsi1pk")
    public String getGsi1pk() { return gsi1pk; }
    public void setGsi1pk(String gsi1pk) { this.gsi1pk = gsi1pk; }

    @DynamoDbSecondarySortKey(indexNames = "byDiscovery")
    @DynamoDbAttribute("gsi1sk")
    public String getGsi1sk() { return gsi1sk; }
    public void setGsi1sk(String gsi1sk) { this.gsi1sk = gsi1sk; }
}
