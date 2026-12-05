package com.ones.api.application.events;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.masterevents.ports.MasterCollaboratorsRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.invitations.Invitation;

public class ListEventsUseCase {

    private final EventsRepository repository;
    private final InvitationsRepository invitationsRepository;
    private final Clock clock;
    private final MasterCollaboratorsRepository collaboratorsRepository;

    public ListEventsUseCase(EventsRepository repository, InvitationsRepository invitationsRepository, Clock clock) {
        this(repository, invitationsRepository, clock, null);
    }

    public ListEventsUseCase(
            EventsRepository repository,
            InvitationsRepository invitationsRepository,
            Clock clock,
            MasterCollaboratorsRepository collaboratorsRepository
    ) {
        this.repository = repository;
        this.invitationsRepository = invitationsRepository;
        this.clock = clock;
        this.collaboratorsRepository = collaboratorsRepository;
    }

    public List<Event> execute(String ownerId, String email, int limit) {
        List<Event> owned = repository.listByOwnerId(ownerId, limit);
        Set<String> seen = new HashSet<>(owned.stream().map(Event::getEventId).toList());
        List<Event> combined = new ArrayList<>(owned);

        if (collaboratorsRepository != null && ownerId != null && !ownerId.isBlank()) {
            List<String> masterIds = collaboratorsRepository.listByUserId(ownerId, Math.min(limit, 100))
                    .stream()
                    .map(MasterCollaboratorsRepository.Collaborator::eventId)
                    .filter(id -> id != null && !id.isBlank() && !seen.contains(id))
                    .distinct()
                    .toList();
            for (Event event : repository.findByIds(masterIds)) {
                if (event.getMode() == Event.Mode.MASTER && seen.add(event.getEventId())) {
                    combined.add(event);
                }
            }
        }

        if (email != null && !email.isBlank()) {
            List<Invitation> accepted = invitationsRepository.listAcceptedByInviteeEmail(email.trim().toLowerCase(), 100);
            List<String> inviteEventIds = accepted.stream()
                    .map(Invitation::getEventId)
                    .filter(id -> id != null && !id.isBlank())
                    .map(String::trim)
                    .filter(id -> !seen.contains(id))
                    .distinct()
                    .toList();

            if (!inviteEventIds.isEmpty()) {
                for (Event e : repository.findByIds(inviteEventIds)) {
                    if (e == null) continue;
                    if (e.getEventId() == null || e.getEventId().isBlank()) continue;
                    if (seen.add(e.getEventId())) {
                        combined.add(e);
                    }
                }
            }
        }

        Collections.sort(combined, (a, b) -> b.getStartAt().compareTo(a.getStartAt()));
        return combined;
    }
}
