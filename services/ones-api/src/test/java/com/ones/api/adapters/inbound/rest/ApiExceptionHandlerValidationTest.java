package com.ones.api.adapters.inbound.rest;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.ones.api.adapters.inbound.rest.events.EventsController;
import com.ones.api.application.admin.AdminAccessService;
import com.ones.api.application.events.CreateEventUseCase;
import com.ones.api.application.events.EventsMetadataService;
import com.ones.api.application.events.GetEventUseCase;
import com.ones.api.application.events.InviteEventGuestsUseCase;
import com.ones.api.application.events.ListEventGuestsUseCase;
import com.ones.api.application.events.ListEventsUseCase;
import com.ones.api.application.events.DeleteEventUseCase;
import com.ones.api.application.events.UpdateEventUseCase;
import com.ones.api.application.events.invitelink.JoinEventByCodeUseCase;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.users.ports.UsersRepository;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;

@WebMvcTest(controllers = EventsController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(ApiExceptionHandler.class)
class ApiExceptionHandlerValidationTest {

    @Autowired
    private MockMvc mvc;

    @MockBean
    private CreateEventUseCase createEventUseCase;

    @MockBean
    private ListEventsUseCase listEventsUseCase;

    @MockBean
    private GetEventUseCase getEventUseCase;

    @MockBean
    private EventsMetadataService eventsMetadataService;

    @MockBean
    private InvitationsRepository invitationsRepository;

    @MockBean
    private UsersRepository usersRepository;

    @MockBean
    private InviteEventGuestsUseCase inviteEventGuestsUseCase;

    @MockBean
    private ListEventGuestsUseCase listEventGuestsUseCase;

    @MockBean
    private UpdateEventUseCase updateEventUseCase;

    @MockBean
    private DeleteEventUseCase deleteEventUseCase;

    @MockBean
    private JoinEventByCodeUseCase joinEventByCodeUseCase;

    @MockBean
    private AdminAccessService adminAccessService;

    @Test
    void createEvent_whenInvalidBody_returnsBadRequestWithDetails() throws Exception {
        // Missing required fields: title/objective/location/startAt/endAt
        mvc.perform(
                        post("/v1/events")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}")
                )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.details").isArray())
                .andExpect(jsonPath("$.details[0].field").exists())
                .andExpect(jsonPath("$.details[0].message").value(containsString("must")));
    }

    @Test
    void dynamodbError_includesAwsRequestIdForDiagnosis() {
        DynamoDbException exception = org.mockito.Mockito.mock(DynamoDbException.class);
        org.mockito.Mockito.when(exception.requestId()).thenReturn("aws-request-123");

        var response = new ApiExceptionHandler().dynamodb(exception);

        assertEquals(500, response.getStatusCode().value());
        assertEquals("aws_dynamodb_error", response.getBody().get("error"));
        assertEquals("aws-request-123", response.getBody().get("awsRequestId"));
    }

    @Test
    void unexpectedError_includesCorrelatableRequestId() {
        var response = new ApiExceptionHandler().unexpected(new IllegalArgumentException("failure"));

        assertEquals(500, response.getStatusCode().value());
        assertEquals("internal_error", response.getBody().get("error"));
        org.junit.jupiter.api.Assertions.assertFalse(
                response.getHeaders().getFirst("X-Ones-Request-Id").isBlank());
    }
}
