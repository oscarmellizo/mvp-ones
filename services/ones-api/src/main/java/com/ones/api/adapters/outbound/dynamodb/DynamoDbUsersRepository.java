package com.ones.api.adapters.outbound.dynamodb;

import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.users.User;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbIndex;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.Expression;
import software.amazon.awssdk.enhanced.dynamodb.Key;
import software.amazon.awssdk.enhanced.dynamodb.model.PutItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.BatchGetItemEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ReadBatch;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryConditional;
import software.amazon.awssdk.enhanced.dynamodb.model.QueryEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.model.ScanEnhancedRequest;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException;
import io.micrometer.core.instrument.Timer;

@Repository
public class DynamoDbUsersRepository implements UsersRepository {

    private static final Logger log = LoggerFactory.getLogger(DynamoDbUsersRepository.class);

    private final DynamoDbEnhancedClient enhancedClient;
    private final DynamoDbTable<DynamoUserItem> table;
    private final Counter scanFallbackCounter;
    private final Timer batchProfileLookupTimer;
    private final Timer indexedEmailLookupTimer;
    private final boolean failOnScanFallback;

    public DynamoDbUsersRepository(
            DynamoDbEnhancedClient enhancedClient,
            MeterRegistry meterRegistry,
            @Value("${ones.dynamodb.users-table-name:ones-users}") String tableName,
            @Value("${ones.dynamodb.fail-on-scan-fallback:false}") boolean failOnScanFallback
    ) {
        this.enhancedClient = enhancedClient;
        this.table = enhancedClient.table(tableName, TableSchema.fromBean(DynamoUserItem.class));
        this.scanFallbackCounter = Counter.builder("ones.dynamodb.scan_fallback")
                .tag("repository", "users")
                .tag("operation", "findByEmail")
                .register(meterRegistry);
        this.batchProfileLookupTimer = Timer.builder("ones.users.profile_batch_lookup")
                .tag("repository", "users")
                .register(meterRegistry);
        this.indexedEmailLookupTimer = Timer.builder("ones.users.email_index_lookup")
                .tag("repository", "users")
                .register(meterRegistry);
        this.failOnScanFallback = failOnScanFallback;
    }

    @Override
    public Optional<User> findById(String userId) {
        DynamoUserItem item = table.getItem(Key.builder().partitionValue(userId).build());
        return Optional.ofNullable(item).map(DynamoDbUsersRepository::toDomain);
    }

    @Override
    public List<User> findByIds(Set<String> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        var normalized = new LinkedHashSet<String>();
        for (String userId : userIds) {
            if (userId != null && !userId.isBlank()) {
                normalized.add(userId.trim());
            }
        }
        if (normalized.isEmpty()) {
            return List.of();
        }

        long startedAt = System.nanoTime();
        try {
            var ids = new ArrayList<>(normalized);
            List<User> users = new ArrayList<>(ids.size());
            for (int offset = 0; offset < ids.size(); offset += 100) {
                var batch = ReadBatch.builder(DynamoUserItem.class)
                        .mappedTableResource(table);
                for (String id : ids.subList(offset, Math.min(offset + 100, ids.size()))) {
                    batch.addGetItem(Key.builder().partitionValue(id).build());
                }
                enhancedClient.batchGetItem(BatchGetItemEnhancedRequest.builder()
                                .readBatches(batch.build())
                                .build())
                        .resultsForTable(table)
                        .forEach(item -> users.add(toDomain(item)));
            }
            return users;
        } finally {
            batchProfileLookupTimer.record(Duration.ofNanos(System.nanoTime() - startedAt));
        }
    }

    @Override
    public Optional<User> findByEmail(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }

        String normalizedEmail = email.trim().toLowerCase();
        Optional<User> byIndex = findByEmailUsingIndex(normalizedEmail);
        if (byIndex.isPresent()) {
            return byIndex;
        }

