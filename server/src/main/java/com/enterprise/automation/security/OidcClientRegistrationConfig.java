package com.enterprise.automation.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;

/**
 * OIDC client registration with optional split public/internal issuer URLs.
 * <p>
 * Browser redirects use the public issuer (e.g. {@code http://localhost:8082/realms/justrunit}).
 * Containers can discover metadata via an internal URL (e.g. {@code http://keycloak:8080/realms/justrunit})
 * while still validating tokens against the public issuer advertised by Keycloak hostname settings.
 */
@Configuration
public class OidcClientRegistrationConfig {

    private static final Logger log = LoggerFactory.getLogger(OidcClientRegistrationConfig.class);
    private static final String OIDC_ENABLED =
            "('${automation.security.mode:local}' == 'oidc' || '${automation.security.mode:local}' == 'hybrid') "
                    + "&& T(org.springframework.util.StringUtils).hasText('${automation.security.oidc.issuer-uri:}')";

    @Bean
    @ConditionalOnExpression(OIDC_ENABLED)
    ClientRegistrationRepository oidcClientRegistrationRepository(SecurityProperties props) {
        if (!props.getOidc().isConfigured()) {
            throw new IllegalStateException(
                    "OIDC requires automation.security.oidc.issuer-uri and client-id");
        }
        ClientRegistration registration = buildRegistration(props.getOidc());
        return new InMemoryClientRegistrationRepository(registration);
    }

    private ClientRegistration buildRegistration(SecurityProperties.Oidc oidc) {
        String publicIssuer = trimTrailingSlash(oidc.getIssuerUri());
        String discoverFrom = StringUtils.hasText(oidc.getIssuerUriInternal())
                ? trimTrailingSlash(oidc.getIssuerUriInternal())
                : publicIssuer;

        Map<String, Object> metadata = fetchOidcMetadata(discoverFrom);
        String metadataIssuer = stringVal(metadata.get("issuer"));
        // Prefer configured public issuer; fall back to IdP-advertised issuer
        String issuer = publicIssuer;
        if (StringUtils.hasText(metadataIssuer)
                && !metadataIssuer.replaceAll("/$", "").equals(publicIssuer)
                && !StringUtils.hasText(oidc.getIssuerUriInternal())) {
            // No internal override — trust metadata issuer
            issuer = trimTrailingSlash(metadataIssuer);
        }

        String authorizationUri = stringVal(metadata.get("authorization_endpoint"));
        String tokenUri = stringVal(metadata.get("token_endpoint"));
        String jwkSetUri = stringVal(metadata.get("jwks_uri"));
        String userInfoUri = stringVal(metadata.get("userinfo_endpoint"));
        String endSessionUri = stringVal(metadata.get("end_session_endpoint"));

        // Server-side endpoints must be reachable from the app container.
        // Keycloak often advertises localhost/127.0.0.1; rewrite those to the internal discover base.
        if (StringUtils.hasText(oidc.getIssuerUriInternal())) {
            tokenUri = forceInternalEndpoint(tokenUri, discoverFrom, "token");
            jwkSetUri = forceInternalEndpoint(jwkSetUri, discoverFrom, "certs");
            userInfoUri = forceInternalEndpoint(userInfoUri, discoverFrom, "userinfo");
            // Browser redirect must stay on the public host
            if (!StringUtils.hasText(authorizationUri)
                    || authorizationUri.contains("://keycloak")
                    || authorizationUri.contains("127.0.0.1")) {
                authorizationUri = publicIssuer + "/protocol/openid-connect/auth";
            }
            // RP-initiated logout is a browser redirect — always use public host
            endSessionUri = publicIssuer + "/protocol/openid-connect/logout";
        } else if (!StringUtils.hasText(endSessionUri)) {
            endSessionUri = issuer + "/protocol/openid-connect/logout";
        }

        if (!StringUtils.hasText(authorizationUri) || !StringUtils.hasText(tokenUri) || !StringUtils.hasText(jwkSetUri)) {
            throw new IllegalStateException(
                    "OIDC metadata incomplete from " + discoverFrom + " — missing auth/token/jwks endpoints");
        }

        log.info("OIDC client registration: issuer={} discoverFrom={} authorizationUri={} endSessionUri={}",
                issuer, discoverFrom, authorizationUri, endSessionUri);

        Map<String, Object> providerMeta = new HashMap<>();
        if (StringUtils.hasText(endSessionUri)) {
            // Required for Spring Security OidcClientInitiatedLogoutSuccessHandler
            providerMeta.put("end_session_endpoint", endSessionUri);
        }

        ClientRegistration.Builder builder = ClientRegistration.withRegistrationId("oidc")
                .clientId(oidc.getClientId())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope(oidc.getScopes().toArray(String[]::new))
                .authorizationUri(authorizationUri)
                .tokenUri(tokenUri)
                .jwkSetUri(jwkSetUri)
                .issuerUri(issuer)
                .userNameAttributeName("preferred_username")
                .clientName("Enterprise SSO")
                .providerConfigurationMetadata(providerMeta);
        if (StringUtils.hasText(userInfoUri)) {
            builder.userInfoUri(userInfoUri);
        }
        if (StringUtils.hasText(oidc.getClientSecret())) {
            builder.clientSecret(oidc.getClientSecret());
        }
        return builder.build();
    }

