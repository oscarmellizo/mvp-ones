package com.ones.api.application.secret_santa;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.secret_santa.ports.SecretSantaRepository;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.secret_santa.SecretSantaGame;

class SecretSantaServicePrivacyTest {

    @Test
    void nonMemberIsRejectedBeforeAssignmentLookup() {
        SecretSantaRepository repository = mock(SecretSantaRepository.class);
        SecretSantaGame game = new SecretSantaGame(
                "event",
                "owner",
                SecretSantaGame.Status.DRAWN,
                null,
                "COP",
                null,
                null,
                null,
                null,
                "generation",
                2,
                "draw",
                1,
                null,
                null,
                3,
                Instant.EPOCH);
        when(repository.findGame("event")).thenReturn(Optional.of(game));
        UsersRepository users = mock(UsersRepository.class);
        when(users.findById("outsider")).thenReturn(Optional.empty());

        SecretSantaService service = new SecretSantaService(
                repository,
                mock(InvitationsRepository.class),
                users,
                mock(EventsRepository.class),
                Clock.systemUTC(),
                null);

        assertThrows(
                SecretSantaForbiddenException.class,
                () -> service.ownResult("event", "outsider"));
        verify(repository, never()).findAssignment("event", "draw", "outsider");
    }
}
