package com.enterprise.automation.engine;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.engine.git.GitReleaseArtifactService;
import com.enterprise.automation.engine.git.GitReleaseSpec;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

@Component
public class JobExecutor {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final GitReleaseArtifactService gitReleaseArtifactService;
    private final ProcessRegistry processRegistry;

    public JobExecutor(GitReleaseArtifactService gitReleaseArtifactService,
                       ProcessRegistry processRegistry) {
        this.gitReleaseArtifactService = gitReleaseArtifactService;
        this.processRegistry = processRegistry;
    }

    public ExecutionResult execute(JobDefinition job) {
        return execute(job, null);
    }

    public ExecutionResult execute(JobDefinition job, Long executionId) {
        Instant start = Instant.now();
        try {
            return switch (job.getJobType()) {
                case NOOP -> ExecutionResult.ok("NOOP completed for job " + job.getName()
                        + " payload=" + nullToEmpty(job.getPayload()));
                case COMMAND -> executeCommand(job, executionId);
                case HTTP -> executeHttp(job);
                case GIT_RELEASE -> executeGitRelease(job, executionId);
            };
        } catch (Exception ex) {
            return ExecutionResult.fail(ex.getMessage(), Duration.between(start, Instant.now()).toMillis());
        } finally {
            processRegistry.clear(executionId);
        }
    }

    private ExecutionResult executeGitRelease(JobDefinition job, Long executionId) throws Exception {
        GitReleaseSpec spec = GitReleaseSpec.parse(job.getPayload());
        var outcome = gitReleaseArtifactService.execute(spec, job.getTimeoutSeconds(), process -> {
            if (executionId != null) {
                processRegistry.register(executionId, process);
            }
        });
        if (outcome.success()) {
            return ExecutionResult.ok(outcome.log());
        }
        return ExecutionResult.fail(outcome.error() != null ? outcome.error() : outcome.log(), 0);
    }

    private ExecutionResult executeCommand(JobDefinition job, Long executionId) throws Exception {
        var outcome = CommandRunner.run(job.getPayload(), job.getTimeoutSeconds(), process -> {
            if (executionId != null) {
                processRegistry.register(executionId, process);
            }
        });
        if (outcome.success()) {
            return ExecutionResult.ok(outcome.log());
        }
        return ExecutionResult.fail(
                outcome.error() != null ? outcome.error() : "COMMAND failed",
                0);
    }

    private ExecutionResult executeHttp(JobDefinition job) throws Exception {
        String url = nullToEmpty(job.getPayload()).trim();
        if (url.isEmpty()) {
            return ExecutionResult.fail("HTTP job requires URL in payload", 0);
        }
        if (!(url.startsWith("http://") || url.startsWith("https://"))) {
            return ExecutionResult.fail("HTTP payload must be absolute http(s) URL", 0);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(Math.min(job.getTimeoutSeconds(), 60)))
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        String body = response.body() == null ? "" : response.body();
        if (body.length() > 2000) {
            body = body.substring(0, 2000) + "...";
        }
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return ExecutionResult.ok("HTTP " + response.statusCode() + "\n" + body);
        }
        return ExecutionResult.fail("HTTP " + response.statusCode() + "\n" + body, 0);
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    public record ExecutionResult(boolean success, String log, String error, long durationMs) {
        public static ExecutionResult ok(String log) {
            return new ExecutionResult(true, log, null, 0);
        }

        public static ExecutionResult fail(String error, long durationMs) {
            return new ExecutionResult(false, null, error, durationMs);
        }
    }
}
