package com.ones.api.application.professionalprofiles;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.ones.api.application.events.EventForbiddenException;
import com.ones.api.application.organizations.ports.OrganizationsRepository;
import com.ones.api.domain.professionalprofiles.ProfessionalRole;

import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;

@Service
public class ProfessionalAssetsService {
    private static final long MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final Duration URL_TTL = Duration.ofMinutes(15);
    private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    private final S3Presigner presigner;
    private final OrganizationsRepository organizations;
    private final Clock clock;
    private final String bucket;

    public ProfessionalAssetsService(
            S3Presigner presigner,
            OrganizationsRepository organizations,
            Clock clock,
            @Value("${ones.s3.professional-assets.bucket:}") String bucket
    ) {
        this.presigner = presigner;
        this.organizations = organizations;
        this.clock = clock;
        this.bucket = bucket;
    }

    public PresignedProfileImage presignUpload(
            String requesterUserId,
            String ownerType,
            String ownerId,
            ProfessionalRole role,
            String filename,
            String contentType,
            long sizeBytes
    ) {
        String normalizedType = normalizeOwnerType(ownerType);
        requireOwner(requesterUserId, normalizedType, ownerId);
        String mime = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(mime) || sizeBytes <= 0 || sizeBytes > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("Profile images must be JPEG, PNG or WebP and no larger than 5 MB");
        }
        String extension = extensionFor(filename, mime);
        String key = key(normalizedType, ownerId, role) + UUID.randomUUID() + extension;
        Instant expiresAt = Instant.now(clock).plus(URL_TTL);
        PresignedPutObjectRequest signed = presigner.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(URL_TTL)
                .putObjectRequest(PutObjectRequest.builder()
                        .bucket(requireBucket())
                        .key(key)
                        .contentType(mime)
                        .contentLength(sizeBytes)
                        .build())
                .build());
        return new PresignedProfileImage(key, signed.url().toString(), expiresAt);
    }

    public String presignView(String imageKey) {
        if (imageKey == null || !imageKey.startsWith("profiles/") || imageKey.contains("..")) {
            throw new IllegalArgumentException("Invalid professional profile image key");
        }
        PresignedGetObjectRequest signed = presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(URL_TTL)
                .getObjectRequest(GetObjectRequest.builder().bucket(requireBucket()).key(imageKey).build())
                .build());
        return signed.url().toString();
    }

    public void validateProfileKeys(String ownerType, String ownerId, ProfessionalRole role, java.util.List<String> keys) {
        String expectedPrefix = key(normalizeOwnerType(ownerType), ownerId, role);
        for (String imageKey : keys) {
            if (!imageKey.startsWith(expectedPrefix) || imageKey.contains("..") || imageKey.contains("?")) {
                throw new IllegalArgumentException("Profile image key does not belong to this profile");
            }
        }
    }

    private void requireOwner(String userId, String ownerType, String ownerId) {
        if ("USER".equals(ownerType)) {
            if (!userId.equals(ownerId)) throw new EventForbiddenException("Personal profile belongs to another user");
            return;
        }
        var organization = organizations.findById(ownerId)
                .orElseThrow(() -> new IllegalArgumentException("Organization not found"));
        if (!organization.active() || !organization.ownerUserId().equals(userId)) {
            throw new EventForbiddenException("Only the organization owner can manage profile images");
        }
    }

    private String requireBucket() {
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("Professional profile asset bucket is not configured");
        }
        return bucket;
    }

    private static String key(String ownerType, String ownerId, ProfessionalRole role) {
        if (ownerId == null || ownerId.isBlank() || ownerId.contains("/") || ownerId.contains("..")) {
            throw new IllegalArgumentException("Invalid professional profile owner id");
        }
        return "profiles/" + ownerType + "/" + ownerId + "/" + role.name() + "/";
    }

    private static String normalizeOwnerType(String ownerType) {
        if (ownerType == null) throw new IllegalArgumentException("ownerType is required");
        return switch (ownerType.trim().toUpperCase(Locale.ROOT)) {
            case "USER" -> "USER";
            case "ORG", "ORGANIZATION", "COMPANY" -> "ORG";
            default -> throw new IllegalArgumentException("Unsupported profile owner type");
        };
    }

    private static String extensionFor(String filename, String mime) {
        String extension = filename == null ? "" : filename.trim().toLowerCase(Locale.ROOT);
        extension = extension.lastIndexOf('.') < 0 ? "" : extension.substring(extension.lastIndexOf('.'));
        String expected = switch (mime) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> throw new IllegalArgumentException("Unsupported profile image type");
        };
        if ("image/jpeg".equals(mime) && ".jpeg".equals(extension)) return extension;
        if (!expected.equals(extension)) throw new IllegalArgumentException("Filename extension does not match image type");
        return extension;
    }

    public record PresignedProfileImage(String imageKey, String uploadUrl, Instant expiresAt) {}
}