    /**
     * Validates remote-agent access tokens. Discovery may use the Docker-internal issuer.
     * The {@code iss} claim stays the public issuer advertised by the IdP.
     */
    @Bean
    @ConditionalOnExpression(OIDC_ENABLED)
    JwtDecoder agentJwtDecoder(SecurityProperties props) {
        SecurityProperties.Oidc oidc = props.getOidc();
        String publicIssuer = trimTrailingSlash(oidc.getIssuerUri());
        String discoverFrom = StringUtils.hasText(oidc.getIssuerUriInternal())
                ? trimTrailingSlash(oidc.getIssuerUriInternal())
                : publicIssuer;
        Map<String, Object> metadata = fetchOidcMetadata(discoverFrom);
        String jwkSetUri = stringVal(metadata.get("jwks_uri"));
        if (StringUtils.hasText(oidc.getIssuerUriInternal())) {
            jwkSetUri = forceInternalEndpoint(jwkSetUri, discoverFrom, "certs");
        }
        if (!StringUtils.hasText(jwkSetUri)) {
            throw new IllegalStateException("OIDC metadata incomplete from " + discoverFrom + " — missing jwks");
        }
        log.info("Agent JWT decoder: issuer={} jwks={}", publicIssuer, jwkSetUri);
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(publicIssuer));
        return decoder;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetchOidcMetadata(String issuerBase) {
        String url = issuerBase + "/.well-known/openid-configuration";
        RestTemplate rest = new RestTemplate();
        Exception last = null;
        for (int attempt = 1; attempt <= 12; attempt++) {
            try {
                ResponseEntity<Map<String, Object>> resp = rest.exchange(
                        RequestEntity.get(URI.create(url)).build(),
                        new ParameterizedTypeReference<>() {});
                if (resp.getBody() != null) {
                    return resp.getBody();
                }
            } catch (Exception e) {
                last = e;
                log.warn("OIDC metadata attempt {}/12 failed for {}: {}", attempt, url, e.getMessage());
                try {
                    Thread.sleep(Math.min(2000L * attempt, 8000L));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw new IllegalStateException("Unable to load OIDC metadata from " + url, last);
    }

    /**
     * Map any advertised host to the internal issuer base path for server-side calls.
     */
    private static String forceInternalEndpoint(String endpoint, String internalIssuerBase, String oidcSuffix) {
        if (!StringUtils.hasText(internalIssuerBase)) {
            return endpoint;
        }
        String fallback = internalIssuerBase + "/protocol/openid-connect/" + oidcSuffix;
        if (!StringUtils.hasText(endpoint)) {
            return fallback;
        }
        try {
            URI ep = URI.create(endpoint);
            URI to = URI.create(internalIssuerBase);
            return new URI(
                    to.getScheme(),
                    to.getAuthority(),
                    ep.getPath(),
                    ep.getQuery(),
                    ep.getFragment()
            ).toString();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static String trimTrailingSlash(String s) {
        if (s == null) {
            return "";
        }
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String stringVal(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
