package com.enterprise.automation.engine.git;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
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
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Resolves a GitHub/GitLab release asset, caches it under the artifacts directory, and executes it.
 */
@Service
public class GitReleaseArtifactService {

    private static final Logger log = LoggerFactory.getLogger(GitReleaseArtifactService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path cacheRoot;
    private final HttpClient httpClient;
    private final boolean allowHttp;

    public GitReleaseArtifactService(
            @Value("${automation.artifacts.cache-dir:./data/artifacts}") String cacheDir,
            @Value("${automation.artifacts.allow-http:false}") boolean allowHttp) {
        this.cacheRoot = Path.of(cacheDir).toAbsolutePath().normalize();
        this.allowHttp = allowHttp;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public Path ensureArtifact(GitReleaseSpec spec) throws Exception {
        spec.validate();
        Files.createDirectories(cacheRoot);
        Path dir = cacheRoot.resolve(sanitize(spec.cacheKey()));
        Files.createDirectories(dir);

        String fileName = resolveFileName(spec);
        Path binary = dir.resolve(sanitize(fileName));
        Path marker = dir.resolve(fileName + ".ok");

        if (Files.isRegularFile(binary) && Files.isRegularFile(marker)) {
            log.info("Using cached artifact {}", binary);
            return binary;
        }

        AssetRef asset = resolveAsset(spec);
        download(asset.url(), binary, token(spec));
        if (spec.sha256() != null && !spec.sha256().isBlank()) {
            String actual = sha256(binary);
            if (!actual.equalsIgnoreCase(spec.sha256().trim())) {
                Files.deleteIfExists(binary);
                throw new IOException("SHA-256 mismatch: expected " + spec.sha256() + " got " + actual);
            }
        }
        if (spec.executable()) {
            makeExecutable(binary);
        }
        Files.writeString(marker, asset.url() + "\n" + asset.name());
        return binary;
    }

    public ExecOutcome execute(GitReleaseSpec spec, int timeoutSeconds) throws Exception {
        return execute(spec, timeoutSeconds, null);
    }

    public ExecOutcome execute(GitReleaseSpec spec, int timeoutSeconds,
                               java.util.function.Consumer<Process> onStart) throws Exception {
        Path binary = ensureArtifact(spec);
        ProcessBuilder pb = new ProcessBuilder();
        pb.command(buildCommand(binary, spec));
        pb.redirectErrorStream(true);
        pb.directory(binary.getParent().toFile());
        Process p = pb.start();
        if (onStart != null) {
            onStart.accept(p);
        }
        boolean finished = p.waitFor(Math.max(1, timeoutSeconds), TimeUnit.SECONDS);
        String output;
        try (InputStream in = p.getInputStream()) {
            output = new String(in.readNBytes(64_000), StandardCharsets.UTF_8);
        }
        if (!finished) {
            p.destroyForcibly();
            return ExecOutcome.fail("Process timed out after " + timeoutSeconds + "s\n" + output);
        }
        int code = p.exitValue();
        String logOut = "binary=" + binary + "\nexitCode=" + code + "\n" + output;
        if (code == 0) {
            return ExecOutcome.ok(logOut);
        }
        return ExecOutcome.fail(logOut);
    }

    private java.util.List<String> buildCommand(Path binary, GitReleaseSpec spec) {
        java.util.List<String> cmd = new java.util.ArrayList<>();
        cmd.add(binary.toAbsolutePath().toString());
        cmd.addAll(spec.args());
        return cmd;
    }

    private AssetRef resolveAsset(GitReleaseSpec spec) throws Exception {
        if (spec.directAssetUrl() != null && !spec.directAssetUrl().isBlank()) {
            assertSafeUrl(spec.directAssetUrl());
            String name = spec.assetName() != null && !spec.assetName().isBlank()
                    ? spec.assetName()
                    : fileNameFromUrl(spec.directAssetUrl());
            return new AssetRef(name, spec.directAssetUrl());
        }
        return switch (spec.provider()) {
            case "GITHUB" -> resolveGitHub(spec);
            case "GITLAB" -> resolveGitLab(spec);
            default -> throw new IllegalArgumentException("Unsupported provider: " + spec.provider());
        };
    }

    private AssetRef resolveGitHub(GitReleaseSpec spec) throws Exception {
        String api;
        if (spec.latest()) {
            api = "https://api.github.com/repos/" + spec.owner() + "/" + spec.repo() + "/releases/latest";
        } else {
            api = "https://api.github.com/repos/" + spec.owner() + "/" + spec.repo()
                    + "/releases/tags/" + URLEncoder.encode(spec.tag(), StandardCharsets.UTF_8);
        }
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(api))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "enterprise-automation-platform");
        String tok = token(spec);
        if (tok != null) {
            b.header("Authorization", "Bearer " + tok);
        }
        HttpResponse<String> res = httpClient.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 300) {
            throw new IOException("GitHub release API HTTP " + res.statusCode() + ": " + truncate(res.body()));
        }
        JsonNode root = MAPPER.readTree(res.body());
        JsonNode assets = root.get("assets");
        if (assets == null || !assets.isArray() || assets.isEmpty()) {
            throw new IOException("Release has no assets");
        }
        JsonNode match = findAsset(assets, spec);
        if (match == null) {
            throw new IOException("No asset matching name/pattern in release");
        }
        String name = match.get("name").asText();
        // browser_download_url works for public; API url with Accept octet-stream for private
        String url = match.has("url") ? match.get("url").asText() : match.get("browser_download_url").asText();
        return new AssetRef(name, url);
    }

    private AssetRef resolveGitLab(GitReleaseSpec spec) throws Exception {
        // project path URL-encoded owner%2Frepo
        String project = URLEncoder.encode(spec.owner() + "/" + spec.repo(), StandardCharsets.UTF_8);
        String api;
        if (spec.latest()) {
            api = "https://gitlab.com/api/v4/projects/" + project + "/releases/permalink/latest";
        } else {
            api = "https://gitlab.com/api/v4/projects/" + project + "/releases/"
                    + URLEncoder.encode(spec.tag(), StandardCharsets.UTF_8);
        }
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(api))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "enterprise-automation-platform");
        String tok = token(spec);
        if (tok != null) {
            b.header("PRIVATE-TOKEN", tok);
        }
        HttpResponse<String> res = httpClient.send(b.GET().build(), HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() >= 300) {
            throw new IOException("GitLab release API HTTP " + res.statusCode() + ": " + truncate(res.body()));
        }
        JsonNode root = MAPPER.readTree(res.body());
        JsonNode links = root.get("assets") != null ? root.get("assets").get("links") : null;
        if (links == null || !links.isArray() || links.isEmpty()) {
            throw new IOException("GitLab release has no asset links");
        }
        for (JsonNode link : links) {
            String name = link.has("name") ? link.get("name").asText() : "";
            String url = link.has("url") ? link.get("url").asText() : "";
            if (matches(name, spec)) {
                return new AssetRef(name, url);
            }
        }
        throw new IOException("No GitLab asset matching name/pattern");
    }

    private JsonNode findAsset(JsonNode assets, GitReleaseSpec spec) {
        for (JsonNode a : assets) {
            String name = a.get("name").asText();
            if (matches(name, spec)) {
                return a;
            }
        }
        return null;
    }

    private boolean matches(String name, GitReleaseSpec spec) {
        if (spec.assetName() != null && !spec.assetName().isBlank()) {
            return name.equals(spec.assetName());
        }
        if (spec.assetPattern() != null && !spec.assetPattern().isBlank()) {
            return Pattern.compile(spec.assetPattern()).matcher(name).find();
        }
        return false;
    }

    private void download(String url, Path target, String token) throws Exception {
        assertSafeUrl(url);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", "enterprise-automation-platform")
                .header("Accept", "application/octet-stream");
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        HttpResponse<InputStream> res = httpClient.send(b.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        if (res.statusCode() >= 300) {
            throw new IOException("Asset download HTTP " + res.statusCode());
        }
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        try (InputStream in = res.body()) {
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private void assertSafeUrl(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        if (u.startsWith("https://")) {
            return;
        }
        if (allowHttp && u.startsWith("http://")) {
            return;
        }
        throw new IllegalArgumentException("Only HTTPS asset URLs allowed (set automation.artifacts.allow-http=true for http)");
    }

    private String token(GitReleaseSpec spec) {
        String env = spec.tokenEnv() == null || spec.tokenEnv().isBlank() ? "GITHUB_TOKEN" : spec.tokenEnv();
        String v = System.getenv(env);
        return v == null || v.isBlank() ? null : v.trim();
    }

    private String resolveFileName(GitReleaseSpec spec) {
        if (spec.assetName() != null && !spec.assetName().isBlank()) {
            return spec.assetName();
        }
        if (spec.directAssetUrl() != null) {
            return fileNameFromUrl(spec.directAssetUrl());
        }
        return "release-asset.bin";
    }

    private static String fileNameFromUrl(String url) {
        String path = URI.create(url).getPath();
        int i = path.lastIndexOf('/');
        return i >= 0 ? path.substring(i + 1) : "asset.bin";
    }

    private static void makeExecutable(Path file) throws IOException {
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(file);
            perms.add(PosixFilePermission.OWNER_EXECUTE);
            perms.add(PosixFilePermission.GROUP_EXECUTE);
            perms.add(PosixFilePermission.OTHERS_EXECUTE);
            Files.setPosixFilePermissions(file, perms);
        } catch (UnsupportedOperationException ex) {
            // Windows — no POSIX perms
            file.toFile().setExecutable(true);
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static String sanitize(String s) {
        return s.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String truncate(String s) {
        if (s == null) {
            return "";
        }
        return s.length() > 500 ? s.substring(0, 500) + "..." : s;
    }

    public record AssetRef(String name, String url) {}

    public record ExecOutcome(boolean success, String log, String error) {
        public static ExecOutcome ok(String log) {
            return new ExecOutcome(true, log, null);
        }

        public static ExecOutcome fail(String error) {
            return new ExecOutcome(false, error, error);
        }
    }
}
