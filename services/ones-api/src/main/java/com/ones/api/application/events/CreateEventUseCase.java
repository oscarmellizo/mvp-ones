package com.ones.api.application.events;

import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.ones.api.application.complements.EventComplementsService;
import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.application.invitations.ports.InvitationsRepository;
import com.ones.api.application.invitations.email.InvitationEmailService;
import com.ones.api.application.users.ports.UsersRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.invitations.Invitation;
import com.ones.api.domain.users.User;

public class CreateEventUseCase {

    private static final Logger log = LoggerFactory.getLogger(CreateEventUseCase.class);

    private final EventsRepository repository;
    private final InvitationsRepository invitationsRepository;
    private final UsersRepository usersRepository;
    private final Clock clock;
    private final EventCoversService coversService;
    private final InvitationEmailService invitationEmailService;
    private final EventQrService eventQrService;
    private final EventComplementsService eventComplementsService;

    public CreateEventUseCase(
            EventsRepository repository,
            InvitationsRepository invitationsRepository,
            UsersRepository usersRepository,
            Clock clock,
            EventCoversService coversService,
            InvitationEmailService invitationEmailService,
            EventQrService eventQrService,
            EventComplementsService eventComplementsService
    ) {
        this.repository = repository;
        this.invitationsRepository = invitationsRepository;
        this.usersRepository = usersRepository;
        this.clock = clock;
        this.coversService = coversService;
        this.invitationEmailService = invitationEmailService;
        this.eventQrService = eventQrService;
        this.eventComplementsService = eventComplementsService;
    }

    public Event execute(
            String ownerId,
            String title,
            String objective,
            String location,
            Instant startAt,
            Instant endAt,
            String coverReservationId,
            List<String> inviteeEmails,
            boolean allowGuestInvites,
            List<String> frameIds,
            boolean includeTournament,
            boolean includeSecretSanta
    ) {
        return execute(
                ownerId, title, objective, location, startAt, endAt, coverReservationId,
                inviteeEmails, allowGuestInvites, frameIds, includeTournament, includeSecretSanta, null
        );
    }

    public Event execute(
            String ownerId,
            String title,
            String objective,
            String location,
            Instant startAt,
            Instant endAt,
            String coverReservationId,
            List<String> inviteeEmails,
            boolean allowGuestInvites,
            List<String> frameIds,
            boolean includeTournament,
            boolean includeSecretSanta,
            Event.MasterEventType masterType
    ) {
        if (masterType != null && ((inviteeEmails != null && !inviteeEmails.isEmpty())
                || includeTournament || includeSecretSanta)) {
            throw new IllegalArgumentException("Master Events cannot use event invites or complements");
        }
        String eventId = UUID.randomUUID().toString();
        Instant createdAt = Instant.now(clock);

        String eventCode = masterType == null ? generateUniqueEventCode() : null;

        String coverKey = null;
        if (coverReservationId != null && !coverReservationId.isBlank()) {
            if (coversService == null) {
                throw new IllegalStateException("EventCoversService is not configured");
            }
            coverKey = coversService.consumeReservationAndCopyToEvent(ownerId, coverReservationId.trim(), eventId);
        }

        Event event = new Event(
                eventId, ownerId, createdAt, title, objective, location, startAt, endAt,
                coverKey, masterType == null && allowGuestInvites,
                masterType == null, frameIds, eventCode,
                masterType, null, masterType == null ? null : 1L
        );
        Event saved = repository.save(event);

        if (includeTournament) {
            if (eventComplementsService == null) {
                throw new IllegalStateException("EventComplementsService is not configured");
            }
            eventComplementsService.setEnabled(eventId, ownerId, "tournament", true);
            log.info("Automatically initialized tournament for eventId={} ownerId={}", eventId, ownerId);
        }
        if (includeSecretSanta) {
            if (eventComplementsService == null) {
                throw new IllegalStateException("EventComplementsService is not configured");
            }
            eventComplementsService.setEnabled(eventId, ownerId, "secret-santa", true);
        }

        if (inviteeEmails != null && !inviteeEmails.isEmpty()) {
            for (String rawEmail : inviteeEmails) {
                if (rawEmail == null) continue;
                String email = rawEmail.trim().toLowerCase();
                if (email.isEmpty()) continue;

                log.info("Creating invitation eventId={}, ownerId={}, inviteeEmail={}", eventId, ownerId, email);

                ensureStubUser(email, createdAt);

                Invitation inv = new Invitation(
                        eventId,
                        email,
                        null,
                        ownerId,
                        Invitation.Status.invited,
                        createdAt,
                        createdAt,
                        title,
                        location,
                        startAt,
                        endAt
                );
                invitationsRepository.upsert(inv);
                if (invitationEmailService != null) {
                    invitationEmailService.sendInvitation(inv);
                }
            }
        }

        try {
            if (eventQrService != null && saved.getEventCode() != null && !saved.getEventCode().isBlank()) {
                eventQrService.generateAndUpload(saved);
            }
        } catch (Exception e) {
            log.warn("QR generation failed for eventId={}", eventId, e);
        }

        return saved;
    }

    private String generateUniqueEventCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            int n = ThreadLocalRandom.current().nextInt(100_000, 1_000_000);
            String code = String.format("%06d", n);
            if (repository.findByEventCode(code).isEmpty()) {
                return code;
            }
        }
        throw new IllegalStateException("Unable to generate unique event code after several attempts");
    }

    private void ensureStubUser(String email, Instant now) {
        if (usersRepository == null) return;
        if (usersRepository.findByEmail(email).isPresent()) {
            return;
        }
        String userId = UUID.randomUUID().toString();
        User stub = new User(
                userId,
                email,
                null,
                null,
                null,
                null,
                null,
                "stub",
                null, // languagePreference
                false, // termsAccepted
                now,
                now
        );
        usersRepository.upsert(stub);
    }
}
