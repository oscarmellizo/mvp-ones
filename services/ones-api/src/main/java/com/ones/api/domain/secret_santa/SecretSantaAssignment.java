package com.ones.api.domain.secret_santa;

public record SecretSantaAssignment(
        String eventId,
        String drawId,
        String giverUserId,
        String recipientUserId
) {
}
