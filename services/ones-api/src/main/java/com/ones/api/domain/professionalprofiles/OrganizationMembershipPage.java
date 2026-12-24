package com.ones.api.domain.professionalprofiles;

import java.util.List;

public record OrganizationMembershipPage(List<OrganizationMembership> items, String nextToken) {
    public OrganizationMembershipPage {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
