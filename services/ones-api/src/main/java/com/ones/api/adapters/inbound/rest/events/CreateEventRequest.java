package com.ones.api.adapters.inbound.rest.events;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import com.ones.api.domain.events.Event;

public record CreateEventRequest(
        @NotBlank String title,
        @NotBlank String objective,
        @NotBlank String location,
        @NotNull Instant startAt,
        @NotNull Instant endAt,
        String coverReservationId,
        List<String> inviteeEmails,
        Boolean allowGuestInvites,
        List<String> frameIds,
        Boolean includeTournament,
        Boolean includeSecretSanta,
        Event.MasterEventType masterType,
        String organizationId
) {
    public CreateEventRequest(
            String title,
            String objective,
            String location,
            Instant startAt,
            Instant endAt,
            String coverReservationId,
            List<String> inviteeEmails,
            Boolean allowGuestInvites,
            List<String> frameIds,
            Boolean includeTournament,
            Boolean includeSecretSanta,
            Event.MasterEventType masterType
    ) {
        this(title, objective, location, startAt, endAt, coverReservationId, inviteeEmails,
                allowGuestInvites, frameIds, includeTournament, includeSecretSanta, masterType, null);
    }
}
