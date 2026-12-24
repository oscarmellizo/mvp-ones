package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.professionalprofiles.ports.ProfessionalProfilesRepository;
import com.ones.api.domain.professionalprofiles.ProfessionalProfile;
import com.ones.api.domain.professionalprofiles.ProfessionalProfileKey;
import com.ones.api.domain.professionalprofiles.ProfessionalRole;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.BatchGetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

@Repository
public class DynamoDbProfessionalProfilesRepository implements ProfessionalProfilesRepository {
    private final DynamoDbEnhancedClient client;
    private final DynamoDbTable<DynamoProfessionalProfileItem> table;

    public DynamoDbProfessionalProfilesRepository(
            DynamoDbEnhancedClient client,
            @Value("${ones.dynamodb.professional-profiles-table-name:ones-dev-professional-profiles}") String tableName
    ) {
        this.client = client;
        table = client.table(tableName, TableSchema.fromBean(DynamoProfessionalProfileItem.class));
    }

    @Override
    public Optional<ProfessionalProfile> find(String ownerType, String ownerId, ProfessionalRole role) {
        var item = table.getItem(Key.builder()
                .partitionValue(ownerType + "#" + ownerId)
                .sortValue(role.name())
                .build());
        return Optional.ofNullable(item).map(DynamoDbProfessionalProfilesRepository::toDomain);
    }

    @Override
    public List<ProfessionalProfile> list(String ownerType, String ownerId) {
        return table.query(r -> r.queryConditional(QueryConditional.keyEqualTo(Key.builder()
                        .partitionValue(ownerType + "#" + ownerId).build())))
                .items()
                .stream()
                .map(DynamoDbProfessionalProfilesRepository::toDomain)
                .toList();
    }

    @Override
    public List<ProfessionalProfile> findMany(List<ProfessionalProfileKey> keys) {
        if (keys == null || keys.isEmpty()) return List.of();
        Map<String, Key> unique = new LinkedHashMap<>();
        keys.stream()
                .filter(key -> key != null && key.ownerId() != null && key.role() != null)
                .forEach(key -> unique.putIfAbsent(key.ownerKey() + "#" + key.role().name(),
                        Key.builder().partitionValue(key.ownerKey()).sortValue(key.role().name()).build()));
        List<Key> requested = new ArrayList<>(unique.values());
        List<ProfessionalProfile> result = new ArrayList<>(requested.size());
        for (int start = 0; start < requested.size(); start += 100) {
            ReadBatch.Builder<DynamoProfessionalProfileItem> read = ReadBatch.builder(DynamoProfessionalProfileItem.class)
                    .mappedTableResource(table);
            requested.subList(start, Math.min(start + 100, requested.size())).forEach(read::addGetItem);
            BatchGetItemEnhancedRequest request = BatchGetItemEnhancedRequest.builder()
                    .readBatches(read.build())
                    .build();
            client.batchGetItem(request).resultsForTable(table)
                    .forEach(item -> result.add(toDomain(item)));
        }
        return List.copyOf(result);
    }

    @Override
    public ProfessionalProfile save(ProfessionalProfile profile, long expectedVersion) {
        var item = toItem(profile);
        Expression condition = expectedVersion <= 0
                ? Expression.builder().expression("attribute_not_exists(ownerKey)").build()
                : Expression.builder()
                        .expression("#version = :expected")
                        .putExpressionName("#version", "version")
                        .putExpressionValue(":expected", AttributeValue.builder().n(Long.toString(expectedVersion)).build())
                        .build();
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoProfessionalProfileItem.class)
                    .item(item)
                    .conditionExpression(condition)
                    .build());
            return profile;
        } catch (ConditionalCheckFailedException e) {
            throw new IllegalStateException("Professional profile was changed concurrently", e);
        }
    }

    private static DynamoProfessionalProfileItem toItem(ProfessionalProfile profile) {
        DynamoProfessionalProfileItem item = new DynamoProfessionalProfileItem();
        item.setOwnerKey(profile.ownerKey());
        item.setRole(profile.role().name());
        item.setOwnerType(profile.ownerType());
        item.setOwnerId(profile.ownerId());
        item.setActive(profile.active());
        item.setDisplayName(profile.displayName());
        item.setDescription(profile.description());
        item.setOfferings(profile.offerings());
        item.setWebsite(profile.website());
        item.setPhoneNumbers(profile.phoneNumbers());
        item.setSocialLinks(profile.socialLinks());
        item.setImageKeys(profile.imageKeys());
        item.setUpdatedAt(profile.updatedAt().toString());
        item.setVersion(profile.version());
        return item;
    }

    private static ProfessionalProfile toDomain(DynamoProfessionalProfileItem item) {
        return new ProfessionalProfile(
                item.getOwnerType(),
                item.getOwnerId(),
                ProfessionalRole.valueOf(item.getRole()),
                Boolean.TRUE.equals(item.getActive()),
                item.getDisplayName(),
                item.getDescription(),
                item.getOfferings(),
                item.getWebsite(),
                item.getPhoneNumbers(),
                item.getSocialLinks(),
                item.getImageKeys(),
                item.getUpdatedAt() == null ? Instant.EPOCH : Instant.parse(item.getUpdatedAt()),
                item.getVersion() == null ? 1 : item.getVersion()
        );
    }
}
