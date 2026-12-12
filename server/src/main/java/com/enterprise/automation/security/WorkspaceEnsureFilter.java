package com.enterprise.automation.security;

import com.enterprise.automation.service.WorkspaceService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Ensures personal workspace exists for any authenticated principal (local or OIDC).
 */
@Component
public class WorkspaceEnsureFilter extends OncePerRequestFilter {

    private final WorkspaceService workspaceService;

    public WorkspaceEnsureFilter(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth && !isHumanToken(jwtAuth)) {
            filterChain.doFilter(request, response);
            return;
        }
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            String name = auth.getName();
            if (name != null && !name.isBlank() && !"anonymousUser".equalsIgnoreCase(name)) {
                try {
                    workspaceService.ensurePersonalWorkspace(name);
                } catch (Exception ignored) {
                    // never block the request for workspace provisioning failure
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    /**
     * Client-credentials tokens are machines. Keycloak names them service-account-*.
     * Other IdPs omit preferred_username. Do not create a personal workspace for either.
     */
    private static boolean isHumanToken(JwtAuthenticationToken jwtAuth) {
        String username = jwtAuth.getToken().getClaimAsString("preferred_username");
        return username != null && !username.isBlank() && !username.startsWith("service-account-");
    }
}
