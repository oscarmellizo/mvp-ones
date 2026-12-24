package com.ones.api.domain.professionalprofiles;

public enum ProfessionalRole {
    PHOTOGRAPHER,
    ORGANIZER;

    public static ProfessionalRole fromPath(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("role is required");
        }
        return switch (value.trim().toLowerCase()) {
            case "photographer", "photography" -> PHOTOGRAPHER;
            case "organizer", "event-organizer" -> ORGANIZER;
            default -> throw new IllegalArgumentException("Unsupported professional role");
        };
    }
}
