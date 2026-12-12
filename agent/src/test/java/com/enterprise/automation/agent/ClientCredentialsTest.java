package com.enterprise.automation.agent;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientCredentialsTest {

    @Test
    void parseReadsTheAccessTokenAndLifetime() {
        ClientCredentials.Token token = ClientCredentials.parse(
                "{\"access_token\":\"abc.def\",\"expires_in\":120,\"token_type\":\"Bearer\"}");

        assertEquals("abc.def", token.accessToken());
        assertEquals(120, token.expiresInSeconds());
    }

    @Test
    void parseRejectsABodyWithoutAnAccessToken() {
        assertThrows(IllegalArgumentException.class,
                () -> ClientCredentials.parse("{\"error\":\"invalid_client\"}"));
    }

    @Test
    void tokenIsReusedUntilTheRefreshWindow() throws Exception {
        ClientCredentials.TokenCache cache = new ClientCredentials.TokenCache();
        int[] calls = {0};
        ClientCredentials.TokenSource source = () -> {
            calls[0]++;
            return new ClientCredentials.Token("tok-" + calls[0], 300);
        };

        assertEquals("Bearer tok-1", cache.header(1_000, source));
        assertEquals("Bearer tok-1", cache.header(1_000 + 10_000, source));
        long refreshAt = ClientCredentials.TokenCache.refreshAt(1_000, 300);
        assertEquals("Bearer tok-2", cache.header(refreshAt, source));
        assertEquals(2, calls[0]);
    }

    @Test
    void clientCredentialsRequireHttpsOffLocalhost() {
        ClientCredentials.requireHttps("https://demo.justrunit.io", "Server URL", false);
        ClientCredentials.requireHttps("http://127.0.0.1:8080", "Server URL", false);
        assertThrows(IllegalArgumentException.class,
                () -> ClientCredentials.requireHttps("http://demo.justrunit.io", "Server URL", false));
        ClientCredentials.requireHttps("http://demo.justrunit.io", "Server URL", true);
    }
}
