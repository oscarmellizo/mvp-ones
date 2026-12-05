package com.ones.api.application.masterevents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.masterevents.ports.MasterDetectionRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterBibDetection;

class MasterBibDetectionServiceTest {
    private static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    @Test
    void manualReviewNormalizesBibAndAuditsThePhoto() {
        EventsRepository events = mock(EventsRepository.class);
        MasterDetectionRepository detections = mock(MasterDetectionRepository.class);
        when(events.findById("master-1")).thenReturn(Optional.of(master()));
        var current = new MasterBibDetection(
                "detection-1", "master-1", "photo-1", "12B", "I2B",
                82.5, MasterBibDetection.REVIEW_REQUIRED, NOW, 1);
        when(detections.find("detection-1")).thenReturn(Optional.of(current));
        when(detections.review(any(), any(), any())).thenReturn(true);

        var result = new MasterBibDetectionService(
                events, detections, Clock.fixed(NOW, ZoneOffset.UTC)).review(
                        "admin-1", "admin@example.com", "master-1", "detection-1",
                        1, "12-B", MasterBibDetection.MATCHABLE);

        assertEquals("12B", result.bibNumber());
        assertEquals(2, result.revision());
        var captor = org.mockito.ArgumentCaptor.forClass(
                com.ones.api.domain.masterevents.MasterAuditEntry.class);
        verify(detections).review(any(), any(), captor.capture());
        assertEquals("BIB_DETECTION_APPROVED", captor.getValue().action());
        assertEquals("photo-1", captor.getValue().photoId());
    }

    @Test
    void rejectsStaleRevisionWithoutWritingReview() {
        EventsRepository events = mock(EventsRepository.class);
        MasterDetectionRepository detections = mock(MasterDetectionRepository.class);
        when(events.findById("master-1")).thenReturn(Optional.of(master()));
        when(detections.find("detection-1")).thenReturn(Optional.of(new MasterBibDetection(
                "detection-1", "master-1", "photo-1", "123", "123",
                99, MasterBibDetection.REVIEW_REQUIRED, NOW, 2)));

        assertThrows(MasterEventConflictException.class, () ->
                new MasterBibDetectionService(events, detections, Clock.systemUTC()).review(
                        "admin-1", null, "master-1", "detection-1",
                        1, "123", MasterBibDetection.MATCHABLE));
    }

    @Test
    void rejectsReviewForDifferentMaster() {
        EventsRepository events = mock(EventsRepository.class);
        MasterDetectionRepository detections = mock(MasterDetectionRepository.class);
        when(events.findById("master-1")).thenReturn(Optional.of(master()));
        when(detections.find("detection-1")).thenReturn(Optional.of(new MasterBibDetection(
                "detection-1", "master-2", "photo-1", "123", "123",
                99, MasterBibDetection.REVIEW_REQUIRED, NOW, 1)));

        assertThrows(MasterEventNotFoundException.class, () ->
                new MasterBibDetectionService(events, detections, Clock.systemUTC()).review(
                        "admin-1", null, "master-1", "detection-1",
                        1, "123", MasterBibDetection.MATCHABLE));
    }

    private static Event master() {
        return new Event(
                "master-1", "admin-1", NOW, "Race", "Race", "Bogota", NOW,
                NOW.plusSeconds(7200), null, false, false, List.of(), "123456",
                Event.MasterEventType.RACE, null, 1L, true,
                NOW.plusSeconds(86400), "Package", "100", "COP");
    }
}
