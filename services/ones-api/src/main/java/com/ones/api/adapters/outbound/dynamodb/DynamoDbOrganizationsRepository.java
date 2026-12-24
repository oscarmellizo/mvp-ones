package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.organizations.ports.OrganizationsRepository;
import com.ones.api.domain.professionalprofiles.Organization;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.BatchGetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

@Repository
public class DynamoDbOrganizationsRepository implements OrganizationsRepository {
    private final DynamoDbEnhancedClient client;
    private final DynamoDbTable<DynamoOrganizationItem> table;

    public DynamoDbOrganizationsRepository(
            DynamoDbEnhancedClient client,
            @Value("${ones.dynamodb.organizations-table-name:ones-dev-organizations}") String tableName
    ) {
        this.client = client;
        table = client.table(tableName, TableSchema.fromBean(DynamoOrganizationItem.class));
    }

    @Override
    public Optional<Organization> findById(String organizationId) {
        return Optional.ofNullable(table.getItem(Key.builder().partitionValue(organizationId).build()))
                .map(DynamoDbOrganizationsRepository::toDomain);
    }

    @Override
    public Map<String, Organization> findMany(List<String> organizationIds) {
        if (organizationIds == null || organizationIds.isEmpty()) return Map.of();
        List<String> ids = new ArrayList<>(new LinkedHashSet<>(organizationIds.stream()
                .filter(id -> id != null && !id.isBlank()).map(String::trim).toList()));
        Map<String, Organization> result = new LinkedHashMap<>();
        for (int start = 0; start < ids.size(); start += 100) {
            ReadBatch.Builder<DynamoOrganizationItem> read = ReadBatch.builder(DynamoOrganizationItem.class)
                    .mappedTableResource(table);
            ids.subList(start, Math.min(start + 100, ids.size()))
                    .forEach(id -> read.addGetItem(Key.builder().partitionValue(id).build()));
            BatchGetItemEnhancedRequest request = BatchGetItemEnhancedRequest.builder()
                    .readBatches(read.build())
                    .build();
            client.batchGetItem(request).resultsForTable(table)
                    .forEach(item -> result.put(item.getOrganizationId(), toDomain(item)));
        }
        return Map.copyOf(result);
    }

    @Override
    public Organization save(Organization organization, boolean createOnly) {
        var item = toItem(organization);
        try {
            if (createOnly) {
                table.putItem(PutItemEnhancedRequest.builder(DynamoOrganizationItem.class)
                        .item(item)
                        .conditionExpression(Expression.builder().expression("attribute_not_exists(organizationId)").build())
                        .build());
            } else {
                table.putItem(item);
            }
            return organization;
        } catch (ConditionalCheckFailedException e) {
            throw new IllegalStateException("Organization already exists", e);
        }
    }

    private static DynamoOrganizationItem toItem(Organization organization) {
        DynamoOrganizationItem item = new DynamoOrganizationItem();
        item.setOrganizationId(organization.organizationId());
        item.setOwnerUserId(organization.ownerUserId());
        item.setDisplayName(organization.displayName());
        item.setActive(organization.active());
        item.setCreatedAt(organization.createdAt().toString());
        item.setUpdatedAt(organization.updatedAt().toString());
        return item;
    }

    private static Organization toDomain(DynamoOrganizationItem item) {
        return new Organization(item.getOrganizationId(), item.getOwnerUserId(), item.getDisplayName(),
                Boolean.TRUE.equals(item.getActive()),
                item.getCreatedAt() == null ? Instant.EPOCH : Instant.parse(item.getCreatedAt()),
                item.getUpdatedAt() == null ? Instant.EPOCH : Instant.parse(item.getUpdatedAt()));
    }
}
