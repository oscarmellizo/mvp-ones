package com.ones.api.application.invitations.ports;

import java.util.List;
import java.util.Optional;

import com.ones.api.domain.invitations.Invitation;

public interface InvitationsRepository {

    Optional<Invitation> findByInviteeEmailAndEventId(String inviteeEmail, String eventId);

    Invitation upsert(Invitation invitation);

    List<Invitation> listByInviteeEmail(String inviteeEmail, int limit);

    List<Invitation> listByEventId(String eventId, int limit);

    default List<Invitation> listAllByEventId(String eventId) {
        return listByEventId(eventId, 200);
    }

    List<Invitation> listAcceptedByInviteeEmail(String inviteeEmail, int limit);

    void delete(String inviteeEmail, String eventId);

    void deleteAllByEventId(String eventId);
}
