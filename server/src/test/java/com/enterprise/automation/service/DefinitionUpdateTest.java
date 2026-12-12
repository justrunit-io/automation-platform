package com.enterprise.automation.service;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.repo.AuditEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DefinitionUpdateTest {

    @Autowired JobService jobService;
    @Autowired WorkflowService workflowService;
    @Autowired ScheduleService scheduleService;
    @Autowired AuditEventRepository auditEvents;

    @Test
    void updateJobWorkflowAndSchedule() {
        JobDefinition j1 = new JobDefinition();
        j1.setName("edit-job-a-" + System.nanoTime());
        j1.setJobType(JobType.NOOP);
        j1.setPayload("a");
        j1.setEnabled(true);
        j1 = jobService.create(j1);

        JobDefinition j2 = new JobDefinition();
        j2.setName("edit-job-b-" + System.nanoTime());
        j2.setJobType(JobType.COMMAND);
        j2.setPayload("echo hi");
        j2.setEnabled(true);
        j2 = jobService.create(j2);

        JobDefinition patch = new JobDefinition();
        patch.setName(j1.getName());
        patch.setDescription("updated desc");
        patch.setJobType(JobType.COMMAND);
        patch.setPayload("echo updated");
        patch.setEnabled(false);
        patch.setMaxRetries(2);
        patch.setTimeoutSeconds(60);
        patch.setMaxConcurrent(3);
        JobDefinition updatedJob = jobService.update(j1.getId(), patch);
        assertThat(updatedJob.getDescription()).isEqualTo("updated desc");
        assertThat(updatedJob.getJobType()).isEqualTo(JobType.COMMAND);
        assertThat(updatedJob.getPayload()).isEqualTo("echo updated");
        assertThat(updatedJob.isEnabled()).isFalse();
        assertThat(updatedJob.getMaxRetries()).isEqualTo(2);

        WorkflowDefinition wf = workflowService.create(
                "edit-wf-" + System.nanoTime(), "orig", List.of(j1.getId()));
        assertThat(wf.getSteps()).hasSize(1);
        WorkflowDefinition updatedWf = workflowService.update(
                wf.getId(), wf.getName(), "new desc", true, List.of(j1.getId(), j2.getId()), false);
        assertThat(updatedWf.getDescription()).isEqualTo("new desc");
        assertThat(updatedWf.getSteps()).hasSize(2);
        assertThat(updatedWf.getSteps().get(1).getJob().getId()).isEqualTo(j2.getId());
        assertThat(updatedWf.getSteps().get(1).getStepCondition())
                .isEqualTo(com.enterprise.automation.domain.StepCondition.ON_SUCCESS);

        WorkflowDefinition cont = workflowService.create(
                "edit-wf-cont-" + System.nanoTime(), "cont", List.of(j1.getId(), j2.getId()), true);
        assertThat(cont.getSteps().get(1).getStepCondition())
                .isEqualTo(com.enterprise.automation.domain.StepCondition.ALWAYS);
        assertThat(workflowService.isContinueOnFailure(cont)).isTrue();
        assertThat(workflowService.isContinueOnFailure(updatedWf)).isFalse();

        ScheduleDefinition schedule = scheduleService.create(
                "edit-sched-" + System.nanoTime(), "0 */10 * * * *", j1.getId(), null);
        ScheduleDefinition updatedSched = scheduleService.update(
                schedule.getId(), schedule.getName(), "0 */15 * * * *", null, updatedWf.getId(), true, false);
        assertThat(updatedSched.getCronExpression()).isEqualTo("0 */15 * * * *");
        assertThat(updatedSched.getJob()).isNull();
        assertThat(updatedSched.getWorkflow().getId()).isEqualTo(updatedWf.getId());
        assertThat(updatedSched.isEnabled()).isFalse();
        assertThat(updatedSched.getNextFireAt()).isNull();

        List<AuditEvent> jobEvents = auditEvents.findByEntityTypeAndEntityIdOrderByIdDesc(
                "JobDefinition", updatedJob.getId());
        assertThat(jobEvents).hasSize(2);
        assertThat(jobEvents.get(0).getAction()).isEqualTo("UPDATE");
        assertThat(jobEvents.get(0).getChanges())
                .contains("payload: \"a\" -> \"echo updated\"")
                .contains("type: \"NOOP\" -> \"COMMAND\"")
                .contains("enabled: \"true\" -> \"false\"")
                .contains("retries: \"0\" -> \"2\"")
                .doesNotContain("name:");
        assertThat(jobEvents.get(0).getWorkspaceId()).isEqualTo(updatedJob.getWorkspace().getId());
        assertThat(jobEvents.get(1).getAction()).isEqualTo("CREATE");
        assertThat(jobEvents.get(1).getChanges()).contains("name: " + j1.getName());

        List<AuditEvent> workflowEvents = auditEvents.findByEntityTypeAndEntityIdOrderByIdDesc(
                "WorkflowDefinition", updatedWf.getId());
        assertThat(workflowEvents.get(0).getAction()).isEqualTo("UPDATE");
        assertThat(workflowEvents.get(0).getChanges())
                .contains("steps: \"" + j1.getName() + "\" -> \"" + j1.getName() + " > " + j2.getName() + "\"")
                .contains("description: \"orig\" -> \"new desc\"");

        List<AuditEvent> scheduleEvents = auditEvents.findByEntityTypeAndEntityIdOrderByIdDesc(
                "ScheduleDefinition", updatedSched.getId());
        assertThat(scheduleEvents.get(0).getAction()).isEqualTo("UPDATE");
        assertThat(scheduleEvents.get(0).getChanges())
                .contains("cron: \"0 */10 * * * *\" -> \"0 */15 * * * *\"")
                .contains("enabled: \"true\" -> \"false\"")
                .contains("job: \"" + j1.getName() + "\" -> \"\"")
                .contains(updatedWf.getName());
    }
}
