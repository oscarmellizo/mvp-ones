package com.ones.api.application.events;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.application.eventprofessionals.ports.EventProfessionalsRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.invitations.Invitation;

public class GetEventUseCase {

    private final EventsRepository repository;
    private final InvitationsRepository invitationsRepository;
    private final MasterCollaboratorsRepository collaboratorsRepository;
    private final EventProfessionalsRepository eventProfessionalsRepository;

    public GetEventUseCase(EventsRepository repository, InvitationsRepository invitationsRepository) {
        this(repository, invitationsRepository, null, null);
    }

    public GetEventUseCase(
            EventsRepository repository,
            InvitationsRepository invitationsRepository,
            MasterCollaboratorsRepository collaboratorsRepository
    ) {
        this(repository, invitationsRepository, collaboratorsRepository, null);
    }

    public GetEventUseCase(
            EventsRepository repository,
            InvitationsRepository invitationsRepository,
            MasterCollaboratorsRepository collaboratorsRepository,
            EventProfessionalsRepository eventProfessionalsRepository
    ) {
        this.repository = repository;
        this.invitationsRepository = invitationsRepository;
        this.collaboratorsRepository = collaboratorsRepository;
        this.eventProfessionalsRepository = eventProfessionalsRepository;
    }

    public Event execute(String ownerId, String inviteeEmail, String eventId) {
        Event event = repository.findById(eventId).orElseThrow(() -> new EventNotFoundException(eventId));

        if (event.getOwnerId().equals(ownerId)) {
            return event;
        }

        if (event.getMode() == Event.Mode.MASTER
                && collaboratorsRepository != null
                && ownerId != null
                && collaboratorsRepository.hasPhotographerAccess(event.getEventId(), ownerId)) {
            return event;
        }

        if (eventProfessionalsRepository != null
                && ownerId != null
                && eventProfessionalsRepository.hasRecipientAssociation(eventId, ownerId)) {
            return event;
        }

        if (inviteeEmail == null || inviteeEmail.isBlank()) {
            throw new EventNotFoundException(eventId);
        }

        Invitation inv = invitationsRepository.findByInviteeEmailAndEventId(inviteeEmail, eventId)
                .filter(i -> i.getStatus() == Invitation.Status.accepted)
                .orElseThrow(() -> new EventNotFoundException(eventId));

        return event;
    }
}
