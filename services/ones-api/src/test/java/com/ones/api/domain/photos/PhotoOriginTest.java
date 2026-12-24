package com.ones.api.domain.photos;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PhotoOriginTest {

    @Test
    void explicitProfessionalOriginTakesPrecedenceOverDisplayName() {
        assertEquals(PhotoOrigin.PROFESSIONAL,
                PhotoOrigin.fromStoredValue("PROFESSIONAL", "Fotograf\u00EDa oficial"));
    }

    @Test
    void legacyOfficialOwnerNameRemainsCompatibleWhenOriginIsMissing() {
        assertEquals(PhotoOrigin.ONES_OFFICIAL,
                PhotoOrigin.fromStoredValue(null, "Fotograf\u00EDa oficial"));
    }
}
