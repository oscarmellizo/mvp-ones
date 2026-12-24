package com.ones.api.application.professionalprofiles;

import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.ones.api.application.eventprofessionals.ports.EventProfessionalsRepository;
import com.ones.api.application.events.EventForbiddenException;
import com.ones.api.application.events.GetEventUseCase;
import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.organizations.ports.OrganizationMembershipsRepository;
import com.ones.api.application.organizations.ports.OrganizationsRepository;
import com.ones.api.application.professionalprofiles.ports.ProfessionalProfilesRepository;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.professionalprofiles.EventProfessionalAssociation;
import com.ones.api.domain.professionalprofiles.Organization;
import com.ones.api.domain.professionalprofiles.OrganizationMembership;
import com.ones.api.domain.professionalprofiles.OrganizationMembershipPage;
import com.ones.api.domain.professionalprofiles.ProfessionalProfile;
import com.ones.api.domain.professionalprofiles.ProfessionalProfileKey;
import com.ones.api.domain.professionalprofiles.ProfessionalRole;
import com.ones.api.domain.users.User;

@Service
public class ProfessionalProfilesService {
    private static final int MAX_PHONES = 5;
    private static final int MAX_SOCIAL_LINKS = 10;
    private static final int MAX_IMAGES = 12;

    private final ProfessionalProfilesRepository profiles;
    private final OrganizationsRepository organizations;
    private final OrganizationMembershipsRepository memberships;
    private final EventProfessionalsRepository eventProfessionals;
    private final UsersRepository users;
    private final GetEventUseCase getEventUseCase;
    private final EventsRepository eventsRepository;
    private final Clock clock;
    private ProfessionalAssetsService assetsService;

    public ProfessionalProfilesService(
            ProfessionalProfilesRepository profiles,
            OrganizationsRepository organizations,
            OrganizationMembershipsRepository memberships,
            EventProfessionalsRepository eventProfessionals,
            UsersRepository users,
            GetEventUseCase getEventUseCase,
            EventsRepository eventsRepository,
            Clock clock
    ) {
        this.profiles = profiles;
        this.organizations = organizations;
        this.memberships = memberships;
        this.eventProfessionals = eventProfessionals;
        this.users = users;
        this.getEventUseCase = getEventUseCase;
        this.eventsRepository = eventsRepository;
        this.clock = clock;
    }

    @Autowired(required = false)
    public void setProfessionalAssetsService(ProfessionalAssetsService assetsService) {
        this.assetsService = assetsService;
    }

    public List<ProfessionalProfile> listPersonalProfiles(String userId) {
        requireActiveUser(userId);
        return profiles.list("USER", userId);
    }

    public ProfessionalProfile savePersonalProfile(
            String userId,
            ProfessionalRole role,
            boolean active,
            String displayName,
            String description,
            String offerings,
            String website,
            List<String> phoneNumbers,
            List<String> socialLinks,
            List<String> imageKeys
    ) {
        requireActiveUser(userId);
        return saveProfile("USER", userId, role, active, displayName, description, offerings,
                website, phoneNumbers, socialLinks, imageKeys);
    }

    public Organization createOrganization(String ownerUserId, String displayName) {
        User owner = requireActiveUser(ownerUserId);
        String name = requireText(displayName, "displayName", 120);
        Instant now = Instant.now(clock);
        Organization organization = new Organization(UUID.randomUUID().toString(), ownerUserId, name, true, now, now);
        organizations.save(organization, true);
        memberships.add(new OrganizationMembership(
                organization.organizationId(), ownerUserId, normalizeEmail(owner.getEmail()), now));
        return organization;
    }

