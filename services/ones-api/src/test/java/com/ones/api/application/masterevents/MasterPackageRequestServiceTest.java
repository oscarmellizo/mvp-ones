package com.ones.api.application.masterevents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.EventForbiddenException;
import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.masterevents.ports.MasterCommercialRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;
import com.ones.api.domain.masterevents.MasterPackageRequest;

class MasterPackageRequestServiceTest {

    private static final Instant NOW = Instant.parse("2026-05-10T12:00:00Z");

    @Test
    void createsCanonicalOwnerRequestAndCommitsOneAuditEntryPerBib() {
        EventsRepository events = mock(EventsRepository.class);
        MasterCommercialRepository commercial = mock(MasterCommercialRepository.class);
        stubEvents(events);
        when(commercial.findRequest(any())).thenReturn(Optional.empty());
        when(commercial.createRequestWithAudit(any(), anyList())).thenReturn(true);

        MasterPackageRequest request = service(events, commercial).createRequest(
                "owner-1", "runner@example.com", "clone-1",
                List.of("001-23", "ab 007"), "request-key-001");

        assertEquals(List.of("00123", "AB007"), request.bibNumbers());
        assertEquals(MasterPackageRequest.Status.PENDING, request.status());
        assertEquals("25000.125", request.packagePrice());
        var captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(commercial).createRequestWithAudit(any(), captor.capture());
        @SuppressWarnings("unchecked")
        List<MasterAuditEntry> audit = (List<MasterAuditEntry>) captor.getValue();
        assertEquals(2, audit.size());
        assertEquals("REQUEST_CREATED", audit.get(0).action());
    }

    @Test
    void sameIdempotencyKeyAndCanonicalBibsReturnOriginalRequest() {
        EventsRepository events = mock(EventsRepository.class);
        MasterCommercialRepository commercial = mock(MasterCommercialRepository.class);
        stubEvents(events);
        AtomicReference<MasterPackageRequest> stored = new AtomicReference<>();
        when(commercial.findRequest(any())).thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(commercial.createRequestWithAudit(any(), anyList())).thenAnswer(invocation -> {
            stored.set(invocation.getArgument(0));
            return true;
        });
        MasterPackageRequestService service = service(events, commercial);

        MasterPackageRequest first = service.createRequest(
                "owner-1", null, "clone-1", List.of("ab-007", "00123"), "request-key-002");
        MasterPackageRequest retry = service.createRequest(
                "owner-1", null, "clone-1", List.of("00123", "AB 007"), "request-key-002");

        assertSame(first, retry);
        verify(commercial).createRequestWithAudit(any(), anyList());
    }

    @Test
    void rejectsNonOwnerAndDoesNotWriteARequest() {
        EventsRepository events = mock(EventsRepository.class);
        MasterCommercialRepository commercial = mock(MasterCommercialRepository.class);
        stubEvents(events);

        assertThrows(EventForbiddenException.class, () -> service(events, commercial).createRequest(
                "another-user", null, "clone-1", List.of("123"), "request-key-003"));
        verify(commercial, never()).createRequestWithAudit(any(), anyList());
    }

    @Test
    void pendingOwnerCanReplaceBibSetWithOptimisticRevisionAndAuditDiff() {
        EventsRepository events = mock(EventsRepository.class);
        MasterCommercialRepository commercial = mock(MasterCommercialRepository.class);
        stubEvents(events);
        MasterPackageRequest current = new MasterPackageRequest(
                "request-1", "master-1", "clone-1", "owner-1", List.of("100", "200"),
                MasterPackageRequest.Status.PENDING, "Race package", "25000.125", "COP",
                NOW.minusSeconds(60), NOW.minusSeconds(60), 1, null, "original-fingerprint");
        when(commercial.findRequest("request-1")).thenReturn(Optional.of(current));
        when(commercial.updatePendingBibsWithAudit(any(), any(Long.class), anyList())).thenReturn(true);

        MasterPackageRequest updated = service(events, commercial).updateBibNumbers(
                "owner-1", "runner@example.com", "clone-1", "request-1", 1,
                List.of("200", "300"));

        assertEquals(List.of("200", "300"), updated.bibNumbers());
        assertEquals(2, updated.revision());
        var captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(commercial).updatePendingBibsWithAudit(any(), any(Long.class), captor.capture());
        @SuppressWarnings("unchecked")
        List<MasterAuditEntry> audit = (List<MasterAuditEntry>) captor.getValue();
        assertEquals(2, audit.size());
        assertEquals("REQUEST_BIBS_UPDATED", audit.get(0).action());
        assertEquals("100", audit.get(0).bibNumber());
        assertEquals("300", audit.get(1).bibNumber());
    }

    private static MasterPackageRequestService service(
            EventsRepository events,
            MasterCommercialRepository commercial
    ) {
        return new MasterPackageRequestService(events, commercial, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static void stubEvents(EventsRepository events) {
        Event clone = new Event(
                "clone-1", "owner-1", NOW, "Race", "Race", "Bogota", NOW,
                NOW.plusSeconds(7200), null, true, true, List.of(), "123456",
                null, "master-1", 3L, false, null, null, null, null);
        Event master = new Event(
                "master-1", "admin-1", NOW, "Race", "Race", "Bogota", NOW,
                NOW.plusSeconds(7200), null, false, false, List.of(), "654321",
                Event.MasterEventType.RACE, null, 3L, true,
                Instant.parse("2026-06-01T00:00:00Z"), "Race package", "25000.125", "COP");
        when(events.findById("clone-1")).thenReturn(Optional.of(clone));
        when(events.findById("master-1")).thenReturn(Optional.of(master));
    }
}
