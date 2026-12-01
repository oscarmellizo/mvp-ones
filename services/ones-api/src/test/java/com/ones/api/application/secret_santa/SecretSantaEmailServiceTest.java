package com.ones.api.application.secret_santa;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.secret_santa.ports.SecretSantaRepository;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import software.amazon.awssdk.services.sesv2.SesV2Client;

class SecretSantaEmailServiceTest {

    @Test
    void unavailableEmailDeliveryIsPersistedAsFailedAfterDraw() {
        SecretSantaRepository repository = mock(SecretSantaRepository.class);
        when(repository.claimNotification(
                "event", "draw", "participant", "RESULT", "person@example.com"))
                .thenReturn("lease");
        SecretSantaEmailService service = new SecretSantaEmailService(
                mock(SesV2Client.class),
                repository,
                mock(EventsRepository.class),
                new SimpleMeterRegistry(),
                "",
                "",
                false);

        assertThrows(
                IllegalStateException.class,
                () -> service.deliver(
                        "event", "draw", "participant", "RESULT", "person@example.com"));

        verify(repository).completeNotification(
                "event", "draw", "participant", "RESULT", "lease", "FAILED");
    }
}
