package com.ones.api.domain.secret_santa;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

public record SecretSantaGame(
        String eventId,
        String ownerId,
        Status status,
        BigDecimal minBudget,
        String currency,
        LocalDate deliveryDate,
        LocalTime deliveryTime,
        String deliveryTimeZone,
        String deliveryLocation,
        String selectionGeneration,
        int selectedCount,
        String currentDrawId,
        int drawVersion,
        String drawSeed,
        String lastErrorCode,
        long version,
        Instant updatedAt
) {
    public enum Status {
        OPEN,
        DRAWING,
        DRAWN,
        CANCELLED
    }

    public SecretSantaGame withConfiguration(
            BigDecimal nextMinBudget,
            String nextCurrency,
            LocalDate nextDeliveryDate,
            LocalTime nextDeliveryTime,
            String nextDeliveryTimeZone,
            String nextDeliveryLocation,
            Instant now
    ) {
        return new SecretSantaGame(
                eventId, ownerId, status, nextMinBudget, nextCurrency, nextDeliveryDate,
                nextDeliveryTime, nextDeliveryTimeZone, nextDeliveryLocation,
                selectionGeneration, selectedCount, currentDrawId, drawVersion, drawSeed,
                lastErrorCode, version + 1, now
        );
    }

    public SecretSantaGame withSelection(String generation, int count, Instant now) {
        return new SecretSantaGame(
                eventId, ownerId, status, minBudget, currency, deliveryDate, deliveryTime,
                deliveryTimeZone, deliveryLocation, generation, count, currentDrawId,
                drawVersion, drawSeed, null, version + 1, now
        );
    }

    public SecretSantaGame drawing(String drawId, String seed, Instant now) {
        return new SecretSantaGame(
                eventId, ownerId, Status.DRAWING, minBudget, currency, deliveryDate,
                deliveryTime, deliveryTimeZone, deliveryLocation, selectionGeneration,
                selectedCount, drawId, drawVersion + 1, seed, null, version + 1, now
        );
    }

    public SecretSantaGame drawn(Instant now) {
        return new SecretSantaGame(
                eventId, ownerId, Status.DRAWN, minBudget, currency, deliveryDate,
                deliveryTime, deliveryTimeZone, deliveryLocation, selectionGeneration,
                selectedCount, currentDrawId, drawVersion, null, null, version + 1, now
        );
    }

    public SecretSantaGame drawFailed(String errorCode, Instant now) {
        return new SecretSantaGame(
                eventId, ownerId, Status.OPEN, minBudget, currency, deliveryDate,
                deliveryTime, deliveryTimeZone, deliveryLocation, selectionGeneration,
                selectedCount, null, drawVersion, null, errorCode, version + 1, now
        );
    }

    public SecretSantaGame cancelled(Instant now) {
        return new SecretSantaGame(
                eventId, ownerId, Status.CANCELLED, minBudget, currency, deliveryDate,
                deliveryTime, deliveryTimeZone, deliveryLocation, selectionGeneration, selectedCount, currentDrawId,
                drawVersion, null, null, version + 1, now
        );
    }

    public SecretSantaGame reopened(Instant now) {
        return new SecretSantaGame(
                eventId, ownerId, Status.OPEN, minBudget, currency, deliveryDate,
                deliveryTime, deliveryTimeZone, deliveryLocation, null, 0, null,
                drawVersion, null, null, version + 1, now
        );
    }
}