    public OrganizationViewPage listMyOrganizations(String userId, int limit, String nextToken) {
        requireActiveUser(userId);
        OrganizationMembershipPage membershipPage = memberships.listByUser(userId, limit, nextToken);
        List<String> organizationIds = membershipPage.items().stream()
                .map(OrganizationMembership::organizationId).toList();
        Map<String, Organization> organizationById = organizations.findMany(organizationIds);
        Map<String, List<ProfessionalProfile>> profileByOrganization = profiles.findMany(
                        profileKeys("ORG", organizationIds))
                .stream()
                .collect(java.util.stream.Collectors.groupingBy(ProfessionalProfile::ownerId));
        List<OrganizationView> result = new ArrayList<>();
        for (OrganizationMembership membership : membershipPage.items()) {
            Organization org = organizationById.get(membership.organizationId());
            if (org != null && org.active()) {
                result.add(new OrganizationView(org, org.ownerUserId().equals(userId),
                        profileByOrganization.getOrDefault(org.organizationId(), List.of())));
            }
        }
        return new OrganizationViewPage(List.copyOf(result), membershipPage.nextToken());
    }

    public OrganizationMembershipPage listOrganizationMembers(
            String requesterUserId, String organizationId, int limit, String nextToken
    ) {
        requireOrganizationOwner(requesterUserId, organizationId);
        return memberships.listByOrganization(organizationId, limit, nextToken);
    }

    public OrganizationMembership addOrganizationMember(String requesterUserId, String organizationId, String email) {
        requireOrganizationOwner(requesterUserId, organizationId);
        User member = users.findByEmailIndexed(normalizeEmail(email))
                .filter(ProfessionalProfilesService::isActive)
                .orElseThrow(() -> new IllegalArgumentException("Email must belong to an active Ones account"));
        return memberships.add(new OrganizationMembership(
                organizationId, member.getUserId(), normalizeEmail(member.getEmail()), Instant.now(clock)));
    }

    public void removeOrganizationMember(String requesterUserId, String organizationId, String userId) {
        Organization organization = requireOrganizationOwner(requesterUserId, organizationId);
        if (organization.ownerUserId().equals(userId)) {
            throw new IllegalArgumentException("The organization owner cannot remove themselves");
        }
        memberships.remove(organizationId, userId);
    }

    public ProfessionalProfile saveOrganizationProfile(
            String requesterUserId,
            String organizationId,
            ProfessionalRole role,
            boolean active,
            String displayName,
            String description,
            String offerings,
            String website,
            List<String> phoneNumbers,
            List<String> socialLinks,
            List<String> imageKeys
    ) {
        requireOrganizationOwner(requesterUserId, organizationId);
        return saveProfile("ORG", organizationId, role, active, displayName, description, offerings,
                website, phoneNumbers, socialLinks, imageKeys);
    }

    public ProviderChoicePage lookupProviders(
            String requesterUserId,
            String requesterEmail,
            String eventId,
            String email,
            int limit,
            String nextToken
    ) {
        requireEventOwner(requesterUserId, requesterEmail, eventId);
        User target = users.findByEmailIndexed(normalizeEmail(email))
                .filter(ProfessionalProfilesService::isActive)
                .orElseThrow(() -> new IllegalArgumentException("No active Ones account found for email"));

        List<ProviderChoice> choices = new ArrayList<>();
        OrganizationMembershipPage membershipPage = memberships.listByUser(target.getUserId(), limit, nextToken);
        List<String> organizationIds = membershipPage.items().stream()
                .map(OrganizationMembership::organizationId).toList();
        Map<String, Organization> organizationById = organizations.findMany(organizationIds);
        List<ProfessionalProfileKey> profileKeys = new ArrayList<>(profileKeys("ORG", organizationIds));
        if (nextToken == null || nextToken.isBlank()) {
            profileKeys.addAll(profileKeys("USER", List.of(target.getUserId())));
        }
        List<ProfessionalProfile> candidateProfiles = profiles.findMany(profileKeys);
        if (nextToken == null || nextToken.isBlank()) {
            for (ProfessionalProfile profile : candidateProfiles) {
                if (!"USER".equals(profile.ownerType())) continue;
                if (profile.active()) {
                    choices.add(new ProviderChoice("USER", target.getUserId(), target.getEmail(),
                            profile.displayName(), profile.role(), target.getUserId()));
                }
            }
        }
        for (OrganizationMembership membership : membershipPage.items()) {
            Organization org = organizationById.get(membership.organizationId());
            if (org == null || !org.active()) continue;
            candidateProfiles.stream()
                    .filter(profile -> "ORG".equals(profile.ownerType())
                            && org.organizationId().equals(profile.ownerId())
                            && profile.active())
                    .forEach(profile -> choices.add(new ProviderChoice(
                            "ORG", org.organizationId(), org.displayName(), profile.displayName(),
                            profile.role(), target.getUserId())));
        }
        return new ProviderChoicePage(List.copyOf(choices), membershipPage.nextToken());
    }

