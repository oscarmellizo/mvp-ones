package com.ones.api.application.masterevents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.invitations.Invitation;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.users.User;

class MasterCollaboratorServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void assignsActivePhotographerUsingNormalizedEmailAndIndexedLookup() {
        EventsRepository events = mock(EventsRepository.class);
        UsersRepository users = mock(UsersRepository.class);
        MasterCollaboratorsRepository collaborators = mock(MasterCollaboratorsRepository.class);
        InvitationsRepository invitations = mock(InvitationsRepository.class);
        when(events.findById("master-1")).thenReturn(Optional.of(master()));
        when(users.findByEmailIndexed("photographer@example.com"))
                .thenReturn(Optional.of(user(User.STATUS_ACTIVE)));
        when(invitations.findByInviteeEmailAndEventId("photographer@example.com", "master-1"))
                .thenReturn(Optional.empty());

        MasterCollaboratorService service = new MasterCollaboratorService(
                events, users, collaborators, invitations, Clock.fixed(NOW, ZoneOffset.UTC));

        var result = service.assignPhotographerByEmail(
                "admin-1", "admin@ones.events", "master-1", " Photographer@Example.com ");

        assertEquals("photographer-1", result.userId());
        assertEquals("photographer@example.com", result.email());
        assertEquals("PHOTOGRAPHER", result.role());
        verify(users).findByEmailIndexed("photographer@example.com");
        verify(collaborators).assignPhotographer(
                eq("master-1"), eq("photographer-1"), eq(NOW), any(MasterAuditEntry.class),
                org.mockito.ArgumentMatchers.argThat(invitation ->
                invitation.getEventId().equals("master-1")
                        && invitation.getInviteeEmail().equals("photographer@example.com")
                        && invitation.getInviteeUserId().equals("photographer-1")
                        && invitation.getStatus() == Invitation.Status.accepted));
        verify(invitations, never()).upsert(any());
    }

    @Test
    void rejectsUnknownOrInactivePhotographersBeforeAssignment() {
        EventsRepository events = mock(EventsRepository.class);
        UsersRepository users = mock(UsersRepository.class);
        MasterCollaboratorsRepository collaborators = mock(MasterCollaboratorsRepository.class);
        InvitationsRepository invitations = mock(InvitationsRepository.class);
        when(events.findById("master-1")).thenReturn(Optional.of(master()));
        when(users.findByEmailIndexed("missing@example.com")).thenReturn(Optional.empty());
        when(users.findByEmailIndexed("inactive@example.com"))
                .thenReturn(Optional.of(user(User.STATUS_DISABLED)));

        MasterCollaboratorService service = new MasterCollaboratorService(
                events, users, collaborators, invitations, Clock.fixed(NOW, ZoneOffset.UTC));

        assertThrows(MasterEventValidationException.class, () ->
                service.assignPhotographerByEmail(
                        "admin-1", "admin@ones.events", "master-1", "missing@example.com"));
        assertThrows(MasterEventValidationException.class, () ->
                service.assignPhotographerByEmail(
                        "admin-1", "admin@ones.events", "master-1", "inactive@example.com"));

        verify(collaborators, never()).assignPhotographer(
                eq("master-1"), any(), any(), any());
        verify(invitations, never()).upsert(any());
    }

    @Test
    void revokingPhotographerRemovesAcceptedGuestMembership() {
        EventsRepository events = mock(EventsRepository.class);
        UsersRepository users = mock(UsersRepository.class);
        MasterCollaboratorsRepository collaborators = mock(MasterCollaboratorsRepository.class);
        InvitationsRepository invitations = mock(InvitationsRepository.class);
        when(events.findById("master-1")).thenReturn(Optional.of(master()));
        when(users.findById("photographer-1")).thenReturn(Optional.of(user(User.STATUS_ACTIVE)));

        MasterCollaboratorService service = new MasterCollaboratorService(
                events, users, collaborators, invitations, Clock.fixed(NOW, ZoneOffset.UTC));

        service.revokePhotographer("admin-1", "admin@ones.events", "master-1", "photographer-1");

        verify(collaborators).revoke(
                eq("master-1"), eq("photographer-1"), any(MasterAuditEntry.class),
                eq("photographer@example.com"));
        verify(invitations, never()).delete(any(), any());
    }

    private static Event master() {
        return new Event(
                "master-1", "admin-1", NOW, "Race", "Official race", "Bogota",
                NOW, NOW, null, false, false, List.of(), "master-code",
                Event.MasterEventType.RACE, null, 1L, true, null,
                "Package", "50", "COP", 1, 10000);
    }

    private static User user(String status) {
        String email = status.equals(User.STATUS_ACTIVE)
                ? "photographer@example.com"
                : "inactive@example.com";
        return new User(
                "photographer-1", email, "Photographer", null, null, null,
                "Photographer", "email", "es", false, NOW, NOW,
                status, null, null);
    }
}
