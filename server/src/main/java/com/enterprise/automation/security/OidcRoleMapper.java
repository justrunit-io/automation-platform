package com.enterprise.automation.security;

import com.enterprise.automation.domain.Role;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

@Component
public class OidcRoleMapper {

    private final SecurityProperties properties;

    public OidcRoleMapper(SecurityProperties properties) {
        this.properties = properties;
    }

    public Collection<GrantedAuthority> mapAuthorities(OidcUser user) {
        return mapAuthorities(user.getClaims());
    }

    public Collection<GrantedAuthority> mapAuthorities(Map<String, Object> claims) {
        Set<String> rawRoles = extractRawRoles(claims == null ? Map.of() : claims);
        Set<Role> mapped = new HashSet<>();
        Map<String, String> mapping = properties.getOidc().getRoleMapping();
        for (String raw : rawRoles) {
            String key = raw == null ? "" : raw.trim();
            String target = mapping.get(key);
            if (target == null) {
                target = mapping.get(key.toUpperCase(Locale.ROOT));
            }
            if (target != null) {
                try {
                    mapped.add(Role.valueOf(target.toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ignored) {
                    // skip unknown
                }
            }
        }
        if (mapped.isEmpty()) {
            try {
                mapped.add(Role.valueOf(properties.getOidc().getDefaultRole().toUpperCase(Locale.ROOT)));
            } catch (Exception e) {
                mapped.add(Role.VIEWER);
            }
        }
        // privilege ladder: ADMIN implies OPERATOR + VIEWER for hasAnyRole checks that list one role
        if (mapped.contains(Role.ADMIN)) {
            mapped.add(Role.OPERATOR);
            mapped.add(Role.VIEWER);
        } else if (mapped.contains(Role.OPERATOR)) {
            mapped.add(Role.VIEWER);
        }
        return mapped.stream()
                .map(Role::authority)
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toSet());
    }

    private Set<String> extractRawRoles(Map<String, Object> claims) {
        Set<String> raw = new LinkedHashSet<>();
        addValues(raw, claimValue(claims, properties.getOidc().getRolesClaim()));
        // groups is the claim Entra and the agent client emit, even when roles-claim is different
        addValues(raw, claims.get("groups"));
        return raw;
    }

    private static Object claimValue(Map<String, Object> claims, String claim) {
        if (claim == null || claim.isBlank()) {
            return null;
        }
        if (!claim.contains(".")) {
            return claims.get(claim);
        }
        Object cur = claims;
        for (String part : claim.split("\\.")) {
            if (!(cur instanceof Map<?, ?> map)) {
                return null;
            }
            cur = map.get(part);
        }
        return cur;
    }

    private static void addValues(Set<String> raw, Object value) {
        if (value instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null) {
                    raw.add(String.valueOf(item));
                }
            }
        } else if (value instanceof String text) {
            for (String part : text.split("[,\\s]+")) {
                if (!part.isBlank()) {
                    raw.add(part.trim());
                }
            }
        }
    }
}
