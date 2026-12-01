package com.ones.api.application.secret_santa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.secret_santa.ports.SecretSantaRepository;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.invitations.Invitation;
import com.ones.api.domain.secret_santa.SecretSantaGame;
import com.ones.api.domain.secret_santa.SecretSantaParticipant;
import com.ones.api.domain.users.User;

class SecretSantaServiceDrawTest {

    @Test
    void skipsNotificationQueriesWhileDrawIsProcessing() {
        SecretSantaRepository repository = mock(SecretSantaRepository.class);
        SecretSantaGame game = new SecretSantaGame(
                "event",
                "owner",
                SecretSantaGame.Status.DRAWING,
                null,
                "COP",
                null,
                null,
                null,
                null,
                "selection",
                3,
                "draw",
                1,
                null,
                null,
                2,
                Instant.EPOCH);
        when(repository.findGame("event")).thenReturn(Optional.of(game));
        SecretSantaService service = new SecretSantaService(
                repository,
                mock(InvitationsRepository.class),
                mock(UsersRepository.class),
                mock(EventsRepository.class),
                Clock.systemUTC(),
                null);

        assertTrue(service.notificationSummary("event", "owner").isEmpty());
        verify(repository, never()).notificationSummary("event", "draw");
    }

    @Test
    void drawCanStartWhenEmailDeliveryIsNotConfigured() {
        SecretSantaRepository repository = mock(SecretSantaRepository.class);
        InvitationsRepository invitations = mock(InvitationsRepository.class);
        UsersRepository users = mock(UsersRepository.class);
        SecretSantaEmailService emailService = mock(SecretSantaEmailService.class);
        Instant now = Instant.parse("2026-11-30T12:00:00Z");
        SecretSantaGame game = new SecretSantaGame(
                "event",
                "owner",
                SecretSantaGame.Status.OPEN,
                BigDecimal.valueOf(80000),
                "COP",
                LocalDate.of(2026, 12, 20),
                LocalTime.of(17, 0),
                "America/Bogota",
                "Casa",
                "selection",
                2,
                null,
                0,
                null,
                null,
                1,
                now);
        Invitation invitation = new Invitation(
                "event",
                "friend@example.com",
                "friend",
                "owner",
                Invitation.Status.accepted,
                now,
                now,
                "Event",
                "Casa",
                now,
                now);
        User friend = mock(User.class);
        when(friend.getUserId()).thenReturn("friend");
        when(friend.getEmail()).thenReturn("friend@example.com");
        when(friend.isClosedOrDeleted()).thenReturn(false);
        when(repository.findGame("event")).thenReturn(Optional.of(game));
        when(repository.listSelection("event", "selection")).thenReturn(List.of(
                new SecretSantaParticipant("owner", "Owner", "owner@example.com", "owner", true, now),
                new SecretSantaParticipant("friend", "Friend", "friend@example.com", "guest", true, now)));
        when(repository.membershipEpochs("event")).thenReturn(List.of(0L));
        when(repository.beginDrawWithMembershipFence(any(), anyLong(), anyString(), anyList()))
                .thenReturn(true);
        when(invitations.listAllByEventId("event")).thenReturn(List.of(invitation));
        when(invitations.findByInviteeEmailAndEventId("friend@example.com", "event"))
                .thenReturn(Optional.of(invitation));
        when(users.findById("owner")).thenReturn(Optional.empty());
        when(users.findById("friend")).thenReturn(Optional.of(friend));

        SecretSantaService service = new SecretSantaService(
                repository,
                invitations,
                users,
                mock(EventsRepository.class),
                Clock.systemUTC(),
                emailService);

        SecretSantaGame drawing = service.beginDraw("event", "owner", "request-1");

        assertEquals(SecretSantaGame.Status.DRAWING, drawing.status());
    }
}
