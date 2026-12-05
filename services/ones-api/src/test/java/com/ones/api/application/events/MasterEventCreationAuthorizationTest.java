package com.ones.api.application.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import com.ones.api.adapters.inbound.rest.events.CreateEventRequest;
import com.ones.api.adapters.inbound.rest.events.EventsController;
import com.ones.api.application.admin.AdminAccessService;
import com.ones.api.domain.events.Event;

class MasterEventCreationAuthorizationTest {

    @Test
    void nonAdminCannotCreateMasterEventEvenWhenRequestContainsMasterType() {
        CreateEventUseCase createEventUseCase = mock(CreateEventUseCase.class);
        AdminAccessService adminAccessService = mock(AdminAccessService.class);
        Authentication authentication = mock(Authentication.class);
        when(authentication.getName()).thenReturn("regular-user");
        when(adminAccessService.isAdmin(authentication)).thenReturn(false);
        EventsController controller = new EventsController(
                createEventUseCase, null, null, null, null, null, null, null, null, null, null,
                adminAccessService);
        CreateEventRequest request = new CreateEventRequest(
                "Carrera", "Carrera atlética", "Bogotá",
                Instant.parse("2026-05-01T00:00:00Z"), Instant.parse("2026-05-02T00:00:00Z"),
                null, List.of(), false, List.of(), false, false, Event.MasterEventType.RACE);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> controller.create(authentication, request));

        assertEquals(403, error.getStatusCode().value());
        verifyNoInteractions(createEventUseCase);
    }
}
