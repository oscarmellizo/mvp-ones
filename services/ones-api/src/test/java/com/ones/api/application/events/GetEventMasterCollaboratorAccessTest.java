package com.ones.api.application.events;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.application.eventprofessionals.ports.EventProfessionalsRepository;
import com.ones.api.domain.events.Event;

class GetEventMasterCollaboratorAccessTest {

    @Test
    void photographerCanReadOnlyTheAssignedMasterEvent() {
        EventsRepository events = mock(EventsRepository.class);
        InvitationsRepository invitations = mock(InvitationsRepository.class);
        MasterCollaboratorsRepository collaborators = mock(MasterCollaboratorsRepository.class);
        Event master = event("master-1", Event.MasterEventType.RACE, null);
        when(events.findById("master-1")).thenReturn(Optional.of(master));
        when(collaborators.hasPhotographerAccess("master-1", "photographer-1")).thenReturn(true);

        Event result = new GetEventUseCase(events, invitations, collaborators)
                .execute("photographer-1", null, "master-1");

        assertSame(master, result);
        verify(collaborators).hasPhotographerAccess("master-1", "photographer-1");
        verifyNoInteractions(invitations);
    }

    @Test
    void photographerAssignmentDoesNotGrantAccessToNormalEvents() {
        EventsRepository events = mock(EventsRepository.class);
        InvitationsRepository invitations = mock(InvitationsRepository.class);
        MasterCollaboratorsRepository collaborators = mock(MasterCollaboratorsRepository.class);
        when(events.findById("normal-1")).thenReturn(Optional.of(event("normal-1", null, null)));

        assertThrows(EventNotFoundException.class, () ->
                new GetEventUseCase(events, invitations, collaborators)
                        .execute("photographer-1", null, "normal-1"));
        verifyNoInteractions(collaborators, invitations);
    }

    @Test
    void associatedProfessionalCanReadEventWithoutGuestInvitation() {
        EventsRepository events = mock(EventsRepository.class);
        InvitationsRepository invitations = mock(InvitationsRepository.class);
        MasterCollaboratorsRepository collaborators = mock(MasterCollaboratorsRepository.class);
        EventProfessionalsRepository professionals = mock(EventProfessionalsRepository.class);
        Event normal = event("normal-1", null, null);
        when(events.findById("normal-1")).thenReturn(Optional.of(normal));
        when(professionals.hasRecipientAssociation("normal-1", "provider-1")).thenReturn(true);

        Event result = new GetEventUseCase(events, invitations, collaborators, professionals)
                .execute("provider-1", null, "normal-1");

        assertSame(normal, result);
        verify(professionals).hasRecipientAssociation("normal-1", "provider-1");
        verifyNoInteractions(invitations);
    }

    private static Event event(String eventId, Event.MasterEventType type, String masterEventId) {
        return new Event(eventId, "owner-1", Instant.parse("2026-01-01T00:00:00Z"),
                "Event", "", "", Instant.parse("2026-05-01T00:00:00Z"),
                Instant.parse("2026-05-02T00:00:00Z"), null, false, false,
                List.of(), null, type, masterEventId, type == null ? null : 1L);
    }
}
