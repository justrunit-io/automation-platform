package com.enterprise.automation.agent;

import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pulls a GitHub/GitLab release asset (or direct URL) into a local cache and executes it.
 */
final class AgentGitReleaseRunner {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private AgentGitReleaseRunner() {}

    static AgentMain.ExecResult run(String payloadJson, int timeoutSeconds) {
        return run(payloadJson, timeoutSeconds, null);
    }

    static AgentMain.ExecResult run(String payloadJson, int timeoutSeconds,
                                   AgentMain.CancelCheck cancelCheck) {
        try {
            Spec spec = Spec.parse(payloadJson);
            Path cacheRoot = Path.of(System.getenv().getOrDefault(
                    "AUTOMATION_ARTIFACTS_CACHE_DIR", "./data/artifacts")).toAbsolutePath();
            Files.createDirectories(cacheRoot);
            Path dir = cacheRoot.resolve(sanitize(spec.cacheKey()));
            Files.createDirectories(dir);
            Path binary = dir.resolve(sanitize(spec.fileName()));
            if (!Files.isRegularFile(binary)) {
                String url = resolveDownloadUrl(spec);
                download(url, binary, spec.token());
                binary.toFile().setExecutable(true);
            }
            List<String> cmd = new ArrayList<>();
            cmd.add(binary.toAbsolutePath().toString());
            cmd.addAll(spec.args);
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            pb.directory(binary.getParent().toFile());
            Process p = pb.start();
            int timeout = Math.max(1, timeoutSeconds);
            long deadline = System.currentTimeMillis() + timeout * 1000L;
            boolean done = false;
            while (System.currentTimeMillis() < deadline) {
                if (cancelCheck != null && cancelCheck.isCancelled()) {
                    p.destroyForcibly();
                    return new AgentMain.ExecResult(false, null, "Cancelled by control plane");
                }
                done = p.waitFor(2, TimeUnit.SECONDS);
                if (done) {
                    break;
                }
            }
            String out;
            try (InputStream in = p.getInputStream()) {
                out = new String(in.readNBytes(48_000), StandardCharsets.UTF_8);
            }
            if (!done) {
                p.destroyForcibly();
                return new AgentMain.ExecResult(false, out, "Timed out after " + timeoutSeconds + "s");
            }
            if (p.exitValue() == 0) {
                return new AgentMain.ExecResult(true, "binary=" + binary + "\n" + out, null);
            }
            return new AgentMain.ExecResult(false, out, "exitCode=" + p.exitValue());
        } catch (Exception ex) {
            return new AgentMain.ExecResult(false, null, ex.getMessage());
        }
    }

    private static String resolveDownloadUrl(Spec spec) throws Exception {
        if (spec.directUrl != null && !spec.directUrl.isBlank()) {
            return spec.directUrl;
        }
        if ("GITLAB".equalsIgnoreCase(spec.provider)) {
            return resolveGitLab(spec);
        }
        return resolveGitHub(spec);
    }

