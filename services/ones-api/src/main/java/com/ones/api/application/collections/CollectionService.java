package com.ones.api.application.collections;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;

import com.ones.api.application.collections.ports.CollectionMembersRepository;
import com.ones.api.application.collections.ports.CollectionFavoritesRepository;
import com.ones.api.application.collections.ports.CollectionDeletionQueue;
import com.ones.api.application.collections.ports.CollectionsRepository;
import com.ones.api.application.invitations.email.InvitationActionTokenService;
import com.ones.api.application.invitations.email.InvitationEmailService;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.collections.Collection;
import com.ones.api.domain.collections.CollectionInvitation;
import com.ones.api.domain.collections.CollectionMember;
import com.ones.api.domain.collections.CollectionPolicy;
import com.ones.api.domain.collections.CollectionType;
import com.ones.api.domain.users.User;

public class CollectionService {
    private static final String LIFE_PURPOSE = "LIFE";

    private final CollectionsRepository repository;
    private final CollectionMembersRepository membersRepository;
    private final UsersRepository usersRepository;
    private final CollectionJoinTokenService joinTokenService;
    private final InvitationEmailService invitationEmailService;
    private final Clock clock;
    private CollectionDeletionQueue deletionQueue;
    private CollectionFavoritesRepository favoritesRepository;

    public CollectionService(
            CollectionsRepository repository,
            CollectionMembersRepository membersRepository,
            UsersRepository usersRepository,
            CollectionJoinTokenService joinTokenService,
            InvitationEmailService invitationEmailService,
            Clock clock
    ) {
        this.repository = repository;
        this.membersRepository = membersRepository;
        this.usersRepository = usersRepository;
        this.joinTokenService = joinTokenService;
        this.invitationEmailService = invitationEmailService;
        this.clock = clock;
    }

    public Collection create(
            String ownerId,
            String name,
            String description,
            String type,
            String coverKey,
            List<String> inviteeEmails,
            String inviterName
    ) {
        CollectionType collectionType = CollectionType.from(type);
        List<String> invitees = normalizeEmails(inviteeEmails);
        if (collectionType == CollectionType.PRIVATE && !invitees.isEmpty()) {
            throw new IllegalArgumentException("Private collections cannot have invitees");
        }
        if (collectionType == CollectionType.COUPLE && invitees.size() != 1) {
            throw new IllegalArgumentException("A couple collection requires exactly one partner email");
        }
        if (invitees.size() > 50) throw new IllegalArgumentException("Invite at most 50 people per request");
        Instant now = Instant.now(clock);
        Collection created = repository.save(new Collection(
                UUID.randomUUID().toString(), ownerId, name.trim(), normalize(description),
                collectionType, null, null, now, now,
                false, null, false, null
        ));
        if (!invitees.isEmpty()) invite(ownerId, inviterName, created.id(), invitees);
        return created;
    }

    public Collection ensureLife(String ownerId) {
        if (ownerId == null || ownerId.isBlank()) throw new IllegalArgumentException("Missing ownerId");
        String id = UUID.nameUUIDFromBytes(("ones:life:" + ownerId).getBytes(StandardCharsets.UTF_8)).toString();
        var existing = repository.findById(id);
        if (existing.isPresent()) return existing.get();

        User user = usersRepository.findById(ownerId).orElse(null);
        String preferredName = user == null ? null : user.getPreferredName();
        String name = preferredName == null || preferredName.isBlank()
                ? "Línea de Vida"
                : "Línea de Vida " + preferredName.trim();
        Instant now = Instant.now(clock);
        Collection life = new Collection(
                id, ownerId, name, null, CollectionType.PRIVATE, null, LIFE_PURPOSE,
                now, now, false, null, false, null
        );
        repository.saveIfAbsent(life);
        return repository.findById(id).orElse(life);
    }

