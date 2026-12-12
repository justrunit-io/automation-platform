package com.enterprise.automation.service;

import com.enterprise.automation.domain.AgentPool;
import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.domain.ScheduleDefinition;
import com.enterprise.automation.domain.WorkflowDefinition;
import com.enterprise.automation.domain.WorkflowExecution;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkspaceMemberRole;
import com.enterprise.automation.repo.AgentPoolRepository;
import com.enterprise.automation.repo.DefinitionPlanRepository;
import com.enterprise.automation.repo.JobDefinitionRepository;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.repo.ScheduleDefinitionRepository;
import com.enterprise.automation.repo.WorkflowDefinitionRepository;
import com.enterprise.automation.repo.WorkflowExecutionRepository;
import com.enterprise.automation.repo.WorkspaceRepository;
import com.enterprise.automation.transfer.JobFile;
import com.enterprise.automation.transfer.PlanView;
import com.enterprise.automation.transfer.PlannedChange;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class DefinitionTransferServiceTest {

    @Autowired DefinitionTransferService transfer;
    @Autowired WorkspaceService workspaceService;
    @Autowired JobService jobService;
    @Autowired WorkflowService workflowService;
    @Autowired ScheduleService scheduleService;
    @Autowired AgentPoolService agentPoolService;
    @Autowired JobDefinitionRepository jobRepository;
    @Autowired JobExecutionRepository executionRepository;
    @Autowired WorkflowDefinitionRepository workflowRepository;
    @Autowired ScheduleDefinitionRepository scheduleRepository;
    @Autowired WorkflowExecutionRepository workflowExecutionRepository;
    @Autowired WorkspaceRepository workspaceRepository;
    @Autowired AgentPoolRepository poolRepository;
    @Autowired DefinitionPlanRepository planRepository;
    @Autowired ObjectMapper objectMapper;

    @Test
    void exportUsesSlugAndPoolName_andReimportMatches() throws Exception {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("Finance " + slug, slug);
        AgentPool pool = agentPoolService.create("Pool " + slug, "members join by name");
        workspaceService.assignAgentPool(workspace.getId(), pool.getId());
        job(workspace, "check-java-version", "java -version");

        String json = transfer.exportJson();
        assertThat(json).contains("justrunit-jobs");
        assertThat(json).contains(slug);
        assertThat(json).contains("Pool " + slug);
        assertThat(json).doesNotContain("\"id\" :");

        JobFile file = objectMapper.readValue(json, JobFile.class);
        assertThat(file.version()).isEqualTo(2);
        JobFile.WorkspaceBlock block = file.workspaces().stream()
                .filter(item -> slug.equals(item.slug()))
                .findFirst()
                .orElseThrow();
        assertThat(block.pool()).isEqualTo("Pool " + slug);
        assertThat(block.existed()).isTrue();
        assertThat(block.jobs()).singleElement().satisfies(item -> {
            assertThat(item.name()).isEqualTo("check-java-version");
            assertThat(item.payload()).isEqualTo("java -version");
            assertThat(item.preferredAgent()).isNull();
        });

        PlanView view = transfer.view(transfer.startImport(json).getId());
        assertThat(view.changes()).isEmpty();
    }

    @Test
    void exportRoundTripsAWorkflowAndScheduleWithoutFireTimes() throws Exception {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("Flow " + slug, slug);
        JobDefinition first = job(workspace, "check-java", "java -version");
        JobDefinition second = job(workspace, "load-file", "echo load");
        workflowService.create("nightly", "close", List.of(first.getId(), second.getId()), false, workspace.getId());
        scheduleService.create("nightly-run", "0 0 2 * * *", first.getId(), null, workspace.getId());

        String json = transfer.exportJson();
        assertThat(json).doesNotContain("lastFiredAt").doesNotContain("nextFireAt");
        JobFile.WorkspaceBlock block = objectMapper.readValue(json, JobFile.class).workspaces().stream()
                .filter(item -> slug.equals(item.slug()))
                .findFirst()
                .orElseThrow();
        assertThat(block.workflows()).singleElement().satisfies(workflow -> {
            assertThat(workflow.name()).isEqualTo("nightly");
            assertThat(workflow.steps()).hasSize(2);
            assertThat(workflow.steps().get(1).job()).isEqualTo("load-file");
            assertThat(workflow.steps().get(1).dependsOn()).isEqualTo("1");
            assertThat(workflow.steps().get(1).condition()).isEqualTo("ON_SUCCESS");
        });
        assertThat(block.schedules()).singleElement().satisfies(item -> {
            assertThat(item.name()).isEqualTo("nightly-run");
            assertThat(item.job()).isEqualTo("check-java");
            assertThat(item.enabled()).isTrue();
        });
        assertThat(transfer.view(transfer.startImport(json).getId()).changes()).isEmpty();
    }

    @Test
    void versionOneFileDoesNotRemoveWorkflowsOrSchedules() {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("Keep " + slug, slug);
        JobDefinition kept = job(workspace, "kept-job", "echo kept");
        workflowService.create("kept-flow", null, List.of(kept.getId()), false, workspace.getId());
        scheduleService.create("kept-cron", "0 0 3 * * *", kept.getId(), null, workspace.getId());

        PlanView view = transfer.view(transfer.startImport(
                file(slug, "Keep " + slug, null, "{\"name\":\"kept-job\",\"jobType\":\"COMMAND\",\"payload\":\"echo kept\"}")).getId());
        assertThat(view.changes()).noneMatch(change ->
                change.target().startsWith("workflow ") || change.target().startsWith("schedule "));
    }

    @Test
    void enabledScheduleChangesStartUnchecked_andADisabledChangeStartsChecked() {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("Cron " + slug, slug);
        JobDefinition kept = job(workspace, "check", "echo");
        workflowService.create("nightly", "old", List.of(kept.getId()), false, workspace.getId());
        workflowService.create("extra", null, List.of(kept.getId()), false, workspace.getId());
        scheduleService.create("live", "0 0 2 * * *", kept.getId(), null, workspace.getId());
        ScheduleDefinition paused = scheduleService.create("paused", "0 0 4 * * *", kept.getId(), null, workspace.getId());
        scheduleService.update(paused.getId(), null, null, null, null, false, false);

        String json = """
                {
                  "format": "justrunit-jobs",
                  "version": 2,
                  "workspaces": [{
                    "slug": "%s",
                    "name": "Cron %s",
                    "jobs": [{"name": "check", "jobType": "COMMAND", "payload": "echo"}],
                    "workflows": [{
                      "name": "nightly",
                      "description": "new",
                      "steps": [{"order": 1, "job": "check", "condition": "ALWAYS"}]
                    }],
                    "schedules": [
                      {"name": "live", "cron": "0 0 5 * * *", "enabled": true, "job": "check"},
                      {"name": "paused", "cron": "0 0 6 * * *", "enabled": false, "job": "check"},
                      {"name": "fresh", "cron": "0 15 1 * * *", "enabled": true, "job": "check"}
                    ]
                  }]
                }
                """.formatted(slug, slug);
        PlanView view = transfer.view(transfer.startImport(json).getId());
        assertThat(find(view, "UPDATE", "workflow nightly").selectedByDefault()).isTrue();
        assertThat(find(view, "UPDATE", "workflow nightly").detail()).contains("old").contains("new");
        assertThat(find(view, "REMOVE", "workflow extra").selectedByDefault()).isFalse();
        assertThat(find(view, "UPDATE", "schedule live").selectedByDefault()).isFalse();
        assertThat(find(view, "UPDATE", "schedule live").detail()).contains("0 0 2 * * *").contains("0 0 5 * * *");
        assertThat(find(view, "UPDATE", "schedule paused").selectedByDefault()).isTrue();
        assertThat(find(view, "ADD", "schedule fresh").selectedByDefault()).isFalse();

        transfer.apply(view.planId(), Set.of(
                find(view, "UPDATE", "workflow nightly").id(),
                find(view, "UPDATE", "schedule paused").id()));

        assertThat(workflowRepository.findByNameAndWorkspaceId("nightly", workspace.getId()).orElseThrow().getDescription())
                .isEqualTo("new");
        assertThat(workflowRepository.findByNameAndWorkspaceId("extra", workspace.getId())).isPresent();
        assertThat(scheduleRepository.findByNameAndWorkspaceId("live", workspace.getId()).orElseThrow().getCronExpression())
                .isEqualTo("0 0 2 * * *");
        ScheduleDefinition pausedNow = scheduleRepository.findByNameAndWorkspaceId("paused", workspace.getId()).orElseThrow();
        assertThat(pausedNow.getCronExpression()).isEqualTo("0 0 6 * * *");
        assertThat(pausedNow.isEnabled()).isFalse();
        assertThat(scheduleRepository.findByNameAndWorkspaceId("fresh", workspace.getId())).isEmpty();
    }

    @Test
    void removingAWorkflowDeletesItsRunsAndRestoreDoesNotBringThemBack() {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("Runs " + slug, slug);
        JobDefinition kept = job(workspace, "check", "echo");
        WorkflowDefinition workflow = workflowService.create(
                "nightly", null, List.of(kept.getId()), false, workspace.getId());
        scheduleService.create("starts-flow", "0 30 1 * * *", null, workflow.getId(), workspace.getId());
        JobExecution execution = new JobExecution();
        execution.setJob(kept);
        execution.setStatus(ExecutionStatus.SUCCESS);
        execution.setWorkspaceId(workspace.getId());
        Long executionId = executionRepository.save(execution).getId();
        WorkflowExecution run = new WorkflowExecution();
        run.setWorkflow(workflow);
        run.setStatus(ExecutionStatus.SUCCESS);
        run.setWorkspaceId(workspace.getId());
        Long runId = workflowExecutionRepository.save(run).getId();

        String json = """
                {
                  "format": "justrunit-jobs",
                  "version": 2,
                  "workspaces": [{
                    "slug": "%s",
                    "name": "Runs %s",
                    "jobs": [{"name": "check", "jobType": "COMMAND", "payload": "echo"}],
                    "workflows": [],
                    "schedules": []
                  }]
                }
                """.formatted(slug, slug);
        PlanView view = transfer.view(transfer.startImport(json).getId());
        PlannedChange removeWorkflow = find(view, "REMOVE", "workflow nightly");
        PlannedChange removeSchedule = find(view, "REMOVE", "schedule starts-flow");
        assertThat(removeWorkflow.selectedByDefault()).isFalse();
        assertThat(removeSchedule.selectedByDefault()).isFalse();
        assertThat(removeWorkflow.detail()).contains("Job history is kept");

        Long snapshotId = transfer.apply(view.planId(), Set.of(removeWorkflow.id()));
        assertThat(workflowRepository.findByNameAndWorkspaceId("nightly", workspace.getId())).isEmpty();
        assertThat(scheduleRepository.findByNameAndWorkspaceId("starts-flow", workspace.getId())).isEmpty();
        assertThat(workflowExecutionRepository.findById(runId)).isEmpty();
        assertThat(executionRepository.findById(executionId)).isPresent();
        assertThat(jobRepository.findByNameAndWorkspaceId("check", workspace.getId())).isPresent();

        PlanView restoreView = transfer.view(transfer.startRestore(snapshotId).getId());
        assertThat(find(restoreView, "ADD", "workflow nightly").selectedByDefault()).isTrue();
        assertThat(find(restoreView, "ADD", "schedule starts-flow").selectedByDefault()).isTrue();
        transfer.apply(restoreView.planId(), selected(restoreView));

        assertThat(workflowRepository.findByNameAndWorkspaceId("nightly", workspace.getId())).isPresent();
        assertThat(scheduleRepository.findByNameAndWorkspaceId("starts-flow", workspace.getId())).isPresent();
        assertThat(workflowExecutionRepository.findById(runId)).isEmpty();
        assertThat(executionRepository.findById(executionId)).isPresent();
    }

    @Test
    void rejectsAScheduleThatCannotFireAndAStepJobMissingFromTheFile() {
        String slug = slug();
        workspaceService.createGroup("Bad " + slug, slug);
        String jobs = "{\"name\":\"check\",\"jobType\":\"NOOP\"}";
        assertThatThrownBy(() -> transfer.startImport("""
                {"format":"justrunit-jobs","version":2,"workspaces":[{
                  "slug":"%s","name":"Bad %s","jobs":[%s],
                  "schedules":[{"name":"soon","cron":"not a cron","enabled":true,"job":"check"}]
                }]}
                """.formatted(slug, slug, jobs)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("invalid cron");
        assertThatThrownBy(() -> transfer.startImport("""
                {"format":"justrunit-jobs","version":2,"workspaces":[{
                  "slug":"%s","name":"Bad %s","jobs":[%s],
                  "workflows":[{"name":"nightly","steps":[{"order":1,"job":"missing"}]}]
                }]}
                """.formatted(slug, slug, jobs)))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("not in this workspace");
        assertThatThrownBy(() -> transfer.startImport(
                "{\"format\":\"justrunit-jobs\",\"version\":3,\"workspaces\":[]}"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("version 1 or 2");
    }

    @Test
    void applyCheckedLines_leavesUncheckedRemoval_andRestorePutsTheJobsBack() {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("Batch " + slug, slug);
        AgentPool pool = agentPoolService.create("Keep " + slug, null);
        workspaceService.assignAgentPool(workspace.getId(), pool.getId());
        job(workspace, "kept-job", "echo kept");
        JobDefinition changed = job(workspace, "changed-job", "echo old");
        JobExecution execution = new JobExecution();
        execution.setJob(changed);
        execution.setStatus(ExecutionStatus.SUCCESS);
        execution.setWorkspaceId(workspace.getId());
        Long executionId = executionRepository.save(execution).getId();
        Workspace other = workspaceService.createGroup("Other " + slug, "other-" + slug);
        job(other, "untouched-job", "echo other");

        String json = """
                {
                  "format": "justrunit-jobs",
                  "version": 1,
                  "workspaces": [
                    {
                      "slug": "%s",
                      "name": "Batch renamed",
                      "pool": "%s",
                      "existed": false,
                      "jobs": [
                        {"name": "changed-job", "jobType": "COMMAND", "payload": "echo NEW", "description": "Case"},
                        {"name": "added-job", "jobType": "NOOP", "payload": "added"}
                      ]
                    }
                  ]
                }
                """.formatted(slug, "Keep " + slug);

        var plan = transfer.startImport(json);
        PlanView view = transfer.view(plan.getId());
        PlannedChange update = find(view, "UPDATE", "changed-job");
        PlannedChange add = find(view, "ADD", "added-job");
        PlannedChange remove = find(view, "REMOVE", "kept-job");
        assertThat(update.selectedByDefault()).isTrue();
        assertThat(update.detail()).contains("echo old").contains("echo NEW");
        assertThat(add.selectedByDefault()).isTrue();
        assertThat(remove.selectedByDefault()).isFalse();
        assertThat(view.changes())
                .noneMatch(change -> change.id().startsWith("workspace-delete\t"));

        Long snapshotId = transfer.apply(plan.getId(), Set.of(update.id(), add.id(), renameId(view, slug)));
        assertThat(planRepository.findById(plan.getId()).orElseThrow().getStatus()).isEqualTo("APPLIED");
        assertThat(planRepository.findById(plan.getId()).orElseThrow().getSnapshotId()).isEqualTo(snapshotId);
        assertThatThrownBy(() -> transfer.apply(plan.getId(), Set.of(update.id())))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("already applied");

        Workspace reloaded = workspaceRepository.findBySlug(slug).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("Batch renamed");
        assertThat(jobRepository.findByNameAndWorkspaceId("kept-job", reloaded.getId())).isPresent();
        assertThat(jobRepository.findByNameAndWorkspaceId("changed-job", reloaded.getId()).orElseThrow().getPayload())
                .isEqualTo("echo NEW");
        assertThat(jobRepository.findByNameAndWorkspaceId("added-job", reloaded.getId())).isPresent();
        assertThat(jobRepository.findByNameAndWorkspaceId("untouched-job", other.getId())).isPresent();
        assertThat(executionRepository.findById(executionId)).isPresent();

        PlanView restoreView = transfer.view(transfer.startRestore(snapshotId).getId());
        assertThat(restoreView.mode()).isEqualTo(DefinitionTransferService.MODE_RESTORE);
        PlannedChange revert = find(restoreView, "UPDATE", "changed-job");
        PlannedChange dropAdded = find(restoreView, "REMOVE", "added-job");
        assertThat(revert.selectedByDefault()).isTrue();
        assertThat(revert.detail()).contains("echo NEW").contains("echo old");
        assertThat(dropAdded.selectedByDefault()).isTrue();
        assertThat(find(restoreView, "WORKSPACE", "Batch " + slug).selectedByDefault()).isTrue();
        assertThat(restoreView.changes()).noneMatch(change -> "kept-job".equals(change.target()));

        transfer.apply(restoreView.planId(), selected(restoreView));

        Workspace restored = workspaceRepository.findBySlug(slug).orElseThrow();
        assertThat(restored.getName()).isEqualTo("Batch " + slug);
        assertThat(jobRepository.findByNameAndWorkspaceId("changed-job", restored.getId()).orElseThrow().getPayload())
                .isEqualTo("echo old");
        assertThat(jobRepository.findByNameAndWorkspaceId("changed-job", restored.getId()).orElseThrow().getDescription())
                .isNull();
        assertThat(jobRepository.findByNameAndWorkspaceId("added-job", restored.getId())).isEmpty();
        assertThat(jobRepository.findByNameAndWorkspaceId("kept-job", restored.getId())).isPresent();
        assertThat(executionRepository.findById(executionId)).isPresent();
    }

    @Test
    void confirmedRemovalDeletesHistory_andRestoreRecreatesTheJobWithoutIt() {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("History " + slug, slug);
        JobDefinition job = job(workspace, "gone-job", "echo gone");
        JobExecution execution = new JobExecution();
        execution.setJob(job);
        execution.setStatus(ExecutionStatus.SUCCESS);
        execution.setWorkspaceId(workspace.getId());
        Long executionId = executionRepository.save(execution).getId();

        var plan = transfer.startImport(file(slug, "History " + slug, null, ""));
        PlanView view = transfer.view(plan.getId());
        PlannedChange remove = find(view, "REMOVE", "gone-job");
        assertThat(remove.selectedByDefault()).isFalse();
        transfer.apply(plan.getId(), Set.of(remove.id()));

        assertThat(jobRepository.findByNameAndWorkspaceId("gone-job", workspace.getId())).isEmpty();
        assertThat(executionRepository.findById(executionId)).isEmpty();
        assertThat(planRepository.findById(plan.getId()).orElseThrow().getStatus()).isEqualTo("APPLIED");

        Long snapshotId = planRepository.findById(plan.getId()).orElseThrow().getSnapshotId();
        PlanView restoreView = transfer.view(transfer.startRestore(snapshotId).getId());
        PlannedChange addBack = find(restoreView, "ADD", "gone-job");
        assertThat(addBack.selectedByDefault()).isTrue();
        transfer.apply(restoreView.planId(), Set.of(addBack.id()));

        assertThat(jobRepository.findByNameAndWorkspaceId("gone-job", workspace.getId())).isPresent();
        assertThat(executionRepository.findById(executionId)).isEmpty();
    }

    @Test
    void restoreOfACreatedWorkspaceDeletesTheGroupAndLeavesTheNewPool() {
        String slug = slug();
        String json = """
                {
                  "format": "justrunit-jobs",
                  "version": 1,
                  "workspaces": [
                    {
                      "slug": "%s",
                      "name": "Created %s",
                      "pool": "Imported %s",
                      "jobs": [{"name": "ping", "jobType": "NOOP"}]
                    }
                  ]
                }
                """.formatted(slug, slug, slug);
        var plan = transfer.startImport(json);
        PlanView view = transfer.view(plan.getId());
        assertThat(view.changes()).anyMatch(change -> "POOL".equals(change.kind())
                && change.detail().contains("no members")
                && change.selectedByDefault());
        Long snapshotId = transfer.apply(plan.getId(), selected(view));

        Workspace created = workspaceService.get(workspaceRepository.findBySlug(slug).orElseThrow().getId());
        assertThat(created.getAgentPool().getName()).isEqualTo("Imported " + slug);
        workspaceService.addMember(created.getId(), "someone", WorkspaceMemberRole.MEMBER);

        PlanView restoreView = transfer.view(transfer.startRestore(snapshotId).getId());
        PlannedChange delete = restoreView.changes().stream()
                .filter(change -> change.id().startsWith("workspace-delete\t" + slug + "\t"))
                .findFirst()
                .orElseThrow();
        assertThat(delete.selectedByDefault()).isTrue();
        assertThat(delete.kind()).isEqualTo("REMOVE");
        assertThat(restoreView.changes()).hasSize(1);

        transfer.apply(restoreView.planId(), Set.of(delete.id()));
        assertThat(workspaceRepository.findBySlug(slug)).isEmpty();
        assertThat(poolRepository.findByNameIgnoreCase("Imported " + slug)).isPresent();
    }

    @Test
    void rejectsAPersonalSlugAnUnknownFormatAndAnEmptySelection() {
        Workspace personal = workspaceService.ensurePersonalWorkspace("file-person-" + System.nanoTime());
        assertThatThrownBy(() -> transfer.startImport(file(personal.getSlug(), personal.getName(), null,
                "{\"name\":\"x\",\"jobType\":\"NOOP\"}")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Personal workspace");
        assertThatThrownBy(() -> transfer.startImport(file("user-not-real", "Nope", null,
                "{\"name\":\"x\",\"jobType\":\"NOOP\"}")))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("reserved");
        assertThatThrownBy(() -> transfer.startImport("{\"format\":\"other\",\"version\":1,\"workspaces\":[]}"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("justrunit-jobs");
        assertThatThrownBy(() -> transfer.startImport("not-json"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("not valid JSON");

        String slug = slug();
        workspaceService.createGroup("Clear " + slug, slug);
        var plan = transfer.startImport(file(slug, "Clear " + slug, "Brand-new-" + slug,
                "{\"name\":\"only\",\"jobType\":\"NOOP\"}"));
        assertThatThrownBy(() -> transfer.apply(plan.getId(), Set.of()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Select at least one");
        assertThat(planRepository.findById(plan.getId()).orElseThrow().getStatus()).isEqualTo("PENDING");
    }

    @Test
    void clearingAPoolStartsUnchecked_andPayloadCaseIsAnUpdate() {
        String slug = slug();
        Workspace workspace = workspaceService.createGroup("Case " + slug, slug);
        AgentPool pool = agentPoolService.create("CasePool " + slug, null);
        workspaceService.assignAgentPool(workspace.getId(), pool.getId());
        job(workspace, "typed-job", "Echo");

        String json = """
                {
                  "format": "justrunit-jobs",
                  "version": 1,
                  "workspaces": [{
                    "slug": "%s",
                    "name": "Case %s",
                    "jobs": [{"name": "typed-job", "jobType": "command", "payload": "echo", "description": "a"}]
                  }]
                }
                """.formatted(slug, slug);
        PlanView view = transfer.view(transfer.startImport(json).getId());
        PlannedChange poolChange = view.changes().stream()
                .filter(change -> "POOL".equals(change.kind()) && slug.equals(change.workspace()))
                .findFirst()
                .orElseThrow();
        assertThat(poolChange.selectedByDefault()).isFalse();
        assertThat(poolChange.detail()).contains("any online agent");
        PlannedChange update = find(view, "UPDATE", "typed-job");
        assertThat(update.detail()).contains("Echo").contains("echo");
        assertThat(update.detail()).doesNotContain("type ");
    }

    @Test
    @WithMockUser(username = "operator", roles = "OPERATOR")
    void operatorCannotExport() {
        assertThatThrownBy(() -> transfer.exportJson())
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Admin only");
    }

    private static PlannedChange find(PlanView view, String kind, String target) {
        return view.changes().stream()
                .filter(change -> kind.equals(change.kind()) && target.equals(change.target()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(kind + " " + target + " missing from " + view.changes()));
    }

    private static String renameId(PlanView view, String slug) {
        return view.changes().stream()
                .map(PlannedChange::id)
                .filter(id -> id.startsWith("workspace-rename\t" + slug + "\t"))
                .findFirst()
                .orElseThrow();
    }

    private static Set<String> selected(PlanView view) {
        return view.changes().stream()
                .filter(PlannedChange::selectedByDefault)
                .map(PlannedChange::id)
                .collect(Collectors.toSet());
    }

    private JobDefinition job(Workspace workspace, String name, String payload) {
        JobDefinition job = new JobDefinition();
        job.setName(name);
        job.setJobType(JobType.COMMAND);
        job.setPayload(payload);
        return jobService.create(job, workspace.getId());
    }

    private static String slug() {
        return "file-" + Long.toUnsignedString(System.nanoTime(), 36);
    }

    private static String file(String slug, String name, String pool, String jobJson) {
        String poolJson = pool == null ? "" : ", \"pool\": \"" + pool + "\"";
        return """
                {"format":"justrunit-jobs","version":1,"workspaces":[{"slug":"%s","name":"%s"%s,"jobs":[%s]}]}
                """.formatted(slug, name, poolJson, jobJson);
    }
}
