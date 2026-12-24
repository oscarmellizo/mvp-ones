package com.ones.api.application.professionalprofiles.ports;

import java.util.List;
import java.util.Optional;

import com.ones.api.domain.professionalprofiles.ProfessionalProfile;
import com.ones.api.domain.professionalprofiles.ProfessionalRole;
import com.ones.api.domain.professionalprofiles.ProfessionalProfileKey;

public interface ProfessionalProfilesRepository {
    Optional<ProfessionalProfile> find(String ownerType, String ownerId, ProfessionalRole role);

    List<ProfessionalProfile> list(String ownerType, String ownerId);

    List<ProfessionalProfile> findMany(List<ProfessionalProfileKey> keys);

    ProfessionalProfile save(ProfessionalProfile profile, long expectedVersion);
}
