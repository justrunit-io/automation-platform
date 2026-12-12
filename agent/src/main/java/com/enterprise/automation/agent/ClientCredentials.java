package com.enterprise.automation.agent;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * OAuth client-credentials access token for a remote agent.
 * The secret is sent only to the token URL and is never logged.
 */
final class ClientCredentials {

    private final HttpClient http;
    private final URI tokenUri;
    private final String clientId;
    private final String clientSecret;
    private final TokenCache cache = new TokenCache();

    ClientCredentials(HttpClient http, URI tokenUri, String clientId, String clientSecret) {
        this.http = http;
        this.tokenUri = tokenUri;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    String authorizationHeader() throws IOException, InterruptedException {
        return cache.header(System.currentTimeMillis(), this::fetch);
    }

    private Token fetch() throws IOException, InterruptedException {
        String form = "grant_type=client_credentials"
                + "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(tokenUri)
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            throw new IOException("Token request failed HTTP " + res.statusCode());
        }
        return parse(res.body());
    }

    static Token parse(String json) {
        String access = stringField(json, "access_token");
        if (access.isBlank()) {
            throw new IllegalArgumentException("token response missing access_token");
        }
        long expires = longField(json, "expires_in");
        if (expires <= 0) {
            expires = 60;
        }
        return new Token(access, expires);
    }

    /**
     * Remote agents must not send a client secret or access token over cleartext.
     * Localhost is allowed for a lab IdP. {@code allowInsecure} is the escape hatch.
     */
    static void requireHttps(String url, String what, boolean allowInsecure) {
        if (allowInsecure) {
            return;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(what + " is not a valid URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ("https".equals(scheme)) {
            return;
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if ("http".equals(scheme) && ("localhost".equals(host) || "127.0.0.1".equals(host))) {
            return;
        }
        throw new IllegalArgumentException(what + " must use https");
    }

    record Token(String accessToken, long expiresInSeconds) {}

    @FunctionalInterface
    interface TokenSource {
        Token fetch() throws IOException, InterruptedException;
    }

    static final class TokenCache {
        private String accessToken;
        private long refreshAtMs;

        String header(long nowMs, TokenSource source) throws IOException, InterruptedException {
            if (accessToken == null || nowMs >= refreshAtMs) {
                Token token = source.fetch();
                accessToken = token.accessToken();
                refreshAtMs = refreshAt(nowMs, token.expiresInSeconds());
            }
            return "Bearer " + accessToken;
        }

        static long refreshAt(long nowMs, long expiresInSeconds) {
            long ttlMs = Math.max(1, expiresInSeconds) * 1000L;
            long skew = Math.min(30_000L, ttlMs / 2);
            return nowMs + Math.max(1_000L, ttlMs - skew);
        }
    }

    private static String stringField(String json, String field) {
        if (json == null) {
            return "";
        }
        String key = "\"" + field + "\"";
        int i = json.indexOf(key);
        if (i < 0) {
            return "";
        }
        int colon = json.indexOf(':', i);
        int startQuote = json.indexOf('"', colon + 1);
        if (startQuote < 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int end = startQuote + 1;
        while (end < json.length()) {
            char c = json.charAt(end);
            if (c == '\\' && end + 1 < json.length()) {
                sb.append(json.charAt(end + 1));
                end += 2;
                continue;
            }
            if (c == '"') {
                break;
            }
            sb.append(c);
            end++;
        }
        return sb.toString();
    }

    private static long longField(String json, String field) {
        if (json == null) {
            return 0;
        }
        String key = "\"" + field + "\"";
        int i = json.indexOf(key);
        if (i < 0) {
            return 0;
        }
        int colon = json.indexOf(':', i);
        int j = colon + 1;
        while (j < json.length() && Character.isWhitespace(json.charAt(j))) {
            j++;
        }
        int k = j;
        while (k < json.length() && Character.isDigit(json.charAt(k))) {
            k++;
        }
        if (k == j) {
            return 0;
        }
        return Long.parseLong(json.substring(j, k));
    }
}
