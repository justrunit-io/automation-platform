package com.enterprise.automation.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;

class BearerSessionlessSecurityContextRepositoryTest {

    private final BearerSessionlessSecurityContextRepository repository =
            new BearerSessionlessSecurityContextRepository();

    @Test
    void bearerRequestDoesNotCreateASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer access-token");
        SecurityContext context = authenticated();

        repository.saveContext(context, request, new MockHttpServletResponse());

        assertThat(request.getSession(false)).isNull();
    }

    @Test
    void browserRequestKeepsASession() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        SecurityContext context = authenticated();

        repository.saveContext(context, request, new MockHttpServletResponse());

        assertThat(request.getSession(false)).isNotNull();
    }

    private static SecurityContext authenticated() {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken("operator", "n/a", java.util.List.of()));
        return context;
    }
}
