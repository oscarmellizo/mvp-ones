package com.ones.api.domain.professionalprofiles;

import java.time.Instant;

public record Organization(
        String organizationId,
        String ownerUserId,
        String displayName,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
}
