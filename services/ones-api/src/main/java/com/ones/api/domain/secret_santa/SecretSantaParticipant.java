package com.ones.api.domain.secret_santa;

import java.time.Instant;

public record SecretSantaParticipant(
        String userId,
        String displayName,
        String email,
        String role,
        boolean hasEmail,
        Instant selectedAt
) {
}
