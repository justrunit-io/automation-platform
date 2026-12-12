package com.enterprise.automation.engine.git;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * JSON payload for {@code JobType.GIT_RELEASE}.
 *
 * <pre>
 * {
 *   "provider": "GITHUB",
 *   "owner": "myorg",
 *   "repo": "my-batch",
 *   "tag": "v1.0.0",
 *   "latest": false,
 *   "assetName": "my-batch-linux-amd64",
 *   "assetPattern": ".*linux-amd64.*",
 *   "tokenEnv": "GITHUB_TOKEN",
 *   "sha256": "",
 *   "args": ["--mode", "nightly"],
 *   "executable": true
 * }
 * </pre>
 */
public record GitReleaseSpec(
        String provider,
        String owner,
        String repo,
        String tag,
        boolean latest,
        String assetName,
        String assetPattern,
        String tokenEnv,
        String sha256,
        List<String> args,
        boolean executable,
        String directAssetUrl
) {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static GitReleaseSpec parse(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            throw new IllegalArgumentException("GIT_RELEASE payload JSON is required");
        }
        try {
            JsonNode n = MAPPER.readTree(payloadJson);
            String provider = text(n, "provider", "GITHUB").toUpperCase(Locale.ROOT);
            List<String> args = new ArrayList<>();
            if (n.has("args") && n.get("args").isArray()) {
                n.get("args").forEach(a -> args.add(a.asText()));
            } else if (n.has("args") && n.get("args").isTextual()) {
                for (String p : n.get("args").asText().trim().split("\\s+")) {
                    if (!p.isBlank()) {
                        args.add(p);
                    }
                }
            }
            boolean latest = n.has("latest") && n.get("latest").asBoolean(false);
            return new GitReleaseSpec(
                    provider,
                    text(n, "owner", null),
                    text(n, "repo", null),
                    text(n, "tag", null),
                    latest,
                    text(n, "assetName", null),
                    text(n, "assetPattern", null),
                    text(n, "tokenEnv", "GITHUB_TOKEN"),
                    text(n, "sha256", null),
                    List.copyOf(args),
                    !n.has("executable") || n.get("executable").asBoolean(true),
                    text(n, "directAssetUrl", null)
            );
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid GIT_RELEASE JSON: " + ex.getMessage(), ex);
        }
    }

    public void validate() {
        if (directAssetUrl != null && !directAssetUrl.isBlank()) {
            if (!(directAssetUrl.startsWith("https://") || directAssetUrl.startsWith("http://"))) {
                throw new IllegalArgumentException("directAssetUrl must be http(s)");
            }
            return;
        }
        if (owner == null || owner.isBlank() || repo == null || repo.isBlank()) {
            throw new IllegalArgumentException("owner and repo are required (or directAssetUrl)");
        }
        if (!latest && (tag == null || tag.isBlank())) {
            throw new IllegalArgumentException("tag is required unless latest=true");
        }
        if ((assetName == null || assetName.isBlank())
                && (assetPattern == null || assetPattern.isBlank())) {
            throw new IllegalArgumentException("assetName or assetPattern is required");
        }
        if (!"GITHUB".equals(provider) && !"GITLAB".equals(provider)) {
            throw new IllegalArgumentException("provider must be GITHUB or GITLAB");
        }
    }

    public String cacheKey() {
        if (directAssetUrl != null && !directAssetUrl.isBlank()) {
            return "direct-" + Integer.toHexString(directAssetUrl.hashCode());
        }
        String ver = latest ? "latest" : tag;
        String asset = assetName != null && !assetName.isBlank() ? assetName : ("pat-" + assetPattern.hashCode());
        return provider + "_" + owner + "_" + repo + "_" + ver + "_" + asset;
    }

    private static String text(JsonNode n, String field, String defaultVal) {
        if (!n.has(field) || n.get(field).isNull()) {
            return defaultVal;
        }
        String v = n.get(field).asText();
        return v == null || v.isBlank() ? defaultVal : v.trim();
    }
}
