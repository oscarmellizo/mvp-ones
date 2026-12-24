package com.ones.api.application.eventprofessionals.ports;

import java.util.List;
import java.util.Optional;
import java.time.Instant;

import com.ones.api.domain.professionalprofiles.EventProfessionalAssociation;

public interface EventProfessionalsRepository {
    Optional<EventProfessionalAssociation> find(String eventId, String associationKey);

    EventProfessionalAssociation add(EventProfessionalAssociation association);

    void remove(String eventId, String associationKey);

    List<EventProfessionalAssociation> listByEvent(String eventId, int limit);

    List<EventProfessionalAssociation> listNotifications(String userId, int limit);

    default boolean hasRecipientAssociation(String eventId, String userId) {
        return false;
    }

    boolean isNotificationEmailSent(String eventId, String associationKey);

    boolean claimNotificationEmail(
            String eventId, String associationKey, Instant now, Instant claimedUntil);

    void releaseNotificationEmailClaim(String eventId, String associationKey);

    void markNotificationEmailSent(String eventId, String associationKey);
}
