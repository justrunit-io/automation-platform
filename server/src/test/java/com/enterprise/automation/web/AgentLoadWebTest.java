package com.enterprise.automation.web;

import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.repo.JobDefinitionRepository;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.service.AgentService;
import com.enterprise.automation.service.AgentWorkService;
import com.enterprise.automation.service.ExecutionService;
import com.enterprise.automation.service.JobService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AgentLoadWebTest {

    @Autowired MockMvc mockMvc;
    @Autowired AgentService agentService;
    @Autowired AgentWorkService agentWorkService;
    @Autowired JobService jobService;
    @Autowired ExecutionService executionService;
    @Autowired JobExecutionRepository jobExecutions;
    @Autowired JobDefinitionRepository jobDefinitions;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void loadLinkOpensTheJobsRunningOnThatAgent() throws Exception {
        String name = "load-page-" + System.nanoTime();
        Authentication viewer = SecurityContextHolder.getContext().getAuthentication();
        SecurityContextHolder.clearContext();
        var agent = agentService.register(name, "load-host", 5);
        SecurityContextHolder.getContext().setAuthentication(viewer);

        mockMvc.perform(get("/agents"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/agents/" + agent.getId())));

        mockMvc.perform(get("/agents/" + agent.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(name)))
                .andExpect(content().string(containsString("No executions are running")));

        SecurityContextHolder.clearContext();
        JobDefinition job = new JobDefinition();
        job.setName("visible-run-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job.setPreferredAgent(name);
        job = jobService.create(job);
        var queued = executionService.enqueueJob(job.getId(), "TEST");
        JobExecution claimed = claimThisJob(name, agent.getId(), queued.getId());
        SecurityContextHolder.getContext().setAuthentication(viewer);
        org.assertj.core.api.Assertions.assertThat(claimed.getId()).isEqualTo(queued.getId());

        mockMvc.perform(get("/agents/" + agent.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(job.getName())))
                .andExpect(content().string(containsString("Running for")))
                .andExpect(content().string(containsString("/executions/jobs/" + queued.getId())));

        SecurityContextHolder.clearContext();
        agentWorkService.complete(name, queued.getId(), true, "done", null);
        org.assertj.core.api.Assertions.assertThat(
                executionService.getJobExecution(queued.getId()).getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
        SecurityContextHolder.getContext().setAuthentication(viewer);
    }

    /**
     * Other tests may have left older queued work this agent is allowed to take.
     * Pin those jobs away for the duration of the claim, then restore them.
     */
    private JobExecution claimThisJob(String agentName, Long agentId, Long executionId) {
        java.util.Map<Long, String> parked = new java.util.LinkedHashMap<>();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            for (int attempt = 0; attempt < 40; attempt++) {
                var next = agentWorkService.claimNext(agentName);
                org.assertj.core.api.Assertions.assertThat(next)
                        .as("queued execution %s is claimable", executionId)
                        .isPresent();
                if (next.get().getId().equals(executionId)) {
                    return next.get();
                }
                Long otherId = next.get().getId();
                tx.executeWithoutResult(status -> {
                    JobExecution other = jobExecutions.findById(otherId).orElseThrow();
                    JobDefinition def = other.getJob();
                    parked.putIfAbsent(def.getId(), def.getPreferredAgent());
                    def.setPreferredAgent("parked-" + agentName);
                    other.setStatus(ExecutionStatus.QUEUED);
                    other.setAgent(null);
                    other.setStartedAt(null);
                });
                agentService.reconcileRunningJobs(agentId);
            }
            throw new AssertionError("Did not claim execution " + executionId);
        } finally {
            tx.executeWithoutResult(status -> parked.forEach((jobId, preferred) ->
                    jobDefinitions.findById(jobId).ifPresent(def -> def.setPreferredAgent(preferred))));
        }
    }
}
