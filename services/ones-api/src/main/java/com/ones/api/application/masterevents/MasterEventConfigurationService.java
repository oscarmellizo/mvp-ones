package com.ones.api.application.masterevents;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.Locale;

import org.springframework.stereotype.Service;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;

@Service
public class MasterEventConfigurationService {

    private static final Duration COMMERCIAL_WINDOW = Duration.ofDays(30);
    private final EventsRepository eventsRepository;
    private final Clock clock;

    public MasterEventConfigurationService(EventsRepository eventsRepository, Clock clock) {
        this.eventsRepository = eventsRepository;
        this.clock = clock;
    }

    public Event update(
            String eventId,
            boolean published,
            String packageName,
            String packagePrice,
            String packageCurrency
    ) {
        return update("system", null, eventId, published, packageName, packagePrice, packageCurrency);
    }

    public Event update(
            String actorId,
            String actorEmail,
            String eventId,
            boolean published,
            String packageName,
            String packagePrice,
            String packageCurrency
    ) {
        Event existing = eventsRepository.findById(eventId)
                .orElseThrow(() -> new MasterEventNotFoundException(eventId));
        if (existing.getMode() != Event.Mode.MASTER) {
            throw new MasterEventValidationException("Only a Master Event can be published");
        }

        String name = packageName == null ? "" : packageName.trim();
        if (name.isEmpty() || name.length() > 120) {
            throw new MasterEventValidationException("Package name is required and must be at most 120 characters");
        }

        BigDecimal amount;
        try {
            amount = new BigDecimal(packagePrice);
        } catch (RuntimeException invalidAmount) {
            throw new MasterEventValidationException("Package price must be a decimal amount");
        }
        if (amount.signum() <= 0 || amount.precision() > 18 || amount.scale() > 4) {
            throw new MasterEventValidationException("Package price is outside the supported range");
        }

        String currencyCode = packageCurrency == null
                ? ""
                : packageCurrency.trim().toUpperCase(Locale.ROOT);
        try {
            if (currencyCode.length() != 3 || !Currency.getInstance(currencyCode).getCurrencyCode().equals(currencyCode)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalidCurrency) {
            throw new MasterEventValidationException("Currency must be an ISO 4217 code");
        }

        Instant closeAt = existing.getEndAt().plus(COMMERCIAL_WINDOW);
        if (published && !clock.instant().isBefore(closeAt)) {
            throw new MasterEventConflictException("The commercial window has closed");
        }

        long expectedRevision = existing.getMasterRevision() == null ? 0L : existing.getMasterRevision();
        Instant now = clock.instant();
        Event updated = existing.withMasterConfiguration(
                published,
                closeAt,
                name,
                amount.stripTrailingZeros().toPlainString(),
                currencyCode
        );
        MasterAuditEntry audit = new MasterAuditEntry(
                eventId + "#REV#" + updated.getMasterRevision() + "#CONFIG",
                eventId,
                null,
                null,
                actorId,
                actorEmail,
                "MASTER_EVENT",
                eventId,
                "MASTER_CONFIGURATION_UPDATED",
                Long.toString(expectedRevision),
                Long.toString(updated.getMasterRevision()),
                null,
                "SUCCESS",
                now);
        if (!eventsRepository.updateMasterConfiguration(updated, expectedRevision, audit)) {
            throw new MasterEventConflictException("Master Event changed concurrently; reload and retry");
        }
        return updated;
    }
}