    public EventProfessionalAssociation addProvider(
            String requesterUserId,
            String requesterEmail,
            String eventId,
            String email,
            String ownerType,
            String ownerId,
            ProfessionalRole role
    ) {
        requireEventOwner(requesterUserId, requesterEmail, eventId);
        User recipient = users.findByEmailIndexed(normalizeEmail(email))
                .filter(ProfessionalProfilesService::isActive)
                .orElseThrow(() -> new IllegalArgumentException("No active Ones account found for email"));
        String normalizedType = normalizeOwnerType(ownerType);
        if ("USER".equals(normalizedType) && !recipient.getUserId().equals(ownerId)) {
            throw new IllegalArgumentException("Selected personal profile does not match email");
        }
        requireEligibleProfile(normalizedType, ownerId, recipient.getUserId(), role);
        EventProfessionalAssociation association = association(
                eventId, normalizedType, ownerId, role, requesterUserId, recipient.getUserId());
        return eventProfessionals.add(association);
    }

    public List<EventProfessionalView> listEventProfessionals(
            String requesterUserId, String requesterEmail, String eventId
    ) {
        getEventUseCase.execute(requesterUserId, requesterEmail, eventId);
        List<EventProfessionalView> result = new ArrayList<>();
        List<EventProfessionalAssociation> associations = eventProfessionals.listByEvent(eventId, 200);
        List<String> organizationIds = associations.stream()
                .filter(a -> "ORG".equals(a.ownerType())).map(EventProfessionalAssociation::ownerId).distinct().toList();
        Map<String, Organization> organizationById = organizations.findMany(organizationIds);
        Set<String> personalOwnerIds = associations.stream()
                .filter(a -> "USER".equals(a.ownerType()))
                .map(EventProfessionalAssociation::ownerId)
                .collect(java.util.stream.Collectors.toSet());
        Map<String, User> usersById = users.findByIds(personalOwnerIds).stream()
                .filter(ProfessionalProfilesService::isActive)
                .collect(java.util.stream.Collectors.toMap(User::getUserId, user -> user));
        List<ProfessionalProfile> eventProfiles = profiles.findMany(associations.stream()
                .map(a -> new ProfessionalProfileKey(a.ownerType(), a.ownerId(), a.role())).toList());
        Map<String, ProfessionalProfile> profileByKey = new HashMap<>();
        for (ProfessionalProfile profile : eventProfiles) {
            profileByKey.put(profile.ownerKey() + "#" + profile.role().name(), profile);
        }
        for (EventProfessionalAssociation association : associations) {
            ProfessionalProfile profile = profileByKey.get(association.ownerType() + "#" + association.ownerId()
                    + "#" + association.role().name());
            if (profile == null || !profile.active()) continue;
            if ("ORG".equals(association.ownerType())) {
                Organization org = organizationById.get(association.ownerId());
                if (org != null && org.active()) {
                    result.add(new EventProfessionalView(association, profile, org, org.displayName()));
                }
            } else {
                User user = usersById.get(association.ownerId());
                if (user != null) {
                    result.add(new EventProfessionalView(
                            association, profile, null, user.getPreferredName()));
                }
            }
        }
        return List.copyOf(result);
    }

