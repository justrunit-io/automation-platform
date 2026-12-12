package com.enterprise.automation.engine;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.engine.git.GitReleaseArtifactService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class JobExecutorTest {

    private JobExecutor executor;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        executor = new JobExecutor(
                new GitReleaseArtifactService(tempDir.toString(), false),
                new ProcessRegistry());
    }

    @Test
    void noopSucceeds() {
        JobDefinition job = new JobDefinition();
        job.setName("n");
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        var result = executor.execute(job);
        assertThat(result.success()).isTrue();
        assertThat(result.log()).contains("NOOP");
    }

    @Test
    void commandRunsRealShellAndSucceeds() {
        JobDefinition job = new JobDefinition();
        job.setName("c-ok");
        job.setJobType(JobType.COMMAND);
        job.setPayload("echo hello-from-command && exit 0");
        job.setTimeoutSeconds(30);
        var result = executor.execute(job);
        assertThat(result.success()).isTrue();
        assertThat(result.log()).contains("hello-from-command");
        assertThat(result.log()).contains("exitCode=0");
    }

    @Test
    void commandRunsRealShellAndFailsOnNonZeroExit() {
        JobDefinition job = new JobDefinition();
        job.setName("c-fail");
        job.setJobType(JobType.COMMAND);
        job.setPayload("echo boom-fail; exit 7");
        job.setTimeoutSeconds(30);
        var result = executor.execute(job);
        assertThat(result.success()).isFalse();
        assertThat(result.error()).contains("exitCode=7");
    }

    @Test
    void commandRejectsEmptyPayload() {
        JobDefinition job = new JobDefinition();
        job.setName("c-empty");
        job.setJobType(JobType.COMMAND);
        job.setPayload("   ");
        job.setTimeoutSeconds(10);
        var result = executor.execute(job);
        assertThat(result.success()).isFalse();
        assertThat(result.error()).containsIgnoringCase("non-empty");
    }

    @Test
    void httpRejectsNonUrl() {
        JobDefinition job = new JobDefinition();
        job.setName("h");
        job.setJobType(JobType.HTTP);
        job.setPayload("not-a-url");
        var result = executor.execute(job);
        assertThat(result.success()).isFalse();
    }

    @Test
    void gitReleaseRejectsInvalidJson() {
        JobDefinition job = new JobDefinition();
        job.setName("g");
        job.setJobType(JobType.GIT_RELEASE);
        job.setPayload("not-json");
        var result = executor.execute(job);
        assertThat(result.success()).isFalse();
    }
}
