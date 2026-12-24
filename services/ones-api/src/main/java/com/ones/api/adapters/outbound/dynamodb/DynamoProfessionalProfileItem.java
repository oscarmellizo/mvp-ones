package com.ones.api.adapters.outbound.dynamodb;

import java.util.List;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbAttribute;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbBean;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbPartitionKey;
import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.DynamoDbSortKey;

@DynamoDbBean
public class DynamoProfessionalProfileItem {
    private String ownerKey;
    private String role;
    private String ownerType;
    private String ownerId;
    private Boolean active;
    private String displayName;
    private String description;
    private String offerings;
    private String website;
    private List<String> phoneNumbers;
    private List<String> socialLinks;
    private List<String> imageKeys;
    private String updatedAt;
    private Long version;

    @DynamoDbPartitionKey
    public String getOwnerKey() { return ownerKey; }
    public void setOwnerKey(String ownerKey) { this.ownerKey = ownerKey; }

    @DynamoDbSortKey
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    @DynamoDbAttribute("ownerType")
    public String getOwnerType() { return ownerType; }
    public void setOwnerType(String ownerType) { this.ownerType = ownerType; }

    @DynamoDbAttribute("ownerId")
    public String getOwnerId() { return ownerId; }
    public void setOwnerId(String ownerId) { this.ownerId = ownerId; }

    @DynamoDbAttribute("active")
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }

    @DynamoDbAttribute("displayName")
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    @DynamoDbAttribute("description")
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    @DynamoDbAttribute("offerings")
    public String getOfferings() { return offerings; }
    public void setOfferings(String offerings) { this.offerings = offerings; }

    @DynamoDbAttribute("website")
    public String getWebsite() { return website; }
    public void setWebsite(String website) { this.website = website; }

    @DynamoDbAttribute("phoneNumbers")
    public List<String> getPhoneNumbers() { return phoneNumbers; }
    public void setPhoneNumbers(List<String> phoneNumbers) { this.phoneNumbers = phoneNumbers; }

    @DynamoDbAttribute("socialLinks")
    public List<String> getSocialLinks() { return socialLinks; }
    public void setSocialLinks(List<String> socialLinks) { this.socialLinks = socialLinks; }

    @DynamoDbAttribute("imageKeys")
    public List<String> getImageKeys() { return imageKeys; }
    public void setImageKeys(List<String> imageKeys) { this.imageKeys = imageKeys; }

    @DynamoDbAttribute("updatedAt")
    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    @DynamoDbAttribute("version")
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
