package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.organizations.ports.OrganizationMembershipsRepository;
import com.ones.api.domain.professionalprofiles.OrganizationMembership;
import com.ones.api.domain.professionalprofiles.OrganizationMembershipPage;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.PageIterable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.Page;
import software.amazon.awssdk.enhanced.dynamodb.model.BatchGetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

@Repository
public class DynamoDbOrganizationMembershipsRepository implements OrganizationMembershipsRepository {
    private final DynamoDbEnhancedClient client;
    private final DynamoDbTable<DynamoOrganizationMembershipItem> table;

    public DynamoDbOrganizationMembershipsRepository(
            DynamoDbEnhancedClient client,
            @Value("${ones.dynamodb.organization-memberships-table-name:ones-dev-organization-memberships}") String tableName
    ) {
        this.client = client;
        table = client.table(tableName, TableSchema.fromBean(DynamoOrganizationMembershipItem.class));
    }

    @Override
    public Optional<OrganizationMembership> find(String organizationId, String userId) {
        return Optional.ofNullable(table.getItem(Key.builder()
                        .partitionValue(organizationId).sortValue(userId).build()))
                .map(DynamoDbOrganizationMembershipsRepository::toDomain);
    }

    @Override
    public Set<String> findMemberOrganizationIds(String userId, List<String> organizationIds) {
        if (userId == null || organizationIds == null || organizationIds.isEmpty()) return Set.of();
        List<String> ids = new ArrayList<>(new LinkedHashSet<>(organizationIds.stream()
                .filter(id -> id != null && !id.isBlank()).map(String::trim).toList()));
        Set<String> result = new LinkedHashSet<>();
        for (int start = 0; start < ids.size(); start += 100) {
            ReadBatch.Builder<DynamoOrganizationMembershipItem> read =
                    ReadBatch.builder(DynamoOrganizationMembershipItem.class).mappedTableResource(table);
            ids.subList(start, Math.min(start + 100, ids.size())).forEach(orgId ->
                    read.addGetItem(Key.builder().partitionValue(orgId).sortValue(userId).build()));
            BatchGetItemEnhancedRequest request = BatchGetItemEnhancedRequest.builder()
                    .readBatches(read.build())
                    .build();
            client.batchGetItem(request).resultsForTable(table)
                    .forEach(item -> result.add(item.getOrganizationId()));
        }
        return Set.copyOf(result);
    }

    @Override
    public OrganizationMembership add(OrganizationMembership membership) {
        DynamoOrganizationMembershipItem item = toItem(membership);
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoOrganizationMembershipItem.class)
                    .item(item)
                    .conditionExpression(Expression.builder()
                            .expression("attribute_not_exists(organizationId) AND attribute_not_exists(userId)")
                            .build())
                    .build());
            return membership;
        } catch (ConditionalCheckFailedException e) {
            return find(membership.organizationId(), membership.userId()).orElseThrow(
                    () -> new IllegalStateException("Organization membership write conflicted", e));
        }
    }

    @Override
    public void remove(String organizationId, String userId) {
        table.deleteItem(Key.builder().partitionValue(organizationId).sortValue(userId).build());
    }

    @Override
    public OrganizationMembershipPage listByOrganization(String organizationId, int limit, String nextToken) {
        int resolvedLimit = normalizeLimit(limit);
        QueryEnhancedRequest.Builder request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(organizationId).build()))
                .limit(resolvedLimit);
        String cursor = decodeCursor(nextToken);
        if (cursor != null) {
            request.exclusiveStartKey(Map.of(
                    "organizationId", AttributeValue.builder().s(organizationId).build(),
                    "userId", AttributeValue.builder().s(cursor).build()));
        }
        return toPage(table.query(request.build()), "userId", resolvedLimit);
    }

    @Override
    public OrganizationMembershipPage listByUser(String userId, int limit, String nextToken) {
        int resolvedLimit = normalizeLimit(limit);
        DynamoDbIndex<DynamoOrganizationMembershipItem> index = table.index("byUserId");
        QueryEnhancedRequest.Builder request = QueryEnhancedRequest.builder()
                .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(userId).build()))
                .limit(resolvedLimit);
        String cursor = decodeCursor(nextToken);
        if (cursor != null) {
            request.exclusiveStartKey(Map.of(
                    "organizationId", AttributeValue.builder().s(cursor).build(),
                    "userId", AttributeValue.builder().s(userId).build()));
        }
        return toPage(index.query(request.build()), "organizationId", resolvedLimit);
    }

    private static int normalizeLimit(int limit) {
        return limit <= 0 ? 50 : Math.min(limit, 100);
    }

    private static OrganizationMembershipPage toPage(
            software.amazon.awssdk.core.pagination.sync.SdkIterable<Page<DynamoOrganizationMembershipItem>> pages,
            String cursorAttribute,
            int limit
    ) {
        var iterator = pages.iterator();
        if (!iterator.hasNext()) return new OrganizationMembershipPage(List.of(), null);
        Page<DynamoOrganizationMembershipItem> page = iterator.next();
        List<OrganizationMembership> items = page.items().stream()
                .limit(limit)
                .map(DynamoDbOrganizationMembershipsRepository::toDomain)
                .toList();
        Map<String, AttributeValue> lastKey = page.lastEvaluatedKey();
        AttributeValue next = lastKey == null ? null : lastKey.get(cursorAttribute);
        String nextToken = next == null || next.s() == null || next.s().isBlank()
                ? null
                : Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(next.s().getBytes(StandardCharsets.UTF_8));
        return new OrganizationMembershipPage(items, nextToken);
    }

    private static String decodeCursor(String token) {
        if (token == null || token.isBlank()) return null;
        try {
            return new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid pagination token", e);
        }
    }

    private static DynamoOrganizationMembershipItem toItem(OrganizationMembership membership) {
        DynamoOrganizationMembershipItem item = new DynamoOrganizationMembershipItem();
        item.setOrganizationId(membership.organizationId());
        item.setUserId(membership.userId());
        item.setEmail(membership.email());
        item.setCreatedAt(membership.createdAt().toString());
        return item;
    }

    private static OrganizationMembership toDomain(DynamoOrganizationMembershipItem item) {
        return new OrganizationMembership(item.getOrganizationId(), item.getUserId(), item.getEmail(),
                item.getCreatedAt() == null ? Instant.EPOCH : Instant.parse(item.getCreatedAt()));
    }
}
