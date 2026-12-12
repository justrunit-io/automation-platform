package com.enterprise.automation.service;

import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.repo.JobExecutionRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AgentPoolClaimTest {

    @Autowired AgentService agentService;
    @Autowired AgentWorkService agentWorkService;
    @Autowired AgentPoolService agentPoolService;
    @Autowired WorkspaceService workspaceService;
    @Autowired JobService jobService;
    @Autowired ExecutionService executionService;
    @Autowired JobExecutionRepository executionRepository;
    @Autowired EntityManager entityManager;

    @Test
    void poolMember_claimsJob_otherAgentLeavesItQueued() {
        String suffix = String.valueOf(System.nanoTime());
        String member = "finance-1-" + suffix;
        String outsider = "other-" + suffix;
        long executionId = queuePooledJob(suffix, member, "finance-2-" + suffix, null);

        Optional<JobExecution> missed = claimUntil(outsider, executionId);
        assertThat(missed.filter(exec -> exec.getId().equals(executionId))).isEmpty();
        assertThat(executionRepository.findById(executionId).orElseThrow().getStatus())
                .isEqualTo(ExecutionStatus.QUEUED);

        Optional<JobExecution> claimed = claimUntil(member, executionId);
        assertThat(claimed).isPresent();
        assertThat(claimed.get().getId()).isEqualTo(executionId);
        assertThat(claimed.get().getStatus()).isEqualTo(ExecutionStatus.RUNNING);
    }

    @Test
    void secondPoolMember_claimsWhenPreferredAgentIsBlank() {
        String suffix = String.valueOf(System.nanoTime());
        String first = "finance-1-" + suffix;
        String second = "finance-2-" + suffix;
        long executionId = queuePooledJob(suffix, first, second, null);

        Optional<JobExecution> claimed = claimUntil(second, executionId);
        assertThat(claimed).isPresent();
        assertThat(claimed.get().getId()).isEqualTo(executionId);
    }

    @Test
    void preferredAgent_staysQueuedForTheOtherPoolMember() {
        String suffix = String.valueOf(System.nanoTime());
        String pinned = "finance-1-" + suffix;
        String other = "finance-2-" + suffix;
        long executionId = queuePooledJob(suffix, pinned, other, pinned);

        Optional<JobExecution> missed = claimUntil(other, executionId);
        assertThat(missed.filter(exec -> exec.getId().equals(executionId))).isEmpty();
        assertThat(executionRepository.findById(executionId).orElseThrow().getStatus())
                .isEqualTo(ExecutionStatus.QUEUED);

        Optional<JobExecution> claimed = claimUntil(pinned, executionId);
        assertThat(claimed).isPresent();
        assertThat(claimed.get().getId()).isEqualTo(executionId);
    }

    @Test
    void emptyPool_leavesTheJobQueued() {
        String suffix = String.valueOf(System.nanoTime());
        Workspace group = workspaceService.createGroup("Empty " + suffix, "empty-" + suffix);
        var pool = agentPoolService.create("Empty pool " + suffix, null);
        workspaceService.assignAgentPool(group.getId(), pool.getId());
        String agent = "waiting-" + suffix;
        agentService.register(agent, "host", 2);
        long executionId = enqueue(group, "empty-job-" + suffix, null);

        claimUntil(agent, executionId);
        assertThat(executionRepository.findById(executionId).orElseThrow().getStatus())
                .isEqualTo(ExecutionStatus.QUEUED);
    }

    @Test
    void assignedPool_nameReadableAfterThePersistenceContextCloses() {
        String suffix = String.valueOf(System.nanoTime());
        Workspace group = workspaceService.createGroup("Visible " + suffix, "visible-" + suffix);
        var pool = agentPoolService.create("Visible pool " + suffix, null);
        workspaceService.assignAgentPool(group.getId(), pool.getId());
        entityManager.flush();
        entityManager.clear();

        Workspace listed = workspaceService.listGroups().stream()
                .filter(workspace -> workspace.getId().equals(group.getId()))
                .findFirst()
                .orElseThrow();
        entityManager.clear();
        assertThat(listed.getAgentPool().getName()).isEqualTo("Visible pool " + suffix);

        JobDefinition job = new JobDefinition();
        job.setName("visible-job-" + suffix);
        job.setJobType(JobType.NOOP);
        job.setWorkspace(group);
        JobDefinition saved = jobService.create(job);
        entityManager.clear();
        JobDefinition loaded = jobService.get(saved.getId());
        entityManager.clear();
        assertThat(loaded.getWorkspace().getAgentPool().getName()).isEqualTo("Visible pool " + suffix);
    }

    @Test
    void deletePool_assignedToWorkspace_isRejected() {
        String suffix = String.valueOf(System.nanoTime());
        Workspace group = workspaceService.createGroup("Keep " + suffix, "keep-" + suffix);
        var pool = agentPoolService.create("Keep pool " + suffix, null);
        workspaceService.assignAgentPool(group.getId(), pool.getId());

        assertThatThrownBy(() -> agentPoolService.delete(pool.getId()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    private long queuePooledJob(String suffix, String firstAgent, String secondAgent, String preferredAgent) {
        Workspace group = workspaceService.createGroup("Finance " + suffix, "fin-" + suffix);
        var pool = agentPoolService.create("Finance hosts " + suffix, "batch");
        workspaceService.assignAgentPool(group.getId(), pool.getId());
        agentPoolService.addMember(pool.getId(), firstAgent);
        agentPoolService.addMember(pool.getId(), secondAgent);
        agentService.register(firstAgent, "host-1", 2);
        agentService.register(secondAgent, "host-2", 2);
        agentService.register("other-" + suffix, "host-x", 2);
        return enqueue(group, "pool-job-" + suffix, preferredAgent);
    }

    private long enqueue(Workspace group, String jobName, String preferredAgent) {
        JobDefinition job = new JobDefinition();
        job.setName(jobName);
        job.setJobType(JobType.NOOP);
        job.setWorkspace(group);
        job.setPreferredAgent(preferredAgent);
        JobDefinition saved = jobService.create(job);
        return executionService.enqueueJob(saved.getId(), "TEST").getId();
    }

    private Optional<JobExecution> claimUntil(String agentName, Long executionId) {
        Optional<JobExecution> claimed = Optional.empty();
        for (int i = 0; i < 40; i++) {
            claimed = agentWorkService.claimNext(agentName);
            if (claimed.isEmpty() || claimed.get().getId().equals(executionId)) {
                return claimed;
            }
        }
        return claimed;
    }
}
