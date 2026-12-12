package com.enterprise.automation.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityPropertiesLocalFormTest {

    @Test
    void oidcMode_disablesLocalPasswordForm() {
        SecurityProperties properties = new SecurityProperties();
        properties.setMode("oidc");

        assertThat(properties.isLocalFormEnabled()).isFalse();
    }

    @Test
    void localAndHybridModes_keepLocalPasswordForm() {
        SecurityProperties properties = new SecurityProperties();

        properties.setMode("local");
        assertThat(properties.isLocalFormEnabled()).isTrue();

        properties.setMode("hybrid");
        assertThat(properties.isLocalFormEnabled()).isTrue();

        properties.setMode("OIDC");
        assertThat(properties.isLocalFormEnabled()).isFalse();
    }
}