    public void removeProvider(String requesterUserId, String requesterEmail, String eventId, String associationKey) {
        requireEventOwner(requesterUserId, requesterEmail, eventId);
        eventProfessionals.remove(eventId, associationKey);
    }

    public void autoAssociateOnEventCreation(String userId, String eventId, String organizationId) {
        if (users.findById(userId).filter(ProfessionalProfilesService::isActive).isEmpty()) {
            if (organizationId == null || organizationId.isBlank()) return;
            throw new IllegalArgumentException("Active Ones account required for company events");
        }
        for (ProfessionalProfile profile : profiles.list("USER", userId)) {
            if (profile.active()) {
                eventProfessionals.add(association(eventId, "USER", userId, profile.role(), userId, null));
            }
        }
        if (organizationId == null || organizationId.isBlank()) return;
        String normalizedId = organizationId.trim();
        validateOrganizationForEvent(userId, normalizedId);
        for (ProfessionalProfile profile : profiles.list("ORG", normalizedId)) {
            if (profile.active()) {
                eventProfessionals.add(association(eventId, "ORG", normalizedId, profile.role(), userId, null));
            }
        }
    }

    public void validateOrganizationForEvent(String userId, String organizationId) {
        Organization organization = organizations.findById(organizationId)
                .filter(Organization::active)
                .orElseThrow(() -> new IllegalArgumentException("Selected organization is not active"));
        if (memberships.find(organizationId, userId).isEmpty()) {
            throw new EventForbiddenException("User is not a member of selected organization");
        }
        boolean hasActiveRole = profiles.list("ORG", organization.organizationId()).stream()
                .anyMatch(ProfessionalProfile::active);
        if (!hasActiveRole) {
            throw new IllegalArgumentException("Selected organization has no active professional role");
        }
    }

    public boolean isProfessionalPhotographerForEvent(String userId, String eventId) {
        if (profiles.find("USER", userId, ProfessionalRole.PHOTOGRAPHER)
                .filter(ProfessionalProfile::active).isPresent()) {
            return true;
        }
        List<String> associatedOrganizationIds = eventProfessionals.listByEvent(eventId, 200).stream()
                .filter(a -> "ORG".equals(a.ownerType()) && a.role() == ProfessionalRole.PHOTOGRAPHER)
                .map(EventProfessionalAssociation::ownerId).distinct().toList();
        if (associatedOrganizationIds.isEmpty()) return false;
        Set<String> memberOrganizations = memberships.findMemberOrganizationIds(userId, associatedOrganizationIds);
        if (memberOrganizations.isEmpty()) return false;
        Map<String, Organization> organizationById = organizations.findMany(new ArrayList<>(memberOrganizations));
        return profiles.findMany(profileKeys("ORG", new ArrayList<>(memberOrganizations))).stream()
                .anyMatch(profile -> profile.role() == ProfessionalRole.PHOTOGRAPHER && profile.active()
                        && organizationById.containsKey(profile.ownerId())
                        && organizationById.get(profile.ownerId()).active());
    }

    public List<ProfessionalNotificationView> listNotifications(String userId) {
        requireActiveUser(userId);
        List<EventProfessionalAssociation> associations = eventProfessionals.listNotifications(userId, 100);
        Map<String, String> titlesByEventId = eventsRepository.findByIds(
                        associations.stream().map(EventProfessionalAssociation::eventId).distinct().toList())
                .stream()
                .collect(java.util.stream.Collectors.toMap(
                        Event::getEventId, Event::getTitle, (first, ignored) -> first));
        return associations.stream()
                .map(association -> new ProfessionalNotificationView(
                        association, titlesByEventId.get(association.eventId())))
                .toList();
    }

