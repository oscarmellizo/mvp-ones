package com.ones.api.domain.professionalprofiles;

public record ProfessionalProfileKey(String ownerType, String ownerId, ProfessionalRole role) {
    public String ownerKey() {
        return ownerType + "#" + ownerId;
    }
}
