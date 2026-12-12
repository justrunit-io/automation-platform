package com.enterprise.automation.security;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class OidcRoleMapperTest {

    private final OidcRoleMapper mapper = new OidcRoleMapper(new SecurityProperties());

    @Test
    void stringGroupClaimMakesAnOperator() {
        Set<String> roles = names(mapper.mapAuthorities(Map.of("groups", "automation-operators")));

        assertThat(roles).contains("ROLE_OPERATOR", "ROLE_VIEWER");
        assertThat(roles).doesNotContain("ROLE_ADMIN");
    }

    @Test
    void groupListMakesAnOperator() {
        Set<String> roles = names(mapper.mapAuthorities(Map.of("groups", List.of("automation-operators"))));

        assertThat(roles).contains("ROLE_OPERATOR");
    }

    @Test
    void adminGroupIncludesOperatorAndViewer() {
        Set<String> roles = names(mapper.mapAuthorities(Map.of("groups", "automation-admins")));

        assertThat(roles).contains("ROLE_ADMIN", "ROLE_OPERATOR", "ROLE_VIEWER");
    }

    @Test
    void missingClaimStaysAViewer() {
        Set<String> roles = names(mapper.mapAuthorities(Map.of()));

        assertThat(roles).containsExactly("ROLE_VIEWER");
    }

    private static Set<String> names(java.util.Collection<org.springframework.security.core.GrantedAuthority> authorities) {
        return authorities.stream().map(org.springframework.security.core.GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }
}
