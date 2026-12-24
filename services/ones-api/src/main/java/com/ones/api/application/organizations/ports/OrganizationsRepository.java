package com.ones.api.application.organizations.ports;

import java.util.Optional;
import java.util.List;
import java.util.Map;

import com.ones.api.domain.professionalprofiles.Organization;

public interface OrganizationsRepository {
    Optional<Organization> findById(String organizationId);

    Map<String, Organization> findMany(List<String> organizationIds);

    Organization save(Organization organization, boolean createOnly);
}
