package com.ones.api.domain.photos;

import java.util.Locale;

public enum PhotoOrigin {
    STANDARD,
    PROFESSIONAL,
    ONES_OFFICIAL;

    public static PhotoOrigin fromStoredValue(String value, String ownerName) {
        if (value != null && !value.isBlank()) {
            try {
                return PhotoOrigin.valueOf(value.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return STANDARD;
            }
        }
        return ownerName != null && ownerName.trim().equalsIgnoreCase("Fotograf\u00EDa oficial")
                ? ONES_OFFICIAL
                : STANDARD;
    }
}
