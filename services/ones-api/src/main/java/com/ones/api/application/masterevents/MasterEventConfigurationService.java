package com.ones.api.application.masterevents;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Currency;
import java.util.Locale;

import org.springframework.stereotype.Service;

import com.ones.api.application.events.ports.EventsRepository;
import com.ones.api.domain.events.Event;
import com.ones.api.domain.masterevents.MasterAuditEntry;

@Service
public class MasterEventConfigurationService {

    private static final int MAX_BIB_NUMBER = 999_999;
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
        return update("system", null, eventId, published, packageName, packagePrice, packageCurrency, 1, MAX_BIB_NUMBER);
    }

    public Event update(
            String eventId,
            boolean published,
            String packageName,
            String packagePrice,
            String packageCurrency,
            int bibNumberMin,
            int bibNumberMax
    ) {
        return update("system", null, eventId, published, packageName, packagePrice, packageCurrency,
                bibNumberMin, bibNumberMax);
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
        return update(actorId, actorEmail, eventId, published, packageName, packagePrice, packageCurrency,
                1, MAX_BIB_NUMBER);
    }

    public Event update(
            String actorId,
            String actorEmail,
            String eventId,
            boolean published,
            String packageName,
            String packagePrice,
            String packageCurrency,
            int bibNumberMin,
            int bibNumberMax
    ) {
        Event existing = eventsRepository.findById(eventId)
                .orElseThrow(() -> new MasterEventNotFoundException(eventId));
        if (existing.getMode() != Event.Mode.MASTER
                || existing.getMasterType() != Event.MasterEventType.RACE) {
            throw new MasterEventValidationException("Only a race Master Event can be configured");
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
            if (currencyCode.length() != 3
                    || !Currency.getInstance(currencyCode).getCurrencyCode().equals(currencyCode)) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalidCurrency) {
            throw new MasterEventValidationException("Currency must be an ISO 4217 code");
        }

        if (bibNumberMin < 1 || bibNumberMax > MAX_BIB_NUMBER || bibNumberMin > bibNumberMax) {
            throw new MasterEventValidationException(
                    "Bib number range must be ordered and between 1 and " + MAX_BIB_NUMBER);
        }

        long expectedRevision = existing.getMasterRevision() == null ? 0L : existing.getMasterRevision();
        Instant now = clock.instant();
        Event updated = existing.withMasterConfiguration(
                published,
                null,
                name,
                amount.stripTrailingZeros().toPlainString(),
                currencyCode,
                bibNumberMin,
                bibNumberMax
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
