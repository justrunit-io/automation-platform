package com.enterprise.automation.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.util.StringUtils;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.authentication.logout.SimpleUrlLogoutSuccessHandler;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    private final SecurityProperties securityProperties;
    private final MappedOidcUserService mappedOidcUserService;
    private final WorkspaceEnsureFilter workspaceEnsureFilter;
    private final OidcRoleMapper oidcRoleMapper;
    private final ObjectProvider<ClientRegistrationRepository> clientRegistrationRepository;

    public SecurityConfig(SecurityProperties securityProperties,
                          MappedOidcUserService mappedOidcUserService,
                          WorkspaceEnsureFilter workspaceEnsureFilter,
                          OidcRoleMapper oidcRoleMapper,
                          ObjectProvider<ClientRegistrationRepository> clientRegistrationRepository) {
        this.securityProperties = securityProperties;
        this.mappedOidcUserService = mappedOidcUserService;
        this.workspaceEnsureFilter = workspaceEnsureFilter;
        this.oidcRoleMapper = oidcRoleMapper;
        this.clientRegistrationRepository = clientRegistrationRepository;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectProvider<JwtDecoder> jwtDecoders) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/css/**", "/js/**", "/login", "/error",
                                "/logout",
                                "/oauth2/**", "/login/oauth2/**",
                                "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**",
                                "/v3/api-docs", "/v3/api-docs/**", "/v3/api-docs.yaml")
                        .hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/agents/*/heartbeat").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/agents/**").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/**").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/**").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/**").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/v1/**").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/jobs/*/delete").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/jobs", "/workflows", "/schedules").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/jobs/*", "/workflows/*", "/schedules/*").hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/workspace").hasAnyRole("VIEWER", "OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/jobs/*/run", "/workflows/*/run",
                                "/workflows/executions/*/restart", "/agents/register", "/agents/*/delete",
                                "/executions/jobs/*/cancel", "/executions/jobs/*/requeue")
                        .hasAnyRole("OPERATOR", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/agent/**").hasAnyRole("OPERATOR", "ADMIN")
                        .anyRequest().hasAnyRole("VIEWER", "OPERATOR", "ADMIN")
                )
                .addFilterAfter(workspaceEnsureFilter, UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        // Browsers go to the login page. Agents and API clients get 401, not HTML.
                        .defaultAuthenticationEntryPointFor(
                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                                new OrRequestMatcher(
                                        new AntPathRequestMatcher("/api/**"),
                                        new AntPathRequestMatcher("/actuator/**")))
                        .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login"))
                        .accessDeniedHandler((request, response, denied) -> {
                            if (prefersHtml(request)) {
                                request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, HttpStatus.FORBIDDEN.value());
                                request.setAttribute(RequestDispatcher.ERROR_EXCEPTION, denied);
                                request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, request.getRequestURI());
                                request.getRequestDispatcher("/error").forward(request, response);
                                return;
                            }
                            response.sendError(HttpStatus.FORBIDDEN.value());
                        }))
                .logout(logout -> logout
                        // UI form is POST; allow GET so typing /logout in the browser also works
                        .logoutRequestMatcher(new OrRequestMatcher(
                                new AntPathRequestMatcher("/logout", "POST"),
                                new AntPathRequestMatcher("/logout", "GET")
                        ))
                        .logoutSuccessHandler(logoutSuccessHandler())
                        .clearAuthentication(true)
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID")
                        .permitAll()
                )
                // Private-network agents use HTTP Basic. Remote agents send a Bearer access token.
                .httpBasic(Customizer.withDefaults())
                // POST logout still needs CSRF from the form; GET logout has no body
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"));

        if (securityProperties.isLocalFormEnabled()) {
            http.formLogin(form -> form
                    .loginPage("/login")
                    .defaultSuccessUrl("/", true)
                    .permitAll());
        }

        if (securityProperties.isOidcEnabled()) {
            http.oauth2Login(oauth -> oauth
                    .loginPage("/login")
                    .defaultSuccessUrl("/", true)
                    .userInfoEndpoint(userInfo -> userInfo.oidcUserService(mappedOidcUserService))
            );
            JwtDecoder jwtDecoder = jwtDecoders.getIfAvailable();
            if (jwtDecoder != null) {
                http.oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt
                        .decoder(jwtDecoder)
                        .jwtAuthenticationConverter(jwtAuthenticationConverter())));
                // A bearer call must not open an HTTP session. Browser login still does.
                http.securityContext(context -> context
                        .securityContextRepository(new BearerSessionlessSecurityContextRepository()));
            }
        }

        return http.build();
    }

    private Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
        JwtAuthenticationConverter authorities = new JwtAuthenticationConverter();
        authorities.setJwtGrantedAuthoritiesConverter(jwt -> oidcRoleMapper.mapAuthorities(jwt.getClaims()));
        return jwt -> {
            AbstractAuthenticationToken mapped = authorities.convert(jwt);
            if (mapped == null) {
                throw new IllegalStateException("JWT produced no authentication");
            }
            String name = jwt.getClaimAsString("preferred_username");
            if (!StringUtils.hasText(name)) {
                name = jwt.getClaimAsString("azp");
            }
            if (!StringUtils.hasText(name)) {
                name = jwt.getSubject();
            }
            return new JwtAuthenticationToken(jwt, mapped.getAuthorities(), name);
        };
    }

    /**
     * OIDC users: app session clear + RP-initiated IdP logout (when end_session_endpoint is known).
     * Local users / failures: always redirect to /login?logout (never leave an empty response).
     */
    private LogoutSuccessHandler logoutSuccessHandler() {
        SimpleUrlLogoutSuccessHandler local = new SimpleUrlLogoutSuccessHandler();
        local.setDefaultTargetUrl("/login?logout");
        local.setAlwaysUseDefaultTargetUrl(true);

        ClientRegistrationRepository repo = clientRegistrationRepository.getIfAvailable();
        if (repo == null || !securityProperties.isOidcEnabled()) {
            return local;
        }

        return (request, response, authentication) -> {
            if (response.isCommitted()) {
                return;
            }
            try {
                if (authentication != null && authentication.getPrincipal() instanceof OidcUser oidcUser) {
                    String endSession = resolveEndSessionEndpoint(repo);
                    if (endSession != null && !endSession.isBlank()) {
                        String postLogout = buildAbsoluteUrl(request, "/login?logout");
                        String idToken = oidcUser.getIdToken() != null
                                ? oidcUser.getIdToken().getTokenValue() : null;
                        UriComponentsBuilder b = UriComponentsBuilder.fromUriString(endSession);
                        if (idToken != null && !idToken.isBlank()) {
                            b.queryParam("id_token_hint", idToken);
                        }
                        b.queryParam("post_logout_redirect_uri", postLogout);
                        b.queryParam("client_id", resolveClientId(repo));
                        // encode so post_logout_redirect_uri (? etc.) stays a single query value
                        String target = b.encode(StandardCharsets.UTF_8).build().toUriString();
                        log.debug("OIDC RP-initiated logout redirect to IdP end_session");
                        response.sendRedirect(target);
                        return;
                    }
                }
            } catch (Exception e) {
                log.warn("OIDC RP-initiated logout failed; falling back to local logout redirect: {}",
                        e.getMessage());
            }
            if (!response.isCommitted()) {
                local.onLogoutSuccess(request, response, authentication);
            }
        };
    }

    private static String resolveEndSessionEndpoint(ClientRegistrationRepository repo) {
        try {
            ClientRegistration reg = repo.findByRegistrationId("oidc");
            if (reg == null) {
                return null;
            }
            Object endpoint = reg.getProviderDetails().getConfigurationMetadata().get("end_session_endpoint");
            return endpoint != null ? endpoint.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String resolveClientId(ClientRegistrationRepository repo) {
        try {
            ClientRegistration reg = repo.findByRegistrationId("oidc");
            return reg != null ? reg.getClientId() : "justrunit-demo";
        } catch (Exception e) {
            return "justrunit-demo";
        }
    }

    private static boolean prefersHtml(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return accept != null && accept.contains(MediaType.TEXT_HTML_VALUE);
    }

    private static String buildAbsoluteUrl(jakarta.servlet.http.HttpServletRequest request, String pathAndQuery) {
        String base = request.getScheme() + "://" + request.getServerName()
                + (request.getServerPort() == 80 || request.getServerPort() == 443
                ? "" : ":" + request.getServerPort())
                + request.getContextPath();
        return base + pathAndQuery;
    }
}