    public List<Collection> list(String ownerId, int limit) {
        int pageSize = Math.min(Math.max(limit, 1), 100);
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        List<Collection> owned = repository.listByOwnerId(ownerId, pageSize);
        owned.forEach(collection -> ids.add(collection.id()));
        membersRepository.listByUser(ownerId, pageSize).forEach(member -> ids.add(member.collectionId()));
        if (ids.isEmpty()) return List.of();
        Map<String, Collection> byId = repository.findByIds(new ArrayList<>(ids)).stream()
                .collect(Collectors.toMap(Collection::id, collection -> collection));
        return ids.stream().map(byId::get).filter(java.util.Objects::nonNull)
                .filter(collection -> !collection.deleting()).limit(pageSize).toList();
    }

    public CollectionListPage listPage(String userId, int limit, String nextToken) {
        int pageSize = Math.min(Math.max(limit, 1), 100);
        CollectionListCursor cursor = decodeListCursor(nextToken, userId);

        List<Collection> items = new ArrayList<>();
        String nextCursor = null;
        if ("OWNED".equals(cursor.phase())) {
            var ownedPage = repository.pageByOwnerId(userId, pageSize, cursor.sourceToken());
            items.addAll(ownedPage.items());
            if (ownedPage.nextToken() != null) {
                nextCursor = encodeListCursor(userId, "OWNED", ownedPage.nextToken());
            } else if (items.size() >= pageSize) {
                nextCursor = encodeListCursor(userId, "MEMBERS", null);
            } else {
                int remaining = pageSize - items.size();
                var memberPage = membersRepository.pageByUser(userId, remaining, null);
                items.addAll(loadActiveMemberCollections(userId, memberPage.items()));
                if (memberPage.nextToken() != null) {
                    nextCursor = encodeListCursor(userId, "MEMBERS", memberPage.nextToken());
                }
            }
        } else {
            var memberPage = membersRepository.pageByUser(
                    userId, pageSize, cursor.sourceToken());
            items.addAll(loadActiveMemberCollections(userId, memberPage.items()));
            if (memberPage.nextToken() != null) {
                nextCursor = encodeListCursor(userId, "MEMBERS", memberPage.nextToken());
            }
        }

        return withFavoriteFlags(userId, items, nextCursor);
    }

    public CollectionListPage favoritePage(String userId, int limit, String nextToken) {
        if (favoritesRepository == null) {
            return new CollectionListPage(List.of(), null);
        }
        int pageSize = Math.min(Math.max(limit, 1), 100);
        var favorites = favoritesRepository.pageByUser(userId, pageSize, nextToken);
        if (favorites.collectionIds().isEmpty()) {
            return new CollectionListPage(List.of(), favorites.nextToken());
        }

        Map<String, Collection> byId = repository.findByIds(favorites.collectionIds()).stream()
                .collect(Collectors.toMap(Collection::id, collection -> collection));
        List<Collection> candidates = favorites.collectionIds().stream()
                .map(byId::get)
                .filter(java.util.Objects::nonNull)
                .filter(collection -> !collection.deleting())
                .toList();
        Set<String> activeMembershipIds = membersRepository
                .findByCollectionAndUserIds(
                        userId, candidates.stream().map(Collection::id).toList())
                .stream()
                .filter(CollectionMember::accepted)
                .map(CollectionMember::collectionId)
                .collect(Collectors.toSet());

        List<Collection> visible = new ArrayList<>();
        for (Collection collection : candidates) {
            if (collection.ownerId().equals(userId) || activeMembershipIds.contains(collection.id())) {
                visible.add(collection);
            } else {
                favoritesRepository.remove(userId, collection.id());
            }
        }
        return withFavoriteFlags(userId, visible, favorites.nextToken());
    }

    public void setFavorite(String userId, String collectionId, boolean favorite) {
        get(userId, collectionId);
        if (favoritesRepository == null) {
            throw new IllegalStateException("Collection favorites are not configured");
        }
        if (favorite) {
            favoritesRepository.add(userId, collectionId);
        } else {
            favoritesRepository.remove(userId, collectionId);
        }
    }