    public Optional<ProviderNotificationDetails> getProviderNotificationDetails(
            String eventId, String associationKey, String recipientUserId
    ) {
        if (eventProfessionals.isNotificationEmailSent(eventId, associationKey)) return Optional.empty();
        EventProfessionalAssociation association = eventProfessionals.find(eventId, associationKey)
                .filter(value -> recipientUserId.equals(value.notifiedUserId()))
                .orElseThrow(() -> new IllegalArgumentException("Provider notification does not exist"));
        Event event = eventsRepository.findById(eventId)
                .orElseThrow(() -> new IllegalArgumentException("Event not found"));
        User recipient = requireActiveUser(recipientUserId);
        ProfessionalProfile profile = profiles.find(
                association.ownerType(), association.ownerId(), association.role()).orElse(null);
        String profileName = profile == null ? null : profile.displayName();
        if ("ORG".equals(association.ownerType())) {
            profileName = organizations.findById(association.ownerId())
                    .map(Organization::displayName)
                    .orElse(profileName);
        }
        return Optional.of(new ProviderNotificationDetails(
                event.getEventId(), event.getTitle(), recipient.getEmail(),
                association.role(), profileName));
    }

    public void markProviderNotificationSent(String eventId, String associationKey) {
        eventProfessionals.markNotificationEmailSent(eventId, associationKey);
    }

    public boolean claimProviderNotificationEmail(String eventId, String associationKey) {
        Instant now = Instant.now(clock);
        return eventProfessionals.claimNotificationEmail(
                eventId, associationKey, now, now.plus(Duration.ofMinutes(2)));
    }

    public void releaseProviderNotificationEmailClaim(String eventId, String associationKey) {
        eventProfessionals.releaseNotificationEmailClaim(eventId, associationKey);
    }

    private ProfessionalProfile saveProfile(
            String ownerType,
            String ownerId,
            ProfessionalRole role,
            boolean active,
            String displayName,
            String description,
            String offerings,
            String website,
            List<String> phoneNumbers,
            List<String> socialLinks,
            List<String> imageKeys
    ) {
        List<String> phones = normalizeList(phoneNumbers, MAX_PHONES, "phoneNumbers");
        List<String> socials = normalizeList(socialLinks, MAX_SOCIAL_LINKS, "socialLinks");
        List<String> images = normalizeList(imageKeys, MAX_IMAGES, "imageKeys");
        if (assetsService != null) assetsService.validateProfileKeys(ownerType, ownerId, role, images);
        Optional<ProfessionalProfile> existing = profiles.find(ownerType, ownerId, role);
        ProfessionalProfile next = new ProfessionalProfile(
                ownerType, ownerId, role, active, optionalText(displayName, 120),
                optionalText(description, 4000), optionalText(offerings, 2000),
                normalizeWebsite(website), phones, socials, images, Instant.now(clock),
                existing.map(ProfessionalProfile::version).orElse(0L) + 1L
        );
        return profiles.save(next, existing.map(ProfessionalProfile::version).orElse(0L));
    }

    private static List<ProfessionalProfileKey> profileKeys(String ownerType, List<String> ownerIds) {
        List<ProfessionalProfileKey> keys = new ArrayList<>(ownerIds.size() * 2);
        for (String ownerId : ownerIds) {
            keys.add(new ProfessionalProfileKey(ownerType, ownerId, ProfessionalRole.PHOTOGRAPHER));
            keys.add(new ProfessionalProfileKey(ownerType, ownerId, ProfessionalRole.ORGANIZER));
        }
        return keys;
    }

    private void requireEligibleProfile(String ownerType, String ownerId, String recipientUserId, ProfessionalRole role) {
        ProfessionalProfile profile = profiles.find(ownerType, ownerId, role)
                .filter(ProfessionalProfile::active)
                .orElseThrow(() -> new IllegalArgumentException("Selected professional role is not active"));
        if ("ORG".equals(ownerType)) {
            Organization org = organizations.findById(ownerId)
                    .filter(Organization::active)
                    .orElseThrow(() -> new IllegalArgumentException("Organization is not active"));
            if (memberships.find(org.organizationId(), recipientUserId).isEmpty()) {
                throw new IllegalArgumentException("Email is not a member of selected organization");
            }
        }
    }

