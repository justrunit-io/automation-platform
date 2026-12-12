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
class WorkflowRestartTest {

    @Autowired JobService jobService;
    @Autowired WorkflowService workflowService;
    @Autowired WorkflowOrchestrator orchestrator;
    @Autowired AutomationEngine engine;
    @Autowired AgentService agentService;
    @Autowired ExecutionService executionService;

    @BeforeEach
    void agents() {
        agentService.register("restart-agent", "localhost", 10);
    }

    @Test
    void restartFromFailedStepSucceeds() {
        JobDefinition ok1 = job("rs-ok1-" + System.nanoTime(), "ok");
        JobDefinition fail = job("rs-fail-" + System.nanoTime(), "please fail");
        fail.setJobType(JobType.COMMAND);
        fail.setPayload("fail now");
        fail = jobService.update(fail.getId(), fail);
        JobDefinition ok2 = job("rs-ok2-" + System.nanoTime(), "ok");

        // recreate fail properly
        JobDefinition failJob = new JobDefinition();
        failJob.setName("rs-fail2-" + System.nanoTime());
        failJob.setJobType(JobType.COMMAND);
        failJob.setPayload("fail this");
        failJob.setMaxRetries(0);
        failJob = jobService.create(failJob);

        WorkflowDefinition wf = workflowService.create(
                "rs-wf-" + System.nanoTime(), "restart test",
                List.of(ok1.getId(), failJob.getId(), ok2.getId()));

        WorkflowExecution we = orchestrator.startWorkflow(wf.getId(), "TEST");
        for (int i = 0; i < 30; i++) {
            engine.processQueuedJobs();
            orchestrator.advanceRunningWorkflows();
            we = executionService.getWorkflowExecution(we.getId());
            if (we.getStatus() == ExecutionStatus.FAILED || we.getStatus() == ExecutionStatus.SUCCESS) {
                break;
            }
        }
        assertThat(we.getStatus()).isEqualTo(ExecutionStatus.FAILED);

        // Fix the failing job definition so restart can succeed
        failJob.setJobType(JobType.NOOP);
        failJob.setPayload("fixed");
        jobService.update(failJob.getId(), failJob);

        we = orchestrator.restartFromStep(we.getId(), 2);
        assertThat(we.getStatus()).isEqualTo(ExecutionStatus.RUNNING);

        for (int i = 0; i < 40; i++) {
            engine.processQueuedJobs();
            orchestrator.advanceRunningWorkflows();
            we = executionService.getWorkflowExecution(we.getId());
            if (we.getStatus() == ExecutionStatus.SUCCESS || we.getStatus() == ExecutionStatus.FAILED) {
                break;
            }
        }
        assertThat(we.getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
    }

    private JobDefinition job(String name, String payload) {
        JobDefinition j = new JobDefinition();
        j.setName(name);
        j.setJobType(JobType.NOOP);
        j.setPayload(payload);
        j.setMaxRetries(0);
        return jobService.create(j);
    }
}