    private static String resolveGitHub(Spec spec) throws Exception {
        String api = spec.latest
                ? "https://api.github.com/repos/" + spec.owner + "/" + spec.repo + "/releases/latest"
                : "https://api.github.com/repos/" + spec.owner + "/" + spec.repo + "/releases/tags/"
                + URLEncoder.encode(spec.tag, StandardCharsets.UTF_8);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(api))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "automation-agent");
        if (spec.token() != null) {
            b.header("Authorization", "Bearer " + spec.token());
        }
        HttpResponse<String> res = HTTP.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 300) {
            throw new IllegalStateException("GitHub API HTTP " + res.statusCode());
        }
        String body = res.body();
        // crude asset scan: "name":"X" ... "url":"https://api.github.com/repos/.../assets/ID"
        Pattern assetBlock = Pattern.compile(
                "\"name\"\\s*:\\s*\"([^\"]+)\"[\\s\\S]*?\"url\"\\s*:\\s*\"(https://api\\.github\\.com[^\"]+/assets/\\d+)\"");
        Matcher m = assetBlock.matcher(body);
        while (m.find()) {
            String name = m.group(1);
            String url = m.group(2);
            if (spec.matches(name)) {
                return url;
            }
        }
        // fallback browser_download_url
        Pattern browser = Pattern.compile(
                "\"name\"\\s*:\\s*\"([^\"]+)\"[\\s\\S]*?\"browser_download_url\"\\s*:\\s*\"(https://[^\"]+)\"");
        m = browser.matcher(body);
        while (m.find()) {
            if (spec.matches(m.group(1))) {
                return m.group(2);
            }
        }
        throw new IllegalStateException("No matching release asset for " + spec.assetName + " / " + spec.assetPattern);
    }

    private static String resolveGitLab(Spec spec) throws Exception {
        String project = URLEncoder.encode(spec.owner + "/" + spec.repo, StandardCharsets.UTF_8);
        String api = spec.latest
                ? "https://gitlab.com/api/v4/projects/" + project + "/releases/permalink/latest"
                : "https://gitlab.com/api/v4/projects/" + project + "/releases/"
                + URLEncoder.encode(spec.tag, StandardCharsets.UTF_8);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(api))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "automation-agent");
        if (spec.token() != null) {
            b.header("PRIVATE-TOKEN", spec.token());
        }
        HttpResponse<String> res = HTTP.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 300) {
            throw new IllegalStateException("GitLab API HTTP " + res.statusCode());
        }
        Pattern link = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"[\\s\\S]*?\"url\"\\s*:\\s*\"(https://[^\"]+)\"");
        Matcher m = link.matcher(res.body());
        while (m.find()) {
            if (spec.matches(m.group(1))) {
                return m.group(2);
            }
        }
        throw new IllegalStateException("No matching GitLab asset");
    }

    private static void download(String url, Path target, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", "automation-agent")
                .header("Accept", "application/octet-stream");
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        HttpResponse<InputStream> res = HTTP.send(b.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() >= 300) {
            throw new IllegalStateException("Download HTTP " + res.statusCode());
        }
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try (InputStream in = res.body()) {
            Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static String sanitize(String s) {
        return s.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String str(String json, String field) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        Matcher m = p.matcher(json);
        if (!m.find()) {
            // null literal
            if (json.matches("(?s).*\"" + Pattern.quote(field) + "\"\\s*:\\s*null.*")) {
                return null;
            }
            return null;
        }
        return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static boolean bool(String json, String field, boolean def) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(true|false)");
        Matcher m = p.matcher(json);
        return m.find() ? Boolean.parseBoolean(m.group(1)) : def;
    }

    private record Spec(String provider, String owner, String repo, String tag, boolean latest,
                        String assetName, String assetPattern, String tokenEnv, String directUrl,
                        List<String> args) {
        static Spec parse(String json) {
            String provider = str(json, "provider");
            if (provider == null) {
                provider = "GITHUB";
            }
            List<String> args = new ArrayList<>();
            // "args":["a","b"] or "args":[]
            Pattern ap = Pattern.compile("\"args\"\\s*:\\s*\\[(.*?)]");
            Matcher am = ap.matcher(json);
            if (am.find()) {
                Matcher sm = Pattern.compile("\"((?:\\\\.|[^\"\\\\])*)\"").matcher(am.group(1));
                while (sm.find()) {
                    args.add(sm.group(1));
                }
            }
            return new Spec(
                    provider,
                    str(json, "owner"),
                    str(json, "repo"),
                    str(json, "tag"),
                    bool(json, "latest", false),
                    str(json, "assetName"),
                    str(json, "assetPattern"),
                    str(json, "tokenEnv") != null ? str(json, "tokenEnv") : "GITHUB_TOKEN",
                    str(json, "directAssetUrl"),
                    args
            );
        }

        boolean matches(String name) {
            if (assetName != null && !assetName.isBlank()) {
                return name.equals(assetName);
            }
            if (assetPattern != null && !assetPattern.isBlank()) {
                return Pattern.compile(assetPattern).matcher(name).find();
            }
            return false;
        }

        String token() {
            String env = tokenEnv == null || tokenEnv.isBlank() ? "GITHUB_TOKEN" : tokenEnv;
            String v = System.getenv(env);
            return v == null || v.isBlank() ? null : v.trim();
        }

        String fileName() {
            if (assetName != null && !assetName.isBlank()) {
                return assetName;
            }
            if (directUrl != null) {
                int i = directUrl.lastIndexOf('/');
                return i >= 0 ? directUrl.substring(i + 1) : "asset.bin";
            }
            return "release-asset.bin";
        }

        String cacheKey() {
            if (directUrl != null && !directUrl.isBlank()) {
                return "direct-" + Integer.toHexString(directUrl.hashCode());
            }
            return provider + "_" + owner + "_" + repo + "_" + (latest ? "latest" : tag) + "_" + fileName();
        }
    }
}