        log.warn("Falling back to DynamoDB Scan for findByEmail; consider creating GSI byEmail (failOnScanFallback={})", failOnScanFallback);
        scanFallbackCounter.increment();

        Expression filter = Expression.builder()
                .expression("#email = :email")
                .expressionNames(Map.of("#email", "email"))
                .expressionValues(Map.of(":email", AttributeValue.builder().s(normalizedEmail).build()))
                .build();

        ScanEnhancedRequest request = ScanEnhancedRequest.builder()
                .filterExpression(filter)
                .limit(1)
                .build();

        return table.scan(request)
                .items()
                .stream()
                .findFirst()
                .map(DynamoDbUsersRepository::toDomain);
    }

    @Override
    public Optional<User> findByEmailIndexed(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }

        long startedAt = System.nanoTime();
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        try {
            DynamoDbIndex<DynamoUserItem> index = table.index("byEmail");
            QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(
                            Key.builder().partitionValue(normalizedEmail).build()))
                    .limit(1)
                    .build();

            for (var page : index.query(request)) {
                for (var item : page.items()) {
                    return Optional.of(toDomain(item));
                }
            }
            return Optional.empty();
        } finally {
            indexedEmailLookupTimer.record(Duration.ofNanos(System.nanoTime() - startedAt));
        }
    }

    @Override
    public Optional<String> findTimeZoneByEmail(String email) {
        if (email == null || email.isBlank()) return Optional.empty();
        return findByEmailUsingIndex(email.trim().toLowerCase())
                .map(User::getTimeZone)
                .filter(value -> value != null && !value.isBlank());
    }

    private Optional<User> findByEmailUsingIndex(String normalizedEmail) {
        try {
            DynamoDbIndex<DynamoUserItem> index = table.index("byEmail");
            QueryEnhancedRequest request = QueryEnhancedRequest.builder()
                    .queryConditional(QueryConditional.keyEqualTo(Key.builder().partitionValue(normalizedEmail).build()))
                    .limit(1)
                    .build();

            for (var page : index.query(request)) {
                for (var item : page.items()) {
                    return Optional.of(toDomain(item));
                }
            }
            return Optional.empty();
        } catch (ResourceNotFoundException e) {
            return Optional.empty();
        } catch (Exception e) {
            log.warn("findByEmail index query failed, will fall back to scan: {}", e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public User upsert(User user) {
        table.putItem(toItem(user));
        return user;
    }

    @Override
    public boolean upsertIfStatus(User user, String expectedStatus) {
        Expression condition = expectedStatus == null
                ? Expression.builder()
                        .expression("attribute_exists(#id) AND attribute_not_exists(#st)")
                        .expressionNames(Map.of("#id", "userId", "#st", "status"))
                        .build()
                : Expression.builder()
                        .expression("#st = :expected")
                        .expressionNames(Map.of("#st", "status"))
                        .expressionValues(Map.of(":expected", AttributeValue.fromS(expectedStatus)))
                        .build();
        return conditionalPut(user, condition);
    }

    @Override
    public boolean upsertIfClosing(User user, Instant expectedClosingAt) {
        Expression condition = expectedClosingAt == null
                ? Expression.builder()
                        .expression("#st = :closing AND attribute_not_exists(#ca)")
                        .expressionNames(Map.of("#st", "status", "#ca", "closingAt"))
                        .expressionValues(Map.of(":closing", AttributeValue.fromS(User.STATUS_CLOSING)))
                        .build()
                : Expression.builder()
                        .expression("#st = :closing AND #ca = :closingAt")
                        .expressionNames(Map.of("#st", "status", "#ca", "closingAt"))
                        .expressionValues(Map.of(
                                ":closing", AttributeValue.fromS(User.STATUS_CLOSING),
                                ":closingAt", AttributeValue.fromS(expectedClosingAt.toString())))
                        .build();
        return conditionalPut(user, condition);
    }

    private boolean conditionalPut(User user, Expression condition) {
        try {
            table.putItem(PutItemEnhancedRequest.builder(DynamoUserItem.class)
                    .item(toItem(user))
                    .conditionExpression(condition)
                    .build());
            return true;
        } catch (ConditionalCheckFailedException e) {
            return false;
        }
    }

    @Override
    public void deleteById(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        table.deleteItem(Key.builder().partitionValue(userId.trim()).build());
    }

    @Override
    public List<User> findByStatusIn(Set<String> statuses) {
        if (statuses == null || statuses.isEmpty()) return List.of();
        Map<String, AttributeValue> values = new HashMap<>();
        List<String> placeholders = new ArrayList<>();
        int i = 0;
        for (String s : statuses) {
            values.put(":s" + i, AttributeValue.fromS(s));
            placeholders.add(":s" + i);
            i++;
        }
        Expression filter = Expression.builder()
                .expression("#st IN (" + String.join(", ", placeholders) + ")")
                .expressionNames(Map.of("#st", "status"))
                .expressionValues(values)
                .build();
        // Scan paginado: la tabla de usuarios es pequeña y esto corre una vez al día.
        return table.scan(ScanEnhancedRequest.builder().filterExpression(filter).build())
                .items().stream().map(DynamoDbUsersRepository::toDomain).toList();
    }

    private static DynamoUserItem toItem(User u) {
        DynamoUserItem item = new DynamoUserItem();
        item.setUserId(u.getUserId());
        item.setEmail(u.getEmail());
        item.setName(u.getName());
        item.setGivenName(u.getGivenName());
        item.setFamilyName(u.getFamilyName());
        item.setPicture(u.getPicture());
        item.setPreferredName(u.getPreferredName());
        item.setProvider(u.getProvider());
        item.setLanguagePreference(u.getLanguagePreference());
        item.setTimeZone(u.getTimeZone());
        item.setTermsAccepted(u.isTermsAccepted());
        item.setCreatedAt(u.getCreatedAt().toString());
        item.setUpdatedAt(u.getUpdatedAt().toString());
        if (u.getStatus() != null) item.setStatus(u.getStatus());
        if (u.getDisabledAt() != null) item.setDisabledAt(u.getDisabledAt().toString());
        if (u.getReactivatedAt() != null) item.setReactivatedAt(u.getReactivatedAt().toString());
        if (u.getClosedAt() != null) item.setClosedAt(u.getClosedAt().toString());
        if (u.getExportToken() != null) item.setExportToken(u.getExportToken());
        if (u.getExportKey() != null) item.setExportKey(u.getExportKey());
        if (u.getClosingAt() != null) item.setClosingAt(u.getClosingAt().toString());
        return item;
    }

    private static User toDomain(DynamoUserItem item) {
        Instant created = Instant.parse(item.getCreatedAt());
        Instant updated = Instant.parse(item.getUpdatedAt());
        Instant disabled = null;
        Instant reactivated = null;
        Instant closed = null;
        Instant closing = null;
        try { if (item.getDisabledAt() != null) disabled = Instant.parse(item.getDisabledAt()); } catch (Exception ignore) {}
        try { if (item.getReactivatedAt() != null) reactivated = Instant.parse(item.getReactivatedAt()); } catch (Exception ignore) {}
        try { if (item.getClosedAt() != null) closed = Instant.parse(item.getClosedAt()); } catch (Exception ignore) {}
        try { if (item.getClosingAt() != null) closing = Instant.parse(item.getClosingAt()); } catch (Exception ignore) {}

        return new User(
                item.getUserId(),
                item.getEmail(),
                item.getName(),
                item.getGivenName(),
                item.getFamilyName(),
                item.getPicture(),
                item.getPreferredName(),
                item.getProvider(),
                item.getLanguagePreference(),
                item.isTermsAccepted(),
                created,
                updated,
                item.getStatus(),
                disabled,
                reactivated,
                closed,
                item.getExportToken(),
                item.getExportKey(),
                closing,
                item.getTimeZone()
        );
    }
}
