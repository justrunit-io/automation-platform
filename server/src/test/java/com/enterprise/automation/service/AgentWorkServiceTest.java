package com.enterprise.automation.service;

import com.enterprise.automation.domain.Agent;
import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.repo.AgentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class AgentWorkServiceTest {

    @Autowired AgentService agentService;
    @Autowired AgentWorkService agentWorkService;
    @Autowired JobService jobService;
    @Autowired ExecutionService executionService;
    @Autowired AgentRepository agentRepository;
    @Autowired TransactionTemplate transactions;

    @Test
    void claimAndComplete() {
        agentService.register("claim-agent", "localhost", 3);
        JobDefinition job = new JobDefinition();
        job.setName("claim-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job = jobService.create(job);
        JobExecution queued = executionService.enqueueJob(job.getId(), "TEST");

        var claimed = agentWorkService.claimNext("claim-agent");
        assertThat(claimed).isPresent();
        assertThat(claimed.get().getId()).isEqualTo(queued.getId());
        assertThat(claimed.get().getStatus()).isEqualTo(ExecutionStatus.RUNNING);

        JobExecution done = agentWorkService.complete("claim-agent", queued.getId(), true, "agent log", null);
        assertThat(done.getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
        assertThat(done.getLogOutput()).contains("agent log");
        assertThat(agentService.getByName("claim-agent").getRunningJobs()).isZero();
    }

    @Test
    void staleLoadDoesNotBlockAnIdleAgent() {
        String name = "stale-load-" + System.nanoTime();
        Agent agent = agentService.register(name, "localhost", 5);
        transactions.executeWithoutResult(status ->
                agentRepository.findById(agent.getId()).orElseThrow().setRunningJobs(5));

        JobDefinition job = new JobDefinition();
        job.setName("stale-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job.setPreferredAgent(name);
        job = jobService.create(job);
        JobExecution queued = executionService.enqueueJob(job.getId(), "TEST");

        Optional<JobExecution> claimed = agentWorkService.claimNext(name);
        assertThat(claimed).isPresent();
        assertThat(claimed.get().getId()).isEqualTo(queued.getId());
        assertThat(agentService.getByName(name).getRunningJobs()).isEqualTo(1);

        JobExecution again = executionService.getJobExecution(queued.getId());
        assertThat(again.getStatus()).isEqualTo(ExecutionStatus.RUNNING);

        agentWorkService.complete(name, queued.getId(), true, "done", null);
        assertThat(agentService.getByName(name).getRunningJobs()).isZero();
        assertThat(agentService.runningExecutions(agent.getId())).isEmpty();
    }

    @Test
    void secondClaimLeavesTheFirstRunWithTheFirstAgent() {
        String first = "once-a-" + System.nanoTime();
        String second = "once-b-" + System.nanoTime();
        agentService.register(first, "localhost", 5);
        agentService.register(second, "localhost", 5);

        JobDefinition job = new JobDefinition();
        job.setName("once-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job = jobService.create(job);
        JobExecution queued = executionService.enqueueJob(job.getId(), "TEST");

        Optional<JobExecution> claimed = agentWorkService.claimNext(first);
        assertThat(claimed).isPresent();
        assertThat(claimed.get().getId()).isEqualTo(queued.getId());

        Optional<JobExecution> other = agentWorkService.claimNext(second);
        if (other.isPresent()) {
            assertThat(other.get().getId()).isNotEqualTo(queued.getId());
            agentWorkService.complete(second, other.get().getId(), true, "other", null);
        }

        JobExecution stillRunning = executionService.getJobExecution(queued.getId());
        assertThat(stillRunning.getStatus()).isEqualTo(ExecutionStatus.RUNNING);
        assertThat(stillRunning.getAgent().getName()).isEqualTo(first);
        assertThat(agentService.getByName(first).getRunningJobs()).isEqualTo(1);

        agentWorkService.complete(first, queued.getId(), true, "done", null);
        assertThat(agentService.getByName(first).getRunningJobs()).isZero();
    }
}
