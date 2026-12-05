package com.ones.api.adapters.inbound.rest.discovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ones.api.application.masterevents.CloneMasterEventService;
import com.ones.api.application.masterevents.ports.MasterDiscoveryRepository;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class DiscoveryMasterEventsControllerTest {

    @Test
    void listUsesTheIndexedCursorAndReturnsOnlyPublicProjectionFields() {
        MasterDiscoveryRepository discovery = mock(MasterDiscoveryRepository.class);
        String sortKey = "0177750000000#master-1";
        var entry = new MasterDiscoveryRepository.Entry(
                "master-1", "RACE", "City Race", "Official race", "Bogota",
                Instant.parse("2026-05-01T10:00:00Z"),
                Instant.parse("2026-05-01T14:00:00Z"),
                3, "Race pack", "25000.00", "COP",
                Instant.parse("2026-05-31T14:00:00Z"));
        when(discovery.listPublished("RACE", 10, null, Instant.parse("2026-04-01T00:00:00Z")))
                .thenReturn(new MasterDiscoveryRepository.Page(List.of(entry), sortKey));

        DiscoveryMasterEventsController controller = new DiscoveryMasterEventsController(
                discovery,
                Clock.fixed(Instant.parse("2026-04-01T00:00:00Z"), ZoneOffset.UTC),
                mock(CloneMasterEventService.class),
                new SimpleMeterRegistry());
        var response = controller.list("RACE", 10, null);

        assertEquals(200, response.getStatusCode().value());
        assertNotNull(response.getHeaders().getCacheControl());
        assertEquals("master-1", response.getBody().items().get(0).eventId());
        assertEquals("25000.00", response.getBody().items().get(0).packagePrice());
        assertEquals(sortKey, new String(
                java.util.Base64.getUrlDecoder().decode(response.getBody().nextCursor()),
                java.nio.charset.StandardCharsets.UTF_8));
        verify(discovery).listPublished("RACE", 10, null, Instant.parse("2026-04-01T00:00:00Z"));
    }
}
