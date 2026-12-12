package com.enterprise.automation.service;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.repo.JobExecutionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class OrphanRecoveryTest {

    @Autowired AgentService agentService;
    @Autowired AgentWorkService agentWorkService;
    @Autowired JobService jobService;
    @Autowired ExecutionService executionService;
    @Autowired JobExecutionRepository jobExecutionRepository;

    @Test
    void agentOffline_marksClaimedRunningJobOrphaned() {
        String agentName = "orphan-agent-" + System.nanoTime();
        Agent agent = agentService.register(agentName, "host-a", 3);

        JobDefinition job = new JobDefinition();
        job.setName("orphan-job-" + System.nanoTime());
        job.setJobType(JobType.COMMAND);
        job.setPayload("sleep 9999");
        job.setTimeoutSeconds(3600);
        job = jobService.create(job);

        // Simulate a mid-run claim without depending on agent mode / local executor races
        JobExecution exec = executionService.enqueueJob(job.getId(), "TEST");
        exec = jobExecutionRepository.findById(exec.getId()).orElseThrow();
        exec.setStatus(ExecutionStatus.RUNNING);
        exec.setStartedAt(Instant.now());
        exec.setAgent(agent);
        jobExecutionRepository.saveAndFlush(exec);

        int n = executionService.markOrphanedForAgents(List.of(agent), "test offline");
        assertThat(n).isEqualTo(1);

        JobExecution orphaned = executionService.getJobExecution(exec.getId());
        assertThat(orphaned.getStatus()).isEqualTo(ExecutionStatus.ORPHANED);
        assertThat(orphaned.getErrorMessage()).containsIgnoringCase("orphan");
        assertThat(orphaned.getFinishedAt()).isNotNull();
        assertThat(executionService.listOrphanedJobExecutions())
                .extracting(JobExecution::getId)
                .contains(exec.getId());
    }

    @Test
    void offlineAgentSafetyNet_orphansRunningWork() {
        String agentName = "safety-agent-" + System.nanoTime();
        Agent agent = agentService.register(agentName, "host-s", 2);

        JobDefinition job = new JobDefinition();
        job.setName("safety-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job = jobService.create(job);

        JobExecution exec = executionService.enqueueJob(job.getId(), "TEST");
        exec = jobExecutionRepository.findById(exec.getId()).orElseThrow();
        exec.setStatus(ExecutionStatus.RUNNING);
        exec.setStartedAt(Instant.now());
        exec.setAgent(agent);
        jobExecutionRepository.saveAndFlush(exec);

        // Heartbeat older than now → mark offline
        agentService.markStaleAgentsOffline(Instant.now().plusSeconds(1));
        assertThat(agentService.getByName(agentName).getStatus()).isEqualTo(AgentStatus.OFFLINE);

        int n = executionService.markOrphanedForOfflineAgents();
        assertThat(n).isGreaterThanOrEqualTo(1);
        assertThat(executionService.getJobExecution(exec.getId()).getStatus())
                .isEqualTo(ExecutionStatus.ORPHANED);
    }

    @Test
    void requeueOrphaned_makesJobClaimableAgain() {
        String agentName = "requeue-agent-" + System.nanoTime();
        Agent agent = agentService.register(agentName, "host-b", 3);

        JobDefinition job = new JobDefinition();
        job.setName("requeue-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job = jobService.create(job);

        JobExecution exec = executionService.enqueueJob(job.getId(), "TEST");
        exec = jobExecutionRepository.findById(exec.getId()).orElseThrow();
        exec.setStatus(ExecutionStatus.RUNNING);
        exec.setStartedAt(Instant.now());
        exec.setAgent(agent);
        jobExecutionRepository.saveAndFlush(exec);

        executionService.markOrphanedForAgents(List.of(agent), "test");

        JobExecution requeued = executionService.requeueOrphanedJobExecution(exec.getId());
        assertThat(requeued.getStatus()).isEqualTo(ExecutionStatus.QUEUED);
        assertThat(requeued.getAgent()).isNull();
        assertThat(requeued.getAttempt()).isEqualTo(2);
        assertThat(requeued.getStartedAt()).isNull();

        agentService.register(agentName, "host-b", 3);
        var claimed = claimUntil(agentName, exec.getId());
        assertThat(claimed).isPresent();
        assertThat(claimed.get().getId()).isEqualTo(exec.getId());
        assertThat(claimed.get().getStatus()).isEqualTo(ExecutionStatus.RUNNING);
    }

    @Test
    void cancelOrphaned_isAllowed() {
        String agentName = "cancel-orphan-agent-" + System.nanoTime();
        Agent agent = agentService.register(agentName, "host-c", 2);
        JobDefinition job = new JobDefinition();
        job.setName("cancel-orphan-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job = jobService.create(job);

        JobExecution exec = executionService.enqueueJob(job.getId(), "TEST");
        exec = jobExecutionRepository.findById(exec.getId()).orElseThrow();
        exec.setStatus(ExecutionStatus.RUNNING);
        exec.setStartedAt(Instant.now());
        exec.setAgent(agent);
        jobExecutionRepository.saveAndFlush(exec);

        executionService.markOrphanedForAgents(List.of(agent), "test");
        JobExecution cancelled = executionService.cancelJobExecution(exec.getId());
        assertThat(cancelled.getStatus()).isEqualTo(ExecutionStatus.CANCELLED);
    }

    @Test
    void requeueNonOrphaned_rejected() {
        JobDefinition job = new JobDefinition();
        job.setName("no-orphan-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job = jobService.create(job);
        JobExecution queued = executionService.enqueueJob(job.getId(), "TEST");

        assertThatThrownBy(() -> executionService.requeueOrphanedJobExecution(queued.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    private Optional<JobExecution> claimUntil(String agentName, Long executionId) {
        Optional<JobExecution> claimed = agentWorkService.claimNext(agentName);
        for (int cleared = 0; claimed.isPresent() && !executionId.equals(claimed.get().getId()); cleared++) {
            assertThat(cleared).isLessThan(30);
            agentWorkService.complete(agentName, claimed.get().getId(), true, "cleared earlier queued work", null);
            claimed = agentWorkService.claimNext(agentName);
        }
        return claimed;
    }
}
