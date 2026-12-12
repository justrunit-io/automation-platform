package com.enterprise.automation.engine;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.service.AgentService;
import com.enterprise.automation.service.ExecutionService;
import com.enterprise.automation.service.JobService;
import com.enterprise.automation.service.WorkflowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class WorkflowOrchestratorTest {

    @Autowired JobService jobService;
    @Autowired WorkflowService workflowService;
    @Autowired WorkflowOrchestrator orchestrator;
    @Autowired AutomationEngine engine;
    @Autowired AgentService agentService;
    @Autowired ExecutionService executionService;

    @BeforeEach
    void agents() {
        agentService.register("test-agent", "localhost", 10);
    }

    @Test
    void serialWorkflowCompletes() {
        JobDefinition a = job("wf-a-" + System.nanoTime());
        JobDefinition b = job("wf-b-" + System.nanoTime());
        WorkflowDefinition wf = workflowService.create("wf-" + System.nanoTime(), "test", List.of(a.getId(), b.getId()));

        WorkflowExecution we = orchestrator.startWorkflow(wf.getId(), "TEST");
        assertThat(we.getStatus()).isEqualTo(ExecutionStatus.RUNNING);

        // drive engine until workflow done (bounded)
        for (int i = 0; i < 20; i++) {
            engine.processQueuedJobs();
            orchestrator.advanceRunningWorkflows();
            WorkflowExecution current = executionService.getWorkflowExecution(we.getId());
            if (current.getStatus() == ExecutionStatus.SUCCESS || current.getStatus() == ExecutionStatus.FAILED) {
                assertThat(current.getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
                return;
            }
        }
        throw new AssertionError("Workflow did not complete in time");
    }

    private JobDefinition job(String name) {
        JobDefinition j = new JobDefinition();
        j.setName(name);
        j.setJobType(JobType.NOOP);
        j.setPayload("ok");
        return jobService.create(j);
    }
}
