package com.enterprise.automation.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "automation.security")
public class SecurityProperties {

    /**
     * local  — form login + HTTP Basic
     * hybrid — form login + OIDC button + HTTP Basic
     * oidc   — OIDC only. The local password form is not registered.
     *          HTTP Basic remains so agents can authenticate.
     */
    private String mode = "local";

    private final Local local = new Local();
    private final Oidc oidc = new Oidc();

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public boolean isOidcEnabled() {
        String m = mode == null ? "local" : mode.toLowerCase();
        return ("oidc".equals(m) || "hybrid".equals(m)) && oidc.isConfigured();
    }

    /**
     * Password form is available for local and hybrid.
     * oidc is SSO-only so a public host cannot be entered with a local password.
     */
    public boolean isLocalFormEnabled() {
        String m = mode == null ? "local" : mode.toLowerCase();
        return "local".equals(m) || "hybrid".equals(m);
    }

    public Local getLocal() {
        return local;
    }

    public Oidc getOidc() {
        return oidc;
    }

    public static class Local {
        private String bootstrapAdminUsername = "admin";
        private String bootstrapAdminPassword = "change-me";
        private String bootstrapOperatorUsername = "operator";
        private String bootstrapOperatorPassword = "operator";
        private String bootstrapViewerUsername = "viewer";
        private String bootstrapViewerPassword = "viewer";

        public String getBootstrapAdminUsername() { return bootstrapAdminUsername; }
        public void setBootstrapAdminUsername(String v) { this.bootstrapAdminUsername = v; }
        public String getBootstrapAdminPassword() { return bootstrapAdminPassword; }
        public void setBootstrapAdminPassword(String v) { this.bootstrapAdminPassword = v; }
        public String getBootstrapOperatorUsername() { return bootstrapOperatorUsername; }
        public void setBootstrapOperatorUsername(String v) { this.bootstrapOperatorUsername = v; }
        public String getBootstrapOperatorPassword() { return bootstrapOperatorPassword; }
        public void setBootstrapOperatorPassword(String v) { this.bootstrapOperatorPassword = v; }
        public String getBootstrapViewerUsername() { return bootstrapViewerUsername; }
        public void setBootstrapViewerUsername(String v) { this.bootstrapViewerUsername = v; }
        public String getBootstrapViewerPassword() { return bootstrapViewerPassword; }
        public void setBootstrapViewerPassword(String v) { this.bootstrapViewerPassword = v; }
    }

    public static class Oidc {
        private String issuerUri = "";
        /**
         * Optional Docker-internal discovery base (e.g. http://keycloak:8080/realms/justrunit).
         * Browser still uses {@link #issuerUri} for redirects; tokens must use public issuer hostname.
         */
        private String issuerUriInternal = "";
        private String clientId = "";
        private String clientSecret = "";
        /** Claim holding roles/groups (e.g. roles, groups, realm_access.roles) */
        private String rolesClaim = "roles";
        /** Default role when no mapped claim matches */
        private String defaultRole = "VIEWER";
        /**
         * Map IdP role/group names → platform roles (VIEWER, OPERATOR, ADMIN).
         * Example: automation-admins: ADMIN
         */
        private Map<String, String> roleMapping = defaultRoleMapping();
        private List<String> scopes = new ArrayList<>(List.of("openid", "profile", "email"));

        public boolean isConfigured() {
            return issuerUri != null && !issuerUri.isBlank()
                    && clientId != null && !clientId.isBlank();
        }

        private static Map<String, String> defaultRoleMapping() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("automation-admins", "ADMIN");
            m.put("automation-operators", "OPERATOR");
            m.put("automation-viewers", "VIEWER");
            m.put("ADMIN", "ADMIN");
            m.put("OPERATOR", "OPERATOR");
            m.put("VIEWER", "VIEWER");
            return m;
        }

        public String getIssuerUri() { return issuerUri; }
        public void setIssuerUri(String issuerUri) { this.issuerUri = issuerUri; }
        public String getIssuerUriInternal() { return issuerUriInternal; }
        public void setIssuerUriInternal(String issuerUriInternal) { this.issuerUriInternal = issuerUriInternal; }
        public String getClientId() { return clientId; }
        public void setClientId(String clientId) { this.clientId = clientId; }
        public String getClientSecret() { return clientSecret; }
        public void setClientSecret(String clientSecret) { this.clientSecret = clientSecret; }
        public String getRolesClaim() { return rolesClaim; }
        public void setRolesClaim(String rolesClaim) { this.rolesClaim = rolesClaim; }
        public String getDefaultRole() { return defaultRole; }
        public void setDefaultRole(String defaultRole) { this.defaultRole = defaultRole; }
        public Map<String, String> getRoleMapping() { return roleMapping; }
        public void setRoleMapping(Map<String, String> roleMapping) { this.roleMapping = roleMapping; }
        public List<String> getScopes() { return scopes; }
        public void setScopes(List<String> scopes) { this.scopes = scopes; }
    }
}
