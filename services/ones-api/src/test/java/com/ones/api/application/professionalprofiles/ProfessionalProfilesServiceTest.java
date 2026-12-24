package com.ones.api.application.professionalprofiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProfessionalProfilesServiceTest {
    private static final Instant NOW = Instant.parse("2025-01-01T00:00:00Z");

    @Mock private ProfessionalProfilesRepository profiles;
    @Mock private OrganizationsRepository organizations;
    @Mock private OrganizationMembershipsRepository memberships;
    @Mock private EventProfessionalsRepository eventProfessionals;
    @Mock private UsersRepository users;
    @Mock private GetEventUseCase getEventUseCase;
    @Mock private EventsRepository eventsRepository;

    private ProfessionalProfilesService service;

    @BeforeEach
    void setUp() {
        service = new ProfessionalProfilesService(
                profiles, organizations, memberships, eventProfessionals, users, getEventUseCase, eventsRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void rejectsTooManyImagesBeforeWritingProfile() {
        when(users.findById("user-1")).thenReturn(Optional.of(user("user-1", "user@example.com")));

        assertThrows(IllegalArgumentException.class, () -> service.savePersonalProfile(
                "user-1", ProfessionalRole.PHOTOGRAPHER, true, "Studio", null, null, null,
                List.of(), List.of(), java.util.Collections.nCopies(13, "image-key")));
        verify(profiles, never()).save(any(), eq(0L));
    }

    @Test
    void looksUpPersonalAndCompanyProvidersWithBoundedBatchReads() {
        User target = user("photographer-1", "photo@example.com");
        Organization company = new Organization("org-1", "owner-1", "Studio One", true, NOW, NOW);
        ProfessionalProfile personal = profile("USER", target.getUserId(), ProfessionalRole.PHOTOGRAPHER);
        ProfessionalProfile companyOrganizer = profile("ORG", company.organizationId(), ProfessionalRole.ORGANIZER);
        Event event = event("event-1", "owner-1");
        when(getEventUseCase.execute("owner-1", "owner@example.com", "event-1")).thenReturn(event);
        when(users.findByEmailIndexed("photo@example.com")).thenReturn(Optional.of(target));
        when(memberships.listByUser(target.getUserId(), 25, null))
                .thenReturn(new OrganizationMembershipPage(
                        List.of(new OrganizationMembership("org-1", target.getUserId(), target.getEmail(), NOW)),
                        "next-page"));
        when(organizations.findMany(List.of("org-1"))).thenReturn(Map.of("org-1", company));
        when(profiles.findMany(anyList())).thenReturn(List.of(personal, companyOrganizer));

        var page = service.lookupProviders(
                "owner-1", "owner@example.com", "event-1", "photo@example.com", 25, null);

        assertEquals("next-page", page.nextToken());
        assertEquals(2, page.items().size());
        assertTrue(page.items().stream().anyMatch(choice -> choice.ownerType().equals("USER")));
        assertTrue(page.items().stream().anyMatch(choice -> choice.ownerType().equals("ORG")));
        verify(profiles).findMany(anyList());
    }

    @Test
    void providerLookupContinuationDoesNotRepeatPersonalProfiles() {
        User target = user("photographer-1", "photo@example.com");
        Organization company = new Organization("org-2", "owner-2", "Studio Two", true, NOW, NOW);
        Event event = event("event-1", "owner-1");
        when(getEventUseCase.execute("owner-1", "owner@example.com", "event-1")).thenReturn(event);
        when(users.findByEmailIndexed("photo@example.com")).thenReturn(Optional.of(target));
        when(memberships.listByUser(target.getUserId(), 25, "cursor"))
                .thenReturn(new OrganizationMembershipPage(
                        List.of(new OrganizationMembership("org-2", target.getUserId(), target.getEmail(), NOW)),
                        null));
        when(organizations.findMany(List.of("org-2"))).thenReturn(Map.of("org-2", company));
        when(profiles.findMany(anyList()))
                .thenReturn(List.of(profile("USER", target.getUserId(), ProfessionalRole.PHOTOGRAPHER),
                        profile("ORG", company.organizationId(), ProfessionalRole.ORGANIZER)));

        var page = service.lookupProviders(
                "owner-1", "owner@example.com", "event-1", "photo@example.com", 25, "cursor");

        assertEquals(1, page.items().size());
        assertEquals("ORG", page.items().get(0).ownerType());
        assertEquals(ProfessionalRole.ORGANIZER, page.items().get(0).role());
    }

    @Test
    void determinesProfessionalCompanyUploadsUsingEventAssociationAndBatchMembershipRead() {
        EventProfessionalAssociation association = new EventProfessionalAssociation(
                "event-1", "PHOTOGRAPHER#ORG#org-1", "ORG", "org-1",
                ProfessionalRole.PHOTOGRAPHER, "owner-1", "owner-1", NOW);
        Organization company = new Organization("org-1", "owner-1", "Studio One", true, NOW, NOW);
        when(profiles.find("USER", "uploader-1", ProfessionalRole.PHOTOGRAPHER)).thenReturn(Optional.empty());
        when(eventProfessionals.listByEvent("event-1", 200)).thenReturn(List.of(association));
        when(memberships.findMemberOrganizationIds("uploader-1", List.of("org-1"))).thenReturn(Set.of("org-1"));
        when(organizations.findMany(List.of("org-1"))).thenReturn(Map.of("org-1", company));
        when(profiles.findMany(anyList())).thenReturn(
                List.of(profile("ORG", "org-1", ProfessionalRole.PHOTOGRAPHER)));

        assertTrue(service.isProfessionalPhotographerForEvent("uploader-1", "event-1"));
    }

    @Test
    void onlyOrganizationOwnerCanRemoveMembers() {
        when(organizations.findById("org-1"))
                .thenReturn(Optional.of(new Organization("org-1", "owner-1", "Studio One", true, NOW, NOW)));

        assertThrows(EventForbiddenException.class,
                () -> service.removeOrganizationMember("member-1", "org-1", "member-2"));
        verify(memberships, never()).remove(any(), any());
    }

    @Test
    void organizationMembershipPageIsPassedThroughWithoutLoadingEveryMembership() {
        when(users.findById("user-1")).thenReturn(Optional.of(user("user-1", "user@example.com")));
        when(memberships.listByUser("user-1", 10, "cursor"))
                .thenReturn(new OrganizationMembershipPage(List.of(), "cursor-2"));
        when(organizations.findMany(List.of())).thenReturn(Map.of());
        when(profiles.findMany(anyList())).thenReturn(List.of());

        var page = service.listMyOrganizations("user-1", 10, "cursor");

        assertFalse(page.items().iterator().hasNext());
        assertEquals("cursor-2", page.nextToken());
        verify(memberships).listByUser("user-1", 10, "cursor");
    }

    @Test
    void notificationTitlesAreResolvedWithOneBoundedBatchRead() {
        when(users.findById("user-1"))
                .thenReturn(Optional.of(user("user-1", "user@example.com")));
        EventProfessionalAssociation association = new EventProfessionalAssociation(
                "event-1", "PHOTOGRAPHER#USER#user-1", "USER", "user-1",
                ProfessionalRole.PHOTOGRAPHER, "owner-1", "user-1", NOW);
        when(eventProfessionals.listNotifications("user-1", 100)).thenReturn(List.of(association));
        when(eventsRepository.findByIds(List.of("event-1"))).thenReturn(List.of(event("event-1", "owner-1")));

        var notifications = service.listNotifications("user-1");

        assertEquals(1, notifications.size());
        assertEquals("Event", notifications.get(0).eventTitle());
        assertEquals(association, notifications.get(0).association());
        verify(eventsRepository).findByIds(List.of("event-1"));
    }

    private static User user(String id, String email) {
        return new User(id, email, "Test User", "Test", "User", null, "Test", "google", "es",
                true, NOW, NOW);
    }

    private static Event event(String eventId, String ownerId) {
        return new Event(eventId, ownerId, NOW, "Event", "Objective", "Location", NOW, NOW,
                null, true, true, List.of(), "123456");
    }

    private static ProfessionalProfile profile(String ownerType, String ownerId, ProfessionalRole role) {
        return new ProfessionalProfile(ownerType, ownerId, role, true, "Profile", "Description",
                "Services", "https://example.com", List.of(), List.of(), List.of(), NOW, 1);
    }
}
