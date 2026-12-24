package com.ones.api.domain.professionalprofiles;

import java.time.Instant;

public record OrganizationMembership(
        String organizationId,
        String userId,
        String email,
        Instant createdAt
) {
}