    private EventProfessionalAssociation association(
            String eventId, String ownerType, String ownerId, ProfessionalRole role,
            String assignedBy, String notifiedUserId
    ) {
        String key = role.name() + "#" + ownerType + "#" + ownerId;
        return new EventProfessionalAssociation(eventId, key, ownerType, ownerId, role,
                assignedBy, notifiedUserId, Instant.now(clock));
    }

    private Organization requireOrganizationOwner(String requesterUserId, String organizationId) {
        Organization organization = organizations.findById(organizationId)
                .filter(Organization::active)
                .orElseThrow(() -> new IllegalArgumentException("Organization not found"));
        if (!organization.ownerUserId().equals(requesterUserId)) {
            throw new EventForbiddenException("Only the organization owner can manage it");
        }
        return organization;
    }

    private Event requireEventOwner(String requesterUserId, String requesterEmail, String eventId) {
        Event event = getEventUseCase.execute(requesterUserId, requesterEmail, eventId);
        if (!event.getOwnerId().equals(requesterUserId)) {
            throw new EventForbiddenException("Only the event owner can manage professionals");
        }
        return event;
    }

    private User requireActiveUser(String userId) {
        return users.findById(userId)
                .filter(ProfessionalProfilesService::isActive)
                .orElseThrow(() -> new IllegalArgumentException("Active Ones account required"));
    }

    private static boolean isActive(User user) {
        String status = user.getStatus();
        return status == null || status.isBlank() || User.STATUS_ACTIVE.equalsIgnoreCase(status);
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) throw new IllegalArgumentException("email is required");
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeOwnerType(String ownerType) {
        if (ownerType == null) throw new IllegalArgumentException("ownerType is required");
        return switch (ownerType.trim().toUpperCase(Locale.ROOT)) {
            case "USER" -> "USER";
            case "ORG", "ORGANIZATION", "COMPANY" -> "ORG";
            default -> throw new IllegalArgumentException("Unsupported profile owner type");
        };
    }

    private static String requireText(String value, String field, int maxLength) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is required and must be at most " + maxLength + " characters");
        }
        return normalized;
    }

    private static String optionalText(String value, int maxLength) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim();
        if (normalized.length() > maxLength) throw new IllegalArgumentException("Profile text is too long");
        return normalized;
    }

    private static String normalizeWebsite(String website) {
        String value = optionalText(website, 2048);
        if (value == null) return null;
        if (!value.startsWith("https://") && !value.startsWith("http://")) {
            throw new IllegalArgumentException("Website must use http or https");
        }
        return value;
    }

    private static List<String> normalizeList(List<String> values, int max, String field) {
        if (values == null || values.isEmpty()) return List.of();
        if (values.size() > max) throw new IllegalArgumentException(field + " exceeds maximum size " + max);
        List<String> normalized = values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        if (normalized.size() > max) throw new IllegalArgumentException(field + " exceeds maximum size " + max);
        return normalized;
    }

    public record OrganizationView(Organization organization, boolean owner, List<ProfessionalProfile> profiles) {}

    public record OrganizationViewPage(List<OrganizationView> items, String nextToken) {}

    public record ProviderChoicePage(List<ProviderChoice> items, String nextToken) {}

    public record ProviderChoice(
            String ownerType, String ownerId, String ownerName, String profileDisplayName,
            ProfessionalRole role, String recipientUserId
    ) {}

    public record ProfessionalNotificationView(
            EventProfessionalAssociation association,
            String eventTitle
    ) {}

    public record EventProfessionalView(
            EventProfessionalAssociation association,
            ProfessionalProfile profile,
            Organization organization,
            String ownerName
    ) {}

    public record ProviderNotificationDetails(
            String eventId,
            String eventTitle,
            String recipientEmail,
            ProfessionalRole role,
            String profileName
    ) {}
}
