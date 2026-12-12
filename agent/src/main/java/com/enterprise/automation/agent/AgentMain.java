package com.enterprise.automation.agent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Out-of-process automation agent: registers, heartbeats, claims work, executes, reports results.
 *
 * <pre>
 * java -jar automation-agent.jar \
 *   --server http://localhost:8080 \
 *   --name agent-1 \
 *   --user operator --password operator
 *
 * Remote agents use the public https URL and an IdP client-credentials token:
 *   --server https://demo.justrunit.io \
 *   --client-id justrunit-agent --client-secret &lt;secret&gt; \
 *   --token-url https://auth.example/realms/justrunit/protocol/openid-connect/token
 * </pre>
 */
public final class AgentMain {

    public static void main(String[] args) throws Exception {
        ProcessIdentity.Privilege privilege = ProcessIdentity.detect();
        if (privilege == ProcessIdentity.Privilege.ROOT) {
            System.err.println("Refusing to start: this agent is root. Run it as an unprivileged user.");
            System.exit(1);
        }
        AgentConfig cfg = AgentConfig.fromArgs(args);
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        AgentClient api = new AgentClient(client, cfg);
        System.out.println("Automation agent starting: name=" + cfg.name()
                + " server=" + cfg.serverUrl()
                + " auth=" + (cfg.usesClientCredentials() ? "client-credentials" : "basic")
                + " uid=" + (privilege == ProcessIdentity.Privilege.UNPRIVILEGED ? "unprivileged" : "unknown"));
        if (privilege == ProcessIdentity.Privilege.UNKNOWN) {
            System.err.println("COMMAND jobs are disabled until the agent user id can be confirmed.");
        }

        api.register();
        AtomicBoolean running = new AtomicBoolean(true);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> running.set(false)));

        while (running.get()) {
            try {
                api.heartbeat();
                var work = api.claim();
                if (work.isEmpty()) {
                    Thread.sleep(cfg.pollMs());
                    continue;
                }
                WorkItem item = work.get();
                System.out.println("Claimed execution " + item.executionId() + " job=" + item.jobName());
                ExecResult result = LocalJobRunner.execute(item, () -> api.isCancelled(item.executionId()));
                api.complete(item.executionId(), result);
                System.out.println("Completed execution " + item.executionId()
                        + " success=" + result.success()
                        + (result.error() != null ? " error=" + result.error() : ""));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ex) {
                System.err.println("Agent loop error: " + ex.getMessage());
                Thread.sleep(cfg.pollMs());
            }
        }
        System.out.println("Agent stopped.");
    }

    record AgentConfig(String serverUrl, String name, String hostname, int capacity,
                       String user, String password, String clientId, String clientSecret,
                       String tokenUrl, long pollMs) {
        boolean usesClientCredentials() {
            return clientId != null && !clientId.isBlank();
        }

        static AgentConfig fromArgs(String[] args) {
            String server = envOr("AUTOMATION_SERVER", "http://localhost:8080");
            String name = envOr("AUTOMATION_AGENT_NAME", "agent-" + ProcessHandle.current().pid());
            String host = envOr("HOSTNAME", "localhost");
            String user = envOr("AUTOMATION_USER", "operator");
            String pass = envOr("AUTOMATION_PASSWORD", "operator");
            String clientId = envOr("AUTOMATION_CLIENT_ID", "");
            String clientSecret = envOr("AUTOMATION_CLIENT_SECRET", "");
            String tokenUrl = envOr("AUTOMATION_TOKEN_URL", "");
            int capacity = Integer.parseInt(envOr("AUTOMATION_CAPACITY", "5"));
            long poll = Long.parseLong(envOr("AUTOMATION_POLL_MS", "2000"));
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--server" -> server = args[++i];
                    case "--name" -> name = args[++i];
                    case "--hostname" -> host = args[++i];
                    case "--user" -> user = args[++i];
                    case "--password" -> pass = args[++i];
                    case "--client-id" -> clientId = args[++i];
                    case "--client-secret" -> clientSecret = args[++i];
                    case "--token-url" -> tokenUrl = args[++i];
                    case "--capacity" -> capacity = Integer.parseInt(args[++i]);
                    case "--poll-ms" -> poll = Long.parseLong(args[++i]);
                    default -> { /* ignore */ }
                }
            }
            if (server.endsWith("/")) {
                server = server.substring(0, server.length() - 1);
            }
            if (tokenUrl.endsWith("/")) {
                tokenUrl = tokenUrl.substring(0, tokenUrl.length() - 1);
            }
            if (!clientId.isBlank()) {
                if (clientSecret.isBlank() || tokenUrl.isBlank()) {
                    throw new IllegalArgumentException(
                            "Client credentials require a client id, client secret, and token URL");
                }
                boolean allowInsecure = "true".equalsIgnoreCase(envOr("AUTOMATION_ALLOW_INSECURE", "false"));
                ClientCredentials.requireHttps(server, "Server URL", allowInsecure);
                ClientCredentials.requireHttps(tokenUrl, "Token URL", allowInsecure);
            }
            return new AgentConfig(server, name, host, capacity, user, pass, clientId, clientSecret, tokenUrl, poll);
        }

        private static String envOr(String key, String def) {
            String v = System.getenv(key);
            return v == null || v.isBlank() ? def : v;
        }
    }

    record WorkItem(long executionId, String jobName, String jobType, String payload, int timeoutSeconds) {}

    record ExecResult(boolean success, String log, String error) {}

    static final class AgentClient {
        private final HttpClient client;
        private final AgentConfig cfg;
        private final String basicHeader;
        private final ClientCredentials clientCredentials;

        AgentClient(HttpClient client, AgentConfig cfg) {
            this.client = client;
            this.cfg = cfg;
            if (cfg.usesClientCredentials()) {
                this.basicHeader = null;
                this.clientCredentials = new ClientCredentials(
                        client, URI.create(cfg.tokenUrl()), cfg.clientId(), cfg.clientSecret());
            } else {
                String token = cfg.user() + ":" + cfg.password();
                this.basicHeader = "Basic " + Base64.getEncoder().encodeToString(token.getBytes(StandardCharsets.UTF_8));
                this.clientCredentials = null;
            }
        }

        private String authorizationHeader() throws IOException, InterruptedException {
            if (clientCredentials != null) {
                return clientCredentials.authorizationHeader();
            }
            return basicHeader;
        }

        void register() throws IOException, InterruptedException {
            String body = """
                    {"name":"%s","hostname":"%s","capacity":%d}
                    """.formatted(cfg.name(), cfg.hostname(), cfg.capacity());
            HttpRequest req = base("POST", "/api/v1/agents/register")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 300) {
                throw new IOException("Register failed HTTP " + res.statusCode() + ": " + res.body());
            }
            System.out.println("Registered agent " + cfg.name());
        }

        void heartbeat() throws IOException, InterruptedException {
            HttpRequest req = base("POST", "/api/v1/agents/" + cfg.name() + "/heartbeat")
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build();
            client.send(req, HttpResponse.BodyHandlers.discarding());
        }

        java.util.Optional<WorkItem> claim() throws IOException, InterruptedException {
            HttpRequest req = base("POST", "/api/v1/agent/" + cfg.name() + "/claim")
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 204 || res.body() == null || res.body().isBlank()) {
                return java.util.Optional.empty();
            }
            if (res.statusCode() >= 300) {
                throw new IOException("Claim failed HTTP " + res.statusCode() + ": " + res.body());
            }
            return java.util.Optional.of(JsonMini.parseWork(res.body()));
        }

        void complete(long executionId, ExecResult result) throws IOException, InterruptedException {
            String body = """
                    {"success":%s,"log":%s,"error":%s}
                    """.formatted(
                    result.success(),
                    JsonMini.quote(result.log()),
                    JsonMini.quote(result.error()));
            HttpRequest req = base("POST",
                    "/api/v1/agent/" + cfg.name() + "/complete/" + executionId)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 300) {
                throw new IOException("Complete failed HTTP " + res.statusCode() + ": " + res.body());
            }
        }

        /** True when control plane marked the execution CANCELLED. */
        boolean isCancelled(long executionId) {
            try {
                HttpRequest req = base("GET", "/api/v1/executions/jobs/" + executionId).GET().build();
                HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() >= 300) {
                    return false;
                }
                return res.body() != null && res.body().contains("\"status\":\"CANCELLED\"");
            } catch (Exception ex) {
                return false;
            }
        }

        private HttpRequest.Builder base(String method, String path) throws IOException, InterruptedException {
            return HttpRequest.newBuilder(URI.create(cfg.serverUrl() + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("Authorization", authorizationHeader());
        }
    }

    @FunctionalInterface
    interface CancelCheck {
        boolean isCancelled();
    }

    static final class LocalJobRunner {
        static ExecResult execute(WorkItem item, CancelCheck cancelCheck) {
            try {
                return switch (item.jobType()) {
                    case "NOOP" -> new ExecResult(true, "Agent NOOP ok: " + item.payload(), null);
                    case "COMMAND" -> executeCommand(item, cancelCheck);
                    case "HTTP" -> executeHttp(item);
                    case "GIT_RELEASE" -> AgentGitReleaseRunner.run(item.payload(), item.timeoutSeconds(), cancelCheck);
                    default -> new ExecResult(false, null, "Unknown job type: " + item.jobType());
                };
            } catch (Exception ex) {
                return new ExecResult(false, null, ex.getMessage());
            }
        }

        private static ExecResult executeCommand(WorkItem item, CancelCheck cancelCheck) throws Exception {
            if (ProcessIdentity.detect() != ProcessIdentity.Privilege.UNPRIVILEGED) {
                return new ExecResult(false, null, ProcessIdentity.COMMAND_REFUSED);
            }
            String command = item.payload() == null ? "" : item.payload().trim();
            if (command.isEmpty()) {
                return new ExecResult(false, null, "COMMAND job requires a non-empty payload");
            }
            java.util.List<String> argv = new java.util.ArrayList<>(3);
            String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
            if (os.contains("win")) {
                argv.add("cmd.exe");
                argv.add("/c");
            } else {
                argv.add("/bin/sh");
                argv.add("-c");
            }
            argv.add(command);
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            int timeout = Math.max(1, item.timeoutSeconds());
            long deadline = System.currentTimeMillis() + timeout * 1000L;
            boolean finished = false;
            while (System.currentTimeMillis() < deadline) {
                if (cancelCheck != null && cancelCheck.isCancelled()) {
                    process.destroyForcibly();
                    return new ExecResult(false, null, "Cancelled by control plane");
                }
                finished = process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS);
                if (finished) {
                    break;
                }
            }
            if (!finished) {
                process.destroyForcibly();
                return new ExecResult(false, null, "COMMAND timed out after " + timeout + "s");
            }
            String output;
            try (java.io.InputStream in = process.getInputStream()) {
                output = new String(in.readNBytes(64_000), StandardCharsets.UTF_8);
            }
            int code = process.exitValue();
            String log = "argv=" + argv + "\nexitCode=" + code + "\n" + output;
            if (code == 0) {
                return new ExecResult(true, log, null);
            }
            return new ExecResult(false, log, "exitCode=" + code);
        }

        private static ExecResult executeHttp(WorkItem item) throws Exception {
            String url = item.payload() == null ? "" : item.payload().trim();
            if (!url.startsWith("http")) {
                return new ExecResult(false, null, "HTTP payload must be URL");
            }
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.min(item.timeoutSeconds(), 60)))
                    .GET()
                    .build();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            String body = res.body() == null ? "" : res.body();
            if (body.length() > 1500) {
                body = body.substring(0, 1500) + "...";
            }
            if (res.statusCode() >= 200 && res.statusCode() < 300) {
                return new ExecResult(true, "HTTP " + res.statusCode() + "\n" + body, null);
            }
            return new ExecResult(false, body, "HTTP " + res.statusCode());
        }
    }

    /** Tiny JSON helpers to avoid external deps. */
    static final class JsonMini {
        static String quote(String s) {
            if (s == null) {
                return "null";
            }
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
        }

        static WorkItem parseWork(String json) {
            long id = longField(json, "executionId");
            String name = strField(json, "jobName");
            String type = strField(json, "jobType");
            String payload = strField(json, "payload");
            int timeout = (int) longField(json, "timeoutSeconds");
            return new WorkItem(id, name, type, payload, timeout == 0 ? 300 : timeout);
        }

        private static String strField(String json, String field) {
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
            int end = startQuote + 1;
            StringBuilder sb = new StringBuilder();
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
            while (k < json.length() && (Character.isDigit(json.charAt(k)))) {
                k++;
            }
            if (k == j) {
                return 0;
            }
            return Long.parseLong(json.substring(j, k));
        }
    }
}