    private List<Collection> loadActiveMemberCollections(
            String userId,
            List<CollectionMember> memberships
    ) {
        List<String> ids = memberships.stream()
                .filter(CollectionMember::accepted)
                .map(CollectionMember::collectionId)
                .distinct()
                .toList();
        if (ids.isEmpty()) return List.of();
        Map<String, Collection> byId = repository.findByIds(ids).stream()
                .collect(Collectors.toMap(Collection::id, collection -> collection));
        return ids.stream()
                .map(byId::get)
                .filter(java.util.Objects::nonNull)
                .filter(collection -> !collection.deleting())
                .filter(collection -> !collection.ownerId().equals(userId))
                .toList();
    }

    private CollectionListPage withFavoriteFlags(
            String userId,
            List<Collection> collections,
            String nextToken
    ) {
        List<String> ids = collections.stream().map(Collection::id).toList();
        Set<String> favoriteIds = favoritesRepository == null
                ? Set.of()
                : favoritesRepository.findCollectionIds(userId, ids);
        return new CollectionListPage(
                collections.stream()
                        .map(collection -> new CollectionListItem(
                                collection, favoriteIds.contains(collection.id())))
                        .toList(),
                nextToken);
    }

    private static String encodeListCursor(String userId, String phase, String sourceToken) {
        String value = String.join("\n", "v1", userId, phase, sourceToken == null ? "" : sourceToken);
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static CollectionListCursor decodeListCursor(String token, String expectedUserId) {
        if (token == null || token.isBlank()) return new CollectionListCursor("OWNED", null);
        try {
            String[] parts = new String(
                    Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8).split("\n", 4);
            if (parts.length != 4
                    || !"v1".equals(parts[0])
                    || !expectedUserId.equals(parts[1])
                    || !("OWNED".equals(parts[2]) || "MEMBERS".equals(parts[2]))) {
                throw new IllegalArgumentException("Collection cursor does not match user");
            }
            return new CollectionListCursor(
                    parts[2], parts[3].isBlank() ? null : parts[3]);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid collection list cursor", e);
        }
    }

    @Autowired(required = false)
    public void setDeletionQueue(CollectionDeletionQueue deletionQueue) {
        this.deletionQueue = deletionQueue;
    }

    @Autowired(required = false)
    public void setFavoritesRepository(CollectionFavoritesRepository favoritesRepository) {
        this.favoritesRepository = favoritesRepository;
    }

    public void delete(String requesterId, String collectionId) {
        Collection collection = repository.findById(collectionId)
                .orElseThrow(() -> new CollectionNotFoundException(collectionId));
        if (!collection.ownerId().equals(requesterId)) {
            throw new CollectionForbiddenException(collectionId);
        }
        if (collection.isLifeCollection()) {
            throw new CollectionConflictException("Life Collection cannot be deleted");
        }
        if (!repository.markDeleting(collectionId, requesterId)) {
            throw new CollectionConflictException("Collection deletion could not be started");
        }
        if (deletionQueue == null) {
            throw new IllegalStateException("Collection deletion queue is not configured");
        }
        deletionQueue.enqueue(collectionId);
    }

    public void finalizeDeletion(String collectionId) {
        Collection collection = repository.findById(collectionId)
                .filter(Collection::deleting)
                .orElse(null);
        if (collection == null) return;
        membersRepository.deleteByCollectionId(collectionId);
        repository.deleteById(collectionId);
    }

    public void ensureActiveForInternalWork(String collectionId) {
        repository.findById(collectionId)
                .filter(collection -> !collection.deleting())
                .orElseThrow(() -> new CollectionNotFoundException(collectionId));
    }

    public Collection get(String requesterId, String id) {
        Collection collection = repository.findById(id)
                .orElseThrow(() -> new CollectionNotFoundException(id));
        if (collection.deleting()) throw new CollectionNotFoundException(id);
        boolean isMember = membersRepository.find(id, userKey(requesterId))
                .map(CollectionMember::accepted)
                .orElse(false);
        if (!collection.ownerId().equals(requesterId) && !isMember) {
            throw new CollectionForbiddenException(id);
        }
        return collection;
    }

    public Collection update(String requesterId, String id, String name, String description, String coverKey) {
        Collection existing = get(requesterId, id);
        String nextCoverKey = existing.coverKey();
        if (coverKey != null) {
            String normalized = normalize(coverKey);
            if (normalized == null) {
                nextCoverKey = null;
            } else if (normalized.equals("colecciones/" + id + "/cover/cover.png")) {
                nextCoverKey = normalized;
            } else {
                throw new IllegalArgumentException("Collection cover must use its namespaced cover key");
            }
        }
        Collection updated = existing.update(name, description, nextCoverKey, Instant.now(clock));
        return repository.save(updated);
    }

    public List<CollectionMember> invite(
            String requesterId,
            String inviterName,
            String collectionId,
            List<String> inviteeEmails
    ) {
        Collection collection = get(requesterId, collectionId);
        if (!CollectionPolicy.allowsMembers(collection.type())) {
            throw new IllegalArgumentException("Private collections cannot have invitees");
        }
        List<String> emails = normalizeEmails(inviteeEmails);
        if (emails.isEmpty() || emails.size() > 50) {
            throw new IllegalArgumentException("Provide between 1 and 50 invitee emails");
        }
        if (collection.type() == CollectionType.COUPLE && emails.size() != 1) {
            throw new IllegalArgumentException("A couple collection accepts one partner at a time");
        }

        List<CollectionMember> result = new ArrayList<>();
        for (String email : emails) {
            var previous = membersRepository.find(collectionId, emailKey(email));
            if (previous.isPresent() && previous.get().status() != CollectionMember.Status.REJECTED) {
                result.add(previous.get());
                continue;
            }
            previous.ifPresent(member -> membersRepository.remove(collection, member));
            Instant now = Instant.now(clock);
            CollectionMember pending = new CollectionMember(
                    collectionId, emailKey(email), null, email, CollectionMember.Status.PENDING,
                    requesterId, now, now
            );
            if (!membersRepository.add(collection, pending)) {
                var concurrentInvite = membersRepository.find(collectionId, emailKey(email));
                if (concurrentInvite.isPresent()
                        && concurrentInvite.get().status() != CollectionMember.Status.REJECTED) {
                    result.add(concurrentInvite.get());
                    continue;
                }
                throw new CollectionConflictException("Collection membership limit reached or invitation already exists");
            }
            invitationEmailService.sendCollectionInvitation(collectionId, collection.name(), email, inviterName);
            result.add(pending);
        }
        return List.copyOf(result);
    }

    public CollectionMembersRepository.PageResult<CollectionInvitation> listIncomingInvitations(
            String inviteeEmail,
            int limit,
            String nextToken
    ) {
        String email = normalizeEmail(inviteeEmail);
        if (email.isBlank()) {
            return new CollectionMembersRepository.PageResult<>(List.of(), null);
        }

        var page = membersRepository.pagePendingByInviteeEmail(email, limit, nextToken);
        List<String> collectionIds = page.items().stream()
                .map(CollectionMember::collectionId)
                .distinct()
                .toList();
        Map<String, Collection> collectionsById = repository.findByIds(collectionIds).stream()
                .filter(collection -> !collection.deleting())
                .collect(Collectors.toMap(Collection::id, collection -> collection));

        List<CollectionInvitation> invitations = page.items().stream()
                .filter(member -> member.status() == CollectionMember.Status.PENDING)
                .map(member -> collectionsById.get(member.collectionId()) == null
                        ? null
                        : new CollectionInvitation(
                                member.collectionId(),
                                collectionsById.get(member.collectionId()).name(),
                                member.invitedByUserId(),
                                member.createdAt()))
                .filter(java.util.Objects::nonNull)
                .toList();
        return new CollectionMembersRepository.PageResult<>(invitations, page.nextToken());
    }

    public CollectionMember respondToInvitation(
            String collectionId,
            String inviteeEmail,
            String userId,
            InvitationActionTokenService.Action action
    ) {
        String normalizedEmail = normalizeEmail(inviteeEmail);
        Collection collection = repository.findById(collectionId)
                .filter(c -> !c.deleting())
                .orElseThrow(() -> new CollectionNotFoundException(collectionId));
        CollectionMember pending = membersRepository.find(
                        collectionId, emailKey(normalizedEmail))
                .filter(member -> member.status() == CollectionMember.Status.PENDING)
                .orElseThrow(() -> new CollectionNotFoundException(collectionId));
        if (action == InvitationActionTokenService.Action.accept) {
            if (!membersRepository.acceptInvitation(collection, pending, userId, Instant.now(clock))) {
                throw new CollectionConflictException("Invitation has already been resolved");
            }
            return membersRepository.find(collectionId, userKey(userId))
                    .orElseThrow(() -> new CollectionConflictException("Membership could not be confirmed"));
        }

        CollectionMember rejected = new CollectionMember(
                pending.collectionId(), pending.memberKey(), null, pending.email(),
                CollectionMember.Status.REJECTED, pending.invitedByUserId(),
                pending.createdAt(), Instant.now(clock)
        );
        if (!membersRepository.transition(collection, pending, rejected)) {
            throw new CollectionConflictException("Invitation has already been resolved");
        }
        return rejected;
    }

    public List<CollectionMember> listMembers(String requesterId, String collectionId) {
        return listMembersPage(requesterId, collectionId, 200, null).items();
    }

    public CollectionMembersRepository.PageResult<CollectionMember> listMembersPage(
            String requesterId,
            String collectionId,
            int limit,
            String nextToken
    ) {
        return listMemberDirectoryPage(requesterId, collectionId, limit, nextToken).page();
    }

    public CollectionMembersDirectoryPage listMemberDirectoryPage(
            String requesterId,
            String collectionId,
            int limit,
            String nextToken
    ) {
        Collection collection = get(requesterId, collectionId);
        var page = membersRepository.pageByCollection(collectionId, limit, nextToken);
        var visibleMembers = new CollectionMembersRepository.PageResult<>(
                page.items().stream()
                        .filter(member -> member.status() != CollectionMember.Status.REJECTED)
                        .toList(),
                page.nextToken()
        );
        return new CollectionMembersDirectoryPage(collection.ownerId(), visibleMembers);
    }

    public record CollectionMembersDirectoryPage(
            String ownerId,
            CollectionMembersRepository.PageResult<CollectionMember> page
    ) {}

    public void leave(String requesterId, String collectionId) {
        Collection collection = get(requesterId, collectionId);
        if (collection.ownerId().equals(requesterId)) {
            throw new CollectionConflictException("The owner must transfer ownership or delete the collection before leaving");
        }
        CollectionMember member = membersRepository.find(collectionId, userKey(requesterId))
                .filter(CollectionMember::accepted)
                .orElseThrow(() -> new CollectionNotFoundException(collectionId));
        membersRepository.remove(collection, member);
        if (favoritesRepository != null) {
            favoritesRepository.remove(requesterId, collectionId);
        }
    }

    public void removeMember(String requesterId, String collectionId, String memberKey) {
        Collection collection = get(requesterId, collectionId);
        if (!collection.ownerId().equals(requesterId)) {
            throw new CollectionForbiddenException(collectionId);
        }
        CollectionMember member = membersRepository.find(collectionId, memberKey)
                .orElseThrow(() -> new CollectionNotFoundException(collectionId));
        if (requesterId.equals(member.userId())) {
            throw new CollectionConflictException("The owner cannot remove themselves");
        }
        membersRepository.remove(collection, member);
        if (favoritesRepository != null && member.userId() != null) {
            favoritesRepository.remove(member.userId(), collectionId);
        }
    }

    public void transferOwnership(String requesterId, String collectionId, String newOwnerId) {
        Collection collection = get(requesterId, collectionId);
        if (!collection.ownerId().equals(requesterId)) {
            throw new CollectionForbiddenException(collectionId);
        }
        if (collection.isLifeCollection()) {
            throw new CollectionConflictException("Life Collection ownership cannot be transferred");
        }
        if (requesterId.equals(newOwnerId)) return;
        membersRepository.find(collectionId, userKey(newOwnerId))
                .filter(CollectionMember::accepted)
                .orElseThrow(() -> new CollectionConflictException("The new owner must be an accepted member"));
        Instant now = Instant.now(clock);
        CollectionMember formerOwner = new CollectionMember(
                collectionId, userKey(requesterId), requesterId, null,
                CollectionMember.Status.ACCEPTED, requesterId, now, now
        );
        if (!membersRepository.transferOwnership(collection, newOwnerId, formerOwner)) {
            throw new CollectionConflictException("Ownership changed concurrently");
        }
    }

    public String rotateJoinQr(String requesterId, String collectionId) {
        Collection collection = get(requesterId, collectionId);
        if (!CollectionPolicy.allowsQrJoin(collection.type()) || collection.isLifeCollection()) {
            throw new IllegalArgumentException("This collection cannot be joined by QR");
        }
        String token = joinTokenService.create();
        repository.save(collection.withJoinQr(true, joinTokenService.hash(token), Instant.now(clock)));
        return token;
    }

    public String setJoinQrEnabled(String requesterId, String collectionId, boolean enabled) {
        if (enabled) {
            return rotateJoinQr(requesterId, collectionId);
        }
        Collection collection = get(requesterId, collectionId);
        repository.save(collection.withJoinQr(false, null, Instant.now(clock)));
        return null;
    }

    public Collection joinByQr(String userId, String email, String collectionId, String token) {
        Collection collection = repository.findById(collectionId)
                .filter(c -> !c.deleting())
                .orElseThrow(() -> new CollectionNotFoundException(collectionId));
        if (!collection.joinEnabled() || !CollectionPolicy.allowsQrJoin(collection.type())
                || !joinTokenService.matches(collection.joinTokenHash(), token)) {
            throw new CollectionNotFoundException(collectionId);
        }
        var existing = membersRepository.find(collectionId, userKey(userId));
        if (existing.filter(CollectionMember::accepted).isPresent()) return collection;
        var pending = membersRepository.find(collectionId, emailKey(email))
                .filter(member -> member.status() == CollectionMember.Status.PENDING);
        if (pending.isPresent()) {
            if (!membersRepository.acceptInvitation(collection, pending.get(), userId, Instant.now(clock))) {
                throw new CollectionConflictException("Collection membership limit reached");
            }
            return collection;
        }

        Instant now = Instant.now(clock);
        CollectionMember member = new CollectionMember(
                collectionId, userKey(userId), userId, email, CollectionMember.Status.ACCEPTED,
                null, now, now
        );
        if (!membersRepository.add(collection, member)) {
            if (membersRepository.find(collectionId, userKey(userId))
                    .filter(CollectionMember::accepted).isPresent()) return collection;
            throw new CollectionConflictException("Collection membership limit reached");
        }
        return collection;
    }

    public record CollectionListPage(List<CollectionListItem> items, String nextToken) {}

    public record CollectionListItem(Collection collection, boolean favorite) {}

    private record CollectionListCursor(String phase, String sourceToken) {}

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static List<String> normalizeEmails(List<String> values) {
        if (values == null) return List.of();
        return values.stream().filter(value -> value != null && !value.isBlank())
                .map(value -> value.trim().toLowerCase(java.util.Locale.ROOT))
                .distinct().toList();
    }

    private static String emailKey(String email) { return "EMAIL#" + email; }
    private static String userKey(String userId) { return "USER#" + userId; }
}
