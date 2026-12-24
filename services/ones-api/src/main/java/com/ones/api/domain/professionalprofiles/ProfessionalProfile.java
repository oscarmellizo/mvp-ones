package com.ones.api.domain.professionalprofiles;

import java.time.Instant;
import java.util.List;

public record ProfessionalProfile(
        String ownerType,
        String ownerId,
        ProfessionalRole role,
        boolean active,
        String displayName,
        String description,
        String offerings,
        String website,
        List<String> phoneNumbers,
        List<String> socialLinks,
        List<String> imageKeys,
        Instant updatedAt,
        long version
) {
    public ProfessionalProfile {
        phoneNumbers = phoneNumbers == null ? List.of() : List.copyOf(phoneNumbers);
        socialLinks = socialLinks == null ? List.of() : List.copyOf(socialLinks);
        imageKeys = imageKeys == null ? List.of() : List.copyOf(imageKeys);
    }

    public String ownerKey() {
        return ownerType + "#" + ownerId;
    }
}
