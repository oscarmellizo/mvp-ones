package com.ones.api.application.organizations.ports;

import java.util.Optional;
import java.util.List;
import java.util.Set;

import com.ones.api.domain.professionalprofiles.OrganizationMembership;
import com.ones.api.domain.professionalprofiles.OrganizationMembershipPage;

public interface OrganizationMembershipsRepository {
    Optional<OrganizationMembership> find(String organizationId, String userId);

    Set<String> findMemberOrganizationIds(String userId, List<String> organizationIds);

    OrganizationMembership add(OrganizationMembership membership);

    void remove(String organizationId, String userId);

    OrganizationMembershipPage listByOrganization(String organizationId, int limit, String nextToken);

    OrganizationMembershipPage listByUser(String userId, int limit, String nextToken);
}
