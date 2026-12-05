package com.ones.api.adapters.inbound.rest.events;

import java.time.Instant;
import java.util.List;

import com.ones.api.domain.events.Event;

public record EventResponse(
        String id,
        String ownerId,
        Instant createdAt,
        String title,
        String objective,
        String location,
        Instant startAt,
        Instant endAt,
        String coverKey,
        boolean allowGuestInvites,
        boolean inviteLinkEnabled,
        List<String> frameIds,
        String eventCode,
        Event.Mode mode,
        Event.MasterEventType masterType,
        String masterEventId,
        Long masterRevision,
        boolean masterPublished,
        Instant salesCloseAt,
        String packageName,
        String packagePrice,
        String packageCurrency,
        Integer bibNumberMin,
        Integer bibNumberMax
) {
}
