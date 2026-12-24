package com.ones.api.domain.professionalprofiles;

import java.time.Instant;

public record EventProfessionalAssociation(
        String eventId,
        String associationKey,
        String ownerType,
        String ownerId,
        ProfessionalRole role,
        String assignedBy,
        String notifiedUserId,
        Instant assignedAt
) {
}
