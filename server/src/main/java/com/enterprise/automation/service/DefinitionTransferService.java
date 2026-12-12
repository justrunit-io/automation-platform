package com.enterprise.automation.service;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.repo.*;
import com.enterprise.automation.security.WorkspaceAccess;
import com.enterprise.automation.transfer.JobFile;
import com.enterprise.automation.transfer.PlanView;
import com.enterprise.automation.transfer.PlannedChange;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class DefinitionTransferService {

    public static final String MODE_IMPORT = "IMPORT";
    public static final String MODE_RESTORE = "RESTORE";
    private static final int MAX_DOCUMENT_CHARS = 1_000_000;

    private final ObjectMapper objectMapper;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMemberRepository memberRepository;
    private final JobDefinitionRepository jobRepository;
    private final WorkflowDefinitionRepository workflowRepository;
    private final ScheduleDefinitionRepository scheduleRepository;
    private final WorkflowExecutionRepository workflowExecutionRepository;
    private final AgentPoolRepository poolRepository;
    private final DefinitionPlanRepository planRepository;
    private final DefinitionSnapshotRepository snapshotRepository;
    private final WorkspaceService workspaceService;
    private final AgentPoolService agentPoolService;
    private final JobService jobService;
    private final AuditService auditService;
    private final WorkspaceAccess workspaceAccess;

    public DefinitionTransferService(ObjectMapper objectMapper,
                                     WorkspaceRepository workspaceRepository,
                                     WorkspaceMemberRepository memberRepository,
                                     JobDefinitionRepository jobRepository,
                                     WorkflowDefinitionRepository workflowRepository,
                                     ScheduleDefinitionRepository scheduleRepository,
                                     WorkflowExecutionRepository workflowExecutionRepository,
                                     AgentPoolRepository poolRepository,
                                     DefinitionPlanRepository planRepository,
                                     DefinitionSnapshotRepository snapshotRepository,
                                     WorkspaceService workspaceService,
                                     AgentPoolService agentPoolService,
                                     JobService jobService,
                                     AuditService auditService,
                                     WorkspaceAccess workspaceAccess) {
        this.objectMapper = objectMapper;
        this.workspaceRepository = workspaceRepository;
        this.memberRepository = memberRepository;
        this.jobRepository = jobRepository;
        this.workflowRepository = workflowRepository;
        this.scheduleRepository = scheduleRepository;
        this.workflowExecutionRepository = workflowExecutionRepository;
        this.poolRepository = poolRepository;
        this.planRepository = planRepository;
        this.snapshotRepository = snapshotRepository;
        this.workspaceService = workspaceService;
        this.agentPoolService = agentPoolService;
        this.jobService = jobService;
        this.auditService = auditService;
        this.workspaceAccess = workspaceAccess;
    }

    @Transactional(readOnly = true)
    public String exportJson() {
        requireAdmin();
        return write(captureExport());
    }

    @Transactional(readOnly = true)
    public List<DefinitionSnapshot> history() {
        requireAdmin();
        return snapshotRepository.findTop20ByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public DefinitionSnapshot snapshot(Long id) {
        requireAdmin();
        return snapshotRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Snapshot not found"));
    }

    @Transactional
    public DefinitionPlan startImport(String json) {
        requireAdmin();
        JobFile file = parse(json);
        List<String> errors = validate(file);
        if (!errors.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join(" ", errors));
        }
        return storePlan(MODE_IMPORT, write(file));
    }

    @Transactional
    public DefinitionPlan startRestore(Long snapshotId) {
        requireAdmin();
        DefinitionSnapshot snapshot = snapshot(snapshotId);
        parse(snapshot.getDocumentJson());
        return storePlan(MODE_RESTORE, snapshot.getDocumentJson());
    }

    @Transactional(readOnly = true)
    public PlanView view(Long planId) {
        requireAdmin();
        DefinitionPlan plan = requirePending(planId);
        JobFile file = parse(plan.getFileJson());
        List<String> errors = validate(file);
        List<PlannedChange> changes = errors.isEmpty() ? plan(file, plan.getMode()) : List.of();
        return new PlanView(plan.getId(), plan.getMode(), changes, errors);
    }

    /**
     * Applies the checked lines. Saves a snapshot of those workspaces first so the apply can be restored.
     *
     * @return the snapshot id
     */
    @Transactional
    public Long apply(Long planId, Set<String> selectedIds) {
        requireAdmin();
        DefinitionPlan plan = requirePending(planId);
        JobFile file = parse(plan.getFileJson());
        List<String> errors = validate(file);
        if (!errors.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join(" ", errors));
        }
        List<PlannedChange> changes = plan(file, plan.getMode());
        Set<String> known = new HashSet<>();
        for (PlannedChange change : changes) {
            known.add(change.id());
        }
        Set<String> chosen = new HashSet<>();
        if (selectedIds != null) {
            for (String id : selectedIds) {
                if (known.contains(id)) {
                    chosen.add(id);
                }
            }
        }
        if (chosen.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select at least one change to apply");
        }

        DefinitionSnapshot snapshot = saveSnapshot(file);
        Set<String> deletedWorkspaces = new HashSet<>();
        for (JobFile.WorkspaceBlock block : file.workspaces()) {
            String slug = slug(block.slug());
            if (chosen.contains(changeId("workspace-delete", slug, ""))) {
                Workspace workspace = workspaceRepository.findBySlug(slug).orElse(null);
                if (workspace != null && workspace.getType() == WorkspaceType.GROUP) {
                    workspaceService.deleteGroup(workspace.getId());
                    deletedWorkspaces.add(slug);
                }
            }
        }
        for (JobFile.WorkspaceBlock block : file.workspaces()) {
            String slug = slug(block.slug());
            if (deletedWorkspaces.contains(slug)) {
                continue;
            }
            Workspace workspace = workspaceRepository.findBySlug(slug).orElse(null);
            if (workspace == null && chosen.contains(changeId("workspace-create", slug, ""))) {
                workspace = workspaceService.createGroup(block.name().trim(), slug);
            }
            if (workspace == null) {
                continue;
            }
            if (chosen.contains(changeId("workspace-rename", slug, ""))) {
                workspaceService.rename(workspace.getId(), block.name().trim());
            }
            if (chosen.contains(changeId("pool", slug, ""))) {
                assignPool(workspace.getId(), block.pool());
            }
            Map<String, JobDefinition> current = jobsByName(workspace.getId());
            for (JobFile.JobBlock job : block.jobs()) {
                String name = job.name().trim();
                if (!chosen.contains(changeId("add", slug, name)) || current.containsKey(name)) {
                    continue;
                }
                jobService.create(toJob(job), workspace.getId());
            }
            current = jobsByName(workspace.getId());
            for (JobFile.JobBlock job : block.jobs()) {
                String name = job.name().trim();
                JobDefinition existing = current.get(name);
                if (existing != null && chosen.contains(changeId("update", slug, name))) {
                    jobService.update(existing.getId(), toJob(job));
                }
            }
            if (block.workflows() != null) {
                applyWorkflows(workspace, block, chosen);
            }
            if (block.schedules() != null) {
                applySchedules(workspace, block, chosen);
                for (ScheduleDefinition existing : new ArrayList<>(schedulesByName(workspace.getId()).values())) {
                    if (chosen.contains(changeId("schedule-remove", slug, existing.getName()))) {
                        deleteSchedule(existing.getId());
                    }
                }
            }
            if (block.workflows() != null) {
                for (WorkflowDefinition existing : new ArrayList<>(workflowsByName(workspace.getId()).values())) {
                    if (chosen.contains(changeId("workflow-remove", slug, existing.getName()))) {
                        deleteWorkflow(existing.getId());
                    }
                }
            }
            for (JobDefinition existing : new ArrayList<>(jobsByName(workspace.getId()).values())) {
                if (chosen.contains(changeId("remove", slug, existing.getName()))) {
                    jobService.delete(existing.getId());
                }
            }
        }
        plan.setStatus("APPLIED");
        plan.setSnapshotId(snapshot.getId());
        // Deletes clear the persistence context, which detaches this plan row.
        planRepository.save(plan);
        auditService.record("APPLY", "DefinitionSnapshot", snapshot.getId(),
                plan.getMode() + " plan " + plan.getId() + " (" + chosen.size() + " changes)");
        return snapshot.getId();
    }

    private DefinitionPlan storePlan(String mode, String json) {
        DefinitionPlan plan = new DefinitionPlan();
        plan.setMode(mode);
        plan.setStatus("PENDING");
        plan.setActor(workspaceAccess.actorName());
        plan.setFileJson(json);
        plan.setCreatedAt(Instant.now());
        return planRepository.save(plan);
    }

    private DefinitionSnapshot saveSnapshot(JobFile incoming) {
        List<String> slugs = new ArrayList<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (JobFile.WorkspaceBlock block : incoming.workspaces()) {
            String slug = slug(block.slug());
            slugs.add(slug);
            names.put(slug, block.name());
        }
        DefinitionSnapshot snapshot = new DefinitionSnapshot();
        snapshot.setActor(workspaceAccess.actorName());
        snapshot.setCreatedAt(Instant.now());
        snapshot.setLabel(limitLabel("Before apply: " + String.join(", ", slugs)));
        snapshot.setDocumentJson(write(captureSlugs(slugs, names)));
        DefinitionSnapshot saved = snapshotRepository.save(snapshot);
        auditService.record("SNAPSHOT", "DefinitionSnapshot", saved.getId(), saved.getLabel());
        return saved;
    }

    private JobFile captureExport() {
        List<Workspace> spaces = new ArrayList<>(workspaceRepository.findByTypeOrderByNameAsc(WorkspaceType.GROUP));
        workspaceRepository.findByType(WorkspaceType.PLATFORM).ifPresent(spaces::add);
        List<JobFile.WorkspaceBlock> blocks = new ArrayList<>();
        for (Workspace workspace : spaces) {
            workspaceService.prepareForView(workspace);
            JobFile.WorkspaceBlock block = blockFrom(workspace, true);
            if (block.jobs().isEmpty() && block.workflows().isEmpty() && block.schedules().isEmpty()
                    && block.pool() == null) {
                continue;
            }
            blocks.add(block);
        }
        blocks.sort((a, b) -> a.slug().compareTo(b.slug()));
        return new JobFile(JobFile.FORMAT, JobFile.VERSION, Instant.now().toString(), blocks);
    }

    private JobFile captureSlugs(List<String> slugs, Map<String, String> names) {
        List<JobFile.WorkspaceBlock> blocks = new ArrayList<>();
        for (String slug : slugs) {
            Workspace workspace = workspaceRepository.findBySlug(slug).orElse(null);
            if (workspace == null) {
                blocks.add(new JobFile.WorkspaceBlock(
                        slug, names.get(slug), null, false, List.of(), List.of(), List.of()));
                continue;
            }
            workspaceService.prepareForView(workspace);
            blocks.add(blockFrom(workspace, true));
        }
        return new JobFile(JobFile.FORMAT, JobFile.VERSION, Instant.now().toString(), blocks);
    }

    private JobFile.WorkspaceBlock blockFrom(Workspace workspace, boolean existed) {
        String pool = workspace.getAgentPool() == null ? null : workspace.getAgentPool().getName();
        List<JobFile.JobBlock> jobs = new ArrayList<>();
        for (JobDefinition job : jobRepository.findByWorkspace_IdOrderByNameAsc(workspace.getId())) {
            jobs.add(new JobFile.JobBlock(
                    job.getName(),
                    job.getDescription(),
                    job.getJobType().name(),
                    job.getPayload(),
                    job.getPreferredAgent(),
                    job.isEnabled(),
                    job.getMaxRetries(),
                    job.getTimeoutSeconds(),
                    job.getMaxConcurrent()));
        }
        List<JobFile.WorkflowBlock> workflows = new ArrayList<>();
        for (WorkflowDefinition workflow : workflowRepository.findByWorkspace_IdOrderByNameAsc(workspace.getId())) {
            List<JobFile.StepBlock> steps = new ArrayList<>();
            for (WorkflowStep step : workflow.getSteps()) {
                steps.add(new JobFile.StepBlock(
                        step.getStepOrder(),
                        step.getJob() == null ? null : step.getJob().getName(),
                        step.getDependsOnOrders(),
                        step.isParallelGroup(),
                        step.getStepCondition() == null ? StepCondition.ALWAYS.name() : step.getStepCondition().name(),
                        step.getConditionExpression()));
            }
            steps.sort(Comparator.comparing(step -> step.order() == null ? 0 : step.order()));
            workflows.add(new JobFile.WorkflowBlock(
                    workflow.getName(), workflow.getDescription(), workflow.isEnabled(), steps));
        }
        List<JobFile.ScheduleBlock> schedules = new ArrayList<>();
        for (ScheduleDefinition schedule : scheduleRepository.findByWorkspace_IdOrderByNameAsc(workspace.getId())) {
            schedules.add(new JobFile.ScheduleBlock(
                    schedule.getName(),
                    schedule.getCronExpression(),
                    schedule.isEnabled(),
                    schedule.getJob() == null ? null : schedule.getJob().getName(),
                    schedule.getWorkflow() == null ? null : schedule.getWorkflow().getName()));
        }
        return new JobFile.WorkspaceBlock(
                workspace.getSlug(), workspace.getName(), pool, existed, jobs, workflows, schedules);
    }

    private List<PlannedChange> plan(JobFile file, String mode) {
        boolean restore = MODE_RESTORE.equals(mode);
        List<PlannedChange> changes = new ArrayList<>();
        for (JobFile.WorkspaceBlock block : file.workspaces()) {
            String slug = slug(block.slug());
            Workspace workspace = workspaceRepository.findBySlug(slug).orElse(null);
            if (restore && Boolean.FALSE.equals(block.existed())) {
                if (workspace != null && workspace.getType() == WorkspaceType.GROUP) {
                    int members = memberRepository.findByWorkspaceIdOrderByUsernameAsc(workspace.getId()).size();
                    int jobs = jobRepository.findByWorkspace_IdOrderByNameAsc(workspace.getId()).size();
                    changes.add(new PlannedChange(
                            changeId("workspace-delete", slug, ""),
                            "REMOVE",
                            slug,
                            workspace.getName(),
                            "Remove this group. It was not in the saved snapshot. "
                                    + jobs + " job(s) and " + members
                                    + " member(s) go with it, including run history.",
                            true));
                }
                continue;
            }
            if (workspace == null) {
                if (!WorkspaceService.PLATFORM_SLUG.equals(slug)) {
                    changes.add(new PlannedChange(
                            changeId("workspace-create", slug, ""),
                            "WORKSPACE",
                            slug,
                            block.name().trim(),
                            "Create group " + block.name().trim(),
                            true));
                }
            } else if (!workspace.getName().equals(block.name().trim())) {
                changes.add(new PlannedChange(
                        changeId("workspace-rename", slug, ""),
                        "WORKSPACE",
                        slug,
                        block.name().trim(),
                        "Rename \"" + workspace.getName() + "\" to \"" + block.name().trim() + "\"",
                        true));
            }
            String wantedPool = blankToNull(block.pool());
            String currentPool = null;
            if (workspace != null) {
                workspaceService.prepareForView(workspace);
                currentPool = workspace.getAgentPool() == null ? null : workspace.getAgentPool().getName();
            }
            if (!sameText(wantedPool, currentPool)) {
                boolean clearing = wantedPool == null;
                String detail = clearing
                        ? "Clear the agent pool. Jobs without a preferred agent can run on any online agent."
                        : (poolRepository.findByNameIgnoreCase(wantedPool).isEmpty()
                        ? "Create pool \"" + wantedPool + "\" with no members and assign it."
                        : "Assign pool \"" + wantedPool + "\".");
                changes.add(new PlannedChange(
                        changeId("pool", slug, ""),
                        "POOL",
                        slug,
                        wantedPool == null ? "any online agent" : wantedPool,
                        detail,
                        restore || !clearing));
            }
            Map<String, JobDefinition> current = workspace == null
                    ? Map.of()
                    : jobsByName(workspace.getId());
            Set<String> wanted = new HashSet<>();
            for (JobFile.JobBlock job : block.jobs()) {
                String name = job.name().trim();
                wanted.add(name);
                JobDefinition existing = current.get(name);
                if (existing == null) {
                    changes.add(new PlannedChange(
                            changeId("add", slug, name),
                            "ADD",
                            slug,
                            name,
                            describeNew(job),
                            true));
                } else {
                    List<String> fields = fieldDiffs(existing, job);
                    if (!fields.isEmpty()) {
                        changes.add(new PlannedChange(
                                changeId("update", slug, name),
                                "UPDATE",
                                slug,
                                name,
                                String.join("; ", fields),
                                true));
                    }
                }
            }
            for (JobDefinition existing : current.values()) {
                if (!wanted.contains(existing.getName())) {
                    changes.add(new PlannedChange(
                            changeId("remove", slug, existing.getName()),
                            "REMOVE",
                            slug,
                            existing.getName(),
                            "Not in the file. Removing it deletes its run history, schedules, and workflow steps.",
                            restore));
                }
            }
            planWorkflows(changes, block, workspace, slug, restore);
            planSchedules(changes, block, workspace, slug, restore);
        }
        return changes;
    }

    private List<String> validate(JobFile file) {
        List<String> errors = new ArrayList<>();
        if (file == null || !JobFile.FORMAT.equals(file.format()) || file.version() == null
                || (file.version() != 1 && file.version() != JobFile.VERSION)) {
            errors.add("File must be format justrunit-jobs version 1 or 2.");
            return errors;
        }
        if (file.workspaces().isEmpty()) {
            errors.add("File has no workspaces.");
        }
        Set<String> slugs = new HashSet<>();
        int jobs = 0;
        int workflows = 0;
        int schedules = 0;
        for (JobFile.WorkspaceBlock block : file.workspaces()) {
            String slug = slug(block.slug());
            if (!StringUtils.hasText(slug) || slug.length() > 255 || !slug.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
                errors.add("Workspace slug is missing or not a lowercase name.");
                continue;
            }
            if (!slugs.add(slug)) {
                errors.add("Workspace " + slug + " is listed twice.");
            }
            if (!StringUtils.hasText(block.name()) || block.name().trim().length() > 128) {
                errors.add("Workspace " + slug + " needs a name of at most 128 characters.");
            }
            if (block.pool() != null && block.pool().trim().length() > 128) {
                errors.add("Pool name on " + slug + " is too long.");
            }
            Workspace existing = workspaceRepository.findBySlug(slug).orElse(null);
            if (existing != null && existing.getType() == WorkspaceType.PERSONAL) {
                errors.add("Personal workspace " + slug + " cannot be imported.");
            }
            if (existing == null && slug.startsWith("user-")) {
                errors.add("Slug " + slug + " is reserved for a personal workspace.");
            }
            if (existing == null && WorkspaceService.PLATFORM_SLUG.equals(slug)) {
                errors.add("Platform workspace is missing. The file cannot create it.");
            }
            Set<String> names = new HashSet<>();
            for (JobFile.JobBlock job : block.jobs()) {
                jobs++;
                if (!StringUtils.hasText(job.name()) || job.name().trim().length() > 128
                        || job.name().chars().anyMatch(ch -> ch < ' ')) {
                    errors.add("A job in " + slug + " has a missing or invalid name.");
                    continue;
                }
                if (!names.add(job.name().trim())) {
                    errors.add("Job " + job.name().trim() + " is listed twice in " + slug + ".");
                }
                if (parseType(job.jobType()) == null) {
                    errors.add("Job " + job.name().trim() + " has an unknown type.");
                }
                if (job.description() != null && job.description().length() > 512) {
                    errors.add("Description of " + job.name().trim() + " is too long.");
                }
                if (job.payload() != null && job.payload().length() > 4000) {
                    errors.add("Payload of " + job.name().trim() + " is too long.");
                }
                if (job.preferredAgent() != null && job.preferredAgent().trim().length() > 128) {
                    errors.add("Preferred agent of " + job.name().trim() + " is too long.");
                }
                int retries = job.maxRetries() == null ? 0 : job.maxRetries();
                int timeout = job.timeoutSeconds() == null ? 300 : job.timeoutSeconds();
                int concurrent = job.maxConcurrent() == null ? 1 : job.maxConcurrent();
                if (retries < 0 || timeout < 1 || concurrent < 1) {
                    errors.add("Job " + job.name().trim() + " has retries, timeout, or concurrency out of range.");
                }
            }
            workflows += validateWorkflows(errors, slug, names, block.workflows());
            schedules += validateSchedules(errors, slug, names, workflowNames(block.workflows()), block.schedules());
        }
        if (jobs > 500) {
            errors.add("A file can contain at most 500 jobs.");
        }
        if (workflows > 200) {
            errors.add("A file can contain at most 200 workflows.");
        }
        if (schedules > 200) {
            errors.add("A file can contain at most 200 schedules.");
        }
        return errors;
    }

    /**
     * @return how many workflows were listed, or 0 when the section is absent
     */
    private static int validateWorkflows(List<String> errors, String slug, Set<String> jobNames,
                                         List<JobFile.WorkflowBlock> workflows) {
        if (workflows == null) {
            return 0;
        }
        Set<String> names = new HashSet<>();
        for (JobFile.WorkflowBlock workflow : workflows) {
            if (!validName(workflow.name())) {
                errors.add("A workflow in " + slug + " has a missing or invalid name.");
                continue;
            }
            String name = workflow.name().trim();
            if (!names.add(name)) {
                errors.add("Workflow " + name + " is listed twice in " + slug + ".");
            }
            if (workflow.description() != null && workflow.description().length() > 512) {
                errors.add("Description of workflow " + name + " is too long.");
            }
            if (workflow.steps().size() > 50) {
                errors.add("Workflow " + name + " has too many steps.");
            }
            Set<Integer> orders = new HashSet<>();
            for (JobFile.StepBlock step : workflow.steps()) {
                if (step.order() == null || step.order() < 1) {
                    errors.add("Workflow " + name + " has a step without a positive order.");
                    continue;
                }
                if (!orders.add(step.order())) {
                    errors.add("Workflow " + name + " uses step order " + step.order() + " twice.");
                }
                if (!validName(step.job())) {
                    errors.add("Workflow " + name + " has a step without a job name.");
                } else if (!jobNames.contains(step.job().trim())) {
                    errors.add("Workflow " + name + " step " + step.order()
                            + " names job " + step.job().trim() + ", which is not in this workspace's jobs.");
                }
                if (step.dependsOn() != null && step.dependsOn().length() > 128) {
                    errors.add("Workflow " + name + " step " + step.order() + " has a dependency list that is too long.");
                }
                if (step.expression() != null && step.expression().length() > 256) {
                    errors.add("Workflow " + name + " step " + step.order() + " has a condition expression that is too long.");
                }
                if (StringUtils.hasText(step.condition()) && parseCondition(step.condition()) == null) {
                    errors.add("Workflow " + name + " step " + step.order() + " has an unknown condition.");
                }
            }
        }
        return workflows.size();
    }

    /**
     * @return how many schedules were listed, or 0 when the section is absent
     */
    private static int validateSchedules(List<String> errors, String slug, Set<String> jobNames,
                                         Set<String> workflowNames, List<JobFile.ScheduleBlock> schedules) {
        if (schedules == null) {
            return 0;
        }
        Set<String> names = new HashSet<>();
        for (JobFile.ScheduleBlock schedule : schedules) {
            if (!validName(schedule.name())) {
                errors.add("A schedule in " + slug + " has a missing or invalid name.");
                continue;
            }
            String name = schedule.name().trim();
            if (!names.add(name)) {
                errors.add("Schedule " + name + " is listed twice in " + slug + ".");
            }
            String cron = schedule.cron() == null ? "" : schedule.cron().trim();
            if (cron.isEmpty() || cron.length() > 64 || !validCron(cron)) {
                errors.add("Schedule " + name + " has an invalid cron expression.");
            }
            String job = blankToNull(schedule.job());
            String workflow = blankToNull(schedule.workflow());
            if (job == null && workflow == null) {
                errors.add("Schedule " + name + " must name a job or a workflow.");
            }
            if (job != null && !jobNames.contains(job)) {
                errors.add("Schedule " + name + " names job " + job + ", which is not in this workspace's jobs.");
            }
            if (workflow != null && !workflowNames.contains(workflow)) {
                errors.add("Schedule " + name + " names workflow " + workflow
                        + ", which is not in this workspace's workflows.");
            }
        }
        return schedules.size();
    }

    private static Set<String> workflowNames(List<JobFile.WorkflowBlock> workflows) {
        Set<String> names = new HashSet<>();
        if (workflows == null) {
            return names;
        }
        for (JobFile.WorkflowBlock workflow : workflows) {
            if (validName(workflow.name())) {
                names.add(workflow.name().trim());
            }
        }
        return names;
    }

    private static boolean validName(String name) {
        return StringUtils.hasText(name) && name.trim().length() <= 128 && name.chars().noneMatch(ch -> ch < ' ');
    }

    private static boolean validCron(String cron) {
        try {
            CronExpression.parse(cron);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private void planWorkflows(List<PlannedChange> changes, JobFile.WorkspaceBlock block,
                               Workspace workspace, String slug, boolean restore) {
        if (block.workflows() == null) {
            return;
        }
        Map<String, WorkflowDefinition> current = workspace == null ? Map.of() : workflowsByName(workspace.getId());
        Set<String> wanted = new HashSet<>();
        for (JobFile.WorkflowBlock workflow : block.workflows()) {
            if (!validName(workflow.name())) {
                continue;
            }
            String name = workflow.name().trim();
            wanted.add(name);
            WorkflowDefinition existing = current.get(name);
            if (existing == null) {
                changes.add(new PlannedChange(
                        changeId("workflow-add", slug, name),
                        "ADD",
                        slug,
                        "workflow " + name,
                        describeSteps(workflow),
                        true));
            } else {
                List<String> fields = workflowDiffs(existing, workflow);
                if (!fields.isEmpty()) {
                    changes.add(new PlannedChange(
                            changeId("workflow-update", slug, name),
                            "UPDATE",
                            slug,
                            "workflow " + name,
                            String.join("; ", fields),
                            true));
                }
            }
        }
        for (WorkflowDefinition existing : current.values()) {
            if (!wanted.contains(existing.getName())) {
                changes.add(new PlannedChange(
                        changeId("workflow-remove", slug, existing.getName()),
                        "REMOVE",
                        slug,
                        "workflow " + existing.getName(),
                        "Not in the file. Removing it deletes this workflow's run history and any schedule that starts it. Job history is kept.",
                        restore));
            }
        }
    }

    private void planSchedules(List<PlannedChange> changes, JobFile.WorkspaceBlock block,
                               Workspace workspace, String slug, boolean restore) {
        if (block.schedules() == null) {
            return;
        }
        Map<String, ScheduleDefinition> current = workspace == null ? Map.of() : schedulesByName(workspace.getId());
        Set<String> wanted = new HashSet<>();
        for (JobFile.ScheduleBlock schedule : block.schedules()) {
            if (!validName(schedule.name())) {
                continue;
            }
            String name = schedule.name().trim();
            wanted.add(name);
            ScheduleDefinition existing = current.get(name);
            if (existing == null) {
                changes.add(new PlannedChange(
                        changeId("schedule-add", slug, name),
                        "ADD",
                        slug,
                        "schedule " + name,
                        describeSchedule(schedule),
                        restore));
            } else {
                List<String> fields = scheduleDiffs(existing, schedule);
                if (!fields.isEmpty()) {
                    changes.add(new PlannedChange(
                            changeId("schedule-update", slug, name),
                            "UPDATE",
                            slug,
                            "schedule " + name,
                            String.join("; ", fields),
                            scheduleSelected(restore, existing, schedule)));
                }
            }
        }
        for (ScheduleDefinition existing : current.values()) {
            if (!wanted.contains(existing.getName())) {
                changes.add(new PlannedChange(
                        changeId("schedule-remove", slug, existing.getName()),
                        "REMOVE",
                        slug,
                        "schedule " + existing.getName(),
                        "Not in the file. Removing it stops this cron. The job and workflow stay.",
                        restore));
            }
        }
    }

    /**
     * A new schedule waits for a check. A change that leaves the schedule enabled also waits,
     * because it would start work or change work that is already scheduled. A change that leaves
     * it disabled cannot fire, so it starts checked. Restore checks every line.
     */
    private static boolean scheduleSelected(boolean restore, ScheduleDefinition current, JobFile.ScheduleBlock incoming) {
        if (restore) {
            return true;
        }
        if (current == null) {
            return false;
        }
        return !scheduleEnabled(incoming);
    }

    private void applyWorkflows(Workspace workspace, JobFile.WorkspaceBlock block, Set<String> chosen) {
        String slug = workspace.getSlug();
        Map<String, JobDefinition> jobs = jobsByName(workspace.getId());
        Map<String, WorkflowDefinition> current = workflowsByName(workspace.getId());
        for (JobFile.WorkflowBlock workflow : block.workflows()) {
            if (!validName(workflow.name())) {
                continue;
            }
            String name = workflow.name().trim();
            boolean exists = current.containsKey(name);
            String id = changeId(exists ? "workflow-update" : "workflow-add", slug, name);
            if (chosen.contains(id)) {
                writeWorkflow(workspace, workflow, jobs, exists);
            }
        }
    }

    private void applySchedules(Workspace workspace, JobFile.WorkspaceBlock block, Set<String> chosen) {
        String slug = workspace.getSlug();
        Map<String, JobDefinition> jobs = jobsByName(workspace.getId());
        Map<String, ScheduleDefinition> current = schedulesByName(workspace.getId());
        for (JobFile.ScheduleBlock schedule : block.schedules()) {
            if (!validName(schedule.name())) {
                continue;
            }
            String name = schedule.name().trim();
            boolean exists = current.containsKey(name);
            String id = changeId(exists ? "schedule-update" : "schedule-add", slug, name);
            if (chosen.contains(id)) {
                writeSchedule(workspace, schedule, jobs, current.get(name));
            }
        }
    }

    private void writeWorkflow(Workspace workspace, JobFile.WorkflowBlock block,
                               Map<String, JobDefinition> jobs, boolean exists) {
        String name = block.name().trim();
        WorkflowDefinition workflow = exists
                ? workflowRepository.findByNameAndWorkspaceId(name, workspace.getId()).orElseThrow()
                : new WorkflowDefinition();
        List<String> diffs = exists ? workflowDiffs(workflow, block) : List.of();
        if (!exists) {
            workflow.setName(name);
            workflow.setWorkspace(workspace);
        }
        workflow.setDescription(blankToNull(block.description()));
        workflow.setEnabled(block.enabled() == null || block.enabled());
        workflow.getSteps().clear();
        List<JobFile.StepBlock> ordered = new ArrayList<>(block.steps());
        ordered.sort(Comparator.comparing(step -> step.order() == null ? 0 : step.order()));
        for (JobFile.StepBlock step : ordered) {
            if (step.order() == null || !validName(step.job())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Workflow " + name + " has a step that is not valid");
            }
            JobDefinition job = jobs.get(step.job().trim());
            if (job == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Workflow " + name + " needs job " + step.job().trim() + " in " + workspace.getSlug());
            }
            StepCondition condition = parseCondition(step.condition());
            if (condition == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Workflow " + name + " has an unknown step condition");
            }
            WorkflowStep row = new WorkflowStep();
            row.setJob(job);
            row.setStepOrder(step.order());
            row.setDependsOnOrders(blankToNull(step.dependsOn()));
            row.setParallelGroup(Boolean.TRUE.equals(step.parallel()));
            row.setStepCondition(condition);
            row.setConditionExpression(blankToNull(step.expression()));
            workflow.addStep(row);
        }
        WorkflowDefinition saved = workflowRepository.save(workflow);
        if (exists) {
            auditService.record("UPDATE", "WorkflowDefinition", saved.getId(), saved.getName(),
                    diffs.isEmpty() ? null : String.join("\n", diffs), workspace.getId());
        } else {
            auditService.record("CREATE", "WorkflowDefinition", saved.getId(), saved.getName(),
                    AuditChanges.snapshot(AuditChanges.workflow(saved)), workspace.getId());
        }
    }

    private void writeSchedule(Workspace workspace, JobFile.ScheduleBlock block,
                               Map<String, JobDefinition> jobs, ScheduleDefinition existing) {
        String name = block.name().trim();
        boolean created = existing == null;
        ScheduleDefinition schedule = created ? new ScheduleDefinition() : existing;
        List<String> diffs = created ? List.of() : scheduleDiffs(schedule, block);
        if (created) {
            schedule.setName(name);
            schedule.setWorkspace(workspace);
        }
        JobDefinition job = namedJob(jobs, block.job(), "Schedule " + name);
        WorkflowDefinition workflow = namedWorkflow(workspace.getId(), block.workflow(), "Schedule " + name);
        if (job == null && workflow == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Schedule " + name + " must name a job or a workflow");
        }
        schedule.setCronExpression(block.cron().trim());
        schedule.setEnabled(scheduleEnabled(block));
        schedule.setJob(job);
        schedule.setWorkflow(workflow);
        schedule.setNextFireAt(null);
        ScheduleDefinition saved = scheduleRepository.save(schedule);
        if (created) {
            auditService.record("CREATE", "ScheduleDefinition", saved.getId(), saved.getName(),
                    AuditChanges.snapshot(AuditChanges.schedule(saved)), workspace.getId());
        } else {
            auditService.record("UPDATE", "ScheduleDefinition", saved.getId(), saved.getName(),
                    diffs.isEmpty() ? null : String.join("\n", diffs), workspace.getId());
        }
    }

    private void deleteSchedule(Long id) {
        ScheduleDefinition schedule = scheduleRepository.findById(id).orElse(null);
        if (schedule == null) {
            return;
        }
        Long workspaceId = schedule.getWorkspace() == null ? null : schedule.getWorkspace().getId();
        scheduleRepository.delete(schedule);
        auditService.record("DELETE", "ScheduleDefinition", id, schedule.getName(), null, workspaceId);
    }

    private void deleteWorkflow(Long id) {
        WorkflowDefinition workflow = workflowRepository.findById(id).orElse(null);
        if (workflow == null) {
            return;
        }
        Long workspaceId = workflow.getWorkspace() == null ? null : workflow.getWorkspace().getId();
        String name = workflow.getName();
        scheduleRepository.deleteAll(scheduleRepository.findByWorkflow_Id(id));
        workflowExecutionRepository.deleteByWorkflowId(id);
        workflowRepository.delete(workflow);
        auditService.record("DELETE", "WorkflowDefinition", id, name, null, workspaceId);
    }

    private JobDefinition namedJob(Map<String, JobDefinition> jobs, String name, String label) {
        String wanted = blankToNull(name);
        if (wanted == null) {
            return null;
        }
        JobDefinition job = jobs.get(wanted);
        if (job == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " needs job " + wanted);
        }
        return job;
    }

    private WorkflowDefinition namedWorkflow(Long workspaceId, String name, String label) {
        String wanted = blankToNull(name);
        if (wanted == null) {
            return null;
        }
        return workflowRepository.findByNameAndWorkspaceId(wanted, workspaceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        label + " needs workflow " + wanted));
    }

    private Map<String, WorkflowDefinition> workflowsByName(Long workspaceId) {
        Map<String, WorkflowDefinition> workflows = new LinkedHashMap<>();
        for (WorkflowDefinition workflow : workflowRepository.findByWorkspace_IdOrderByNameAsc(workspaceId)) {
            workflows.put(workflow.getName(), workflow);
        }
        return workflows;
    }

    private Map<String, ScheduleDefinition> schedulesByName(Long workspaceId) {
        Map<String, ScheduleDefinition> schedules = new LinkedHashMap<>();
        for (ScheduleDefinition schedule : scheduleRepository.findByWorkspace_IdOrderByNameAsc(workspaceId)) {
            schedules.put(schedule.getName(), schedule);
        }
        return schedules;
    }

    private List<String> workflowDiffs(WorkflowDefinition current, JobFile.WorkflowBlock incoming) {
        List<String> lines = new ArrayList<>();
        differ(lines, "description", blankToNull(current.getDescription()), blankToNull(incoming.description()));
        boolean enabled = incoming.enabled() == null || incoming.enabled();
        if (current.isEnabled() != enabled) {
            lines.add("enabled " + current.isEnabled() + " -> " + enabled);
        }
        differ(lines, "steps", blankToNull(currentSteps(current)), blankToNull(incomingSteps(incoming)));
        return lines;
    }

    private List<String> scheduleDiffs(ScheduleDefinition current, JobFile.ScheduleBlock incoming) {
        List<String> lines = new ArrayList<>();
        differ(lines, "cron", blankToNull(current.getCronExpression()), blankToNull(incoming.cron()));
        boolean enabled = scheduleEnabled(incoming);
        if (current.isEnabled() != enabled) {
            lines.add("enabled " + current.isEnabled() + " -> " + enabled);
        }
        differ(lines, "job", jobName(current.getJob()), blankToNull(incoming.job()));
        differ(lines, "workflow", workflowName(current.getWorkflow()), blankToNull(incoming.workflow()));
        return lines;
    }

    private static String currentSteps(WorkflowDefinition workflow) {
        List<WorkflowStep> steps = new ArrayList<>(workflow.getSteps());
        steps.sort(Comparator.comparingInt(WorkflowStep::getStepOrder));
        List<String> parts = new ArrayList<>();
        for (WorkflowStep step : steps) {
            parts.add(stepText(
                    step.getStepOrder(),
                    step.getJob() == null ? null : step.getJob().getName(),
                    step.getDependsOnOrders(),
                    step.isParallelGroup(),
                    step.getStepCondition() == null ? StepCondition.ALWAYS.name() : step.getStepCondition().name(),
                    step.getConditionExpression()));
        }
        return String.join(", ", parts);
    }

    private static String incomingSteps(JobFile.WorkflowBlock workflow) {
        List<JobFile.StepBlock> steps = new ArrayList<>(workflow.steps());
        steps.sort(Comparator.comparing(step -> step.order() == null ? 0 : step.order()));
        List<String> parts = new ArrayList<>();
        for (JobFile.StepBlock step : steps) {
            StepCondition condition = parseCondition(step.condition());
            parts.add(stepText(
                    step.order() == null ? 0 : step.order(),
                    blankToNull(step.job()),
                    step.dependsOn(),
                    Boolean.TRUE.equals(step.parallel()),
                    condition == null ? step.condition() : condition.name(),
                    step.expression()));
        }
        return String.join(", ", parts);
    }

    private static String stepText(int order, String job, String dependsOn, boolean parallel,
                                   String condition, String expression) {
        StringBuilder text = new StringBuilder();
        text.append(order).append(':').append(job == null ? "(missing)" : job)
                .append(' ').append(condition == null ? StepCondition.ALWAYS.name() : condition);
        String after = blankToNull(dependsOn);
        if (after != null) {
            text.append(" after ").append(after);
        }
        if (parallel) {
            text.append(" parallel");
        }
        String when = blankToNull(expression);
        if (when != null) {
            text.append(" when ").append(when);
        }
        return text.toString();
    }

    private static String describeSteps(JobFile.WorkflowBlock workflow) {
        String steps = incomingSteps(workflow);
        return steps.isBlank() ? "Workflow with no steps" : "Steps " + steps;
    }

    private static String describeSchedule(JobFile.ScheduleBlock schedule) {
        StringBuilder text = new StringBuilder();
        text.append(blankToNull(schedule.cron()) == null ? "(no cron)" : schedule.cron().trim());
        String job = blankToNull(schedule.job());
        String workflow = blankToNull(schedule.workflow());
        if (job != null) {
            text.append(", starts job ").append(job);
        }
        if (workflow != null) {
            text.append(", starts workflow ").append(workflow);
        }
        text.append(scheduleEnabled(schedule) ? ", enabled" : ", disabled");
        return text.toString();
    }

    private static boolean scheduleEnabled(JobFile.ScheduleBlock schedule) {
        return Boolean.TRUE.equals(schedule.enabled());
    }

    private static String jobName(JobDefinition job) {
        return job == null ? null : job.getName();
    }

    private static String workflowName(WorkflowDefinition workflow) {
        return workflow == null ? null : workflow.getName();
    }

    private void assignPool(Long workspaceId, String poolName) {
        String wanted = blankToNull(poolName);
        if (wanted == null) {
            workspaceService.assignAgentPool(workspaceId, null);
            return;
        }
        AgentPool pool = poolRepository.findByNameIgnoreCase(wanted)
                .orElseGet(() -> agentPoolService.create(wanted, "Created by job file import"));
        workspaceService.assignAgentPool(workspaceId, pool.getId());
    }

    private JobDefinition toJob(JobFile.JobBlock block) {
        JobDefinition job = new JobDefinition();
        job.setName(block.name().trim());
        job.setDescription(blankToNull(block.description()));
        job.setJobType(parseType(block.jobType()));
        job.setPayload(blankToNull(block.payload()));
        job.setPreferredAgent(blankToNull(block.preferredAgent()));
        job.setEnabled(block.enabled() == null || block.enabled());
        job.setMaxRetries(block.maxRetries() == null ? 0 : block.maxRetries());
        job.setTimeoutSeconds(block.timeoutSeconds() == null ? 300 : block.timeoutSeconds());
        job.setMaxConcurrent(block.maxConcurrent() == null ? 1 : block.maxConcurrent());
        return job;
    }

    private Map<String, JobDefinition> jobsByName(Long workspaceId) {
        Map<String, JobDefinition> jobs = new LinkedHashMap<>();
        for (JobDefinition job : jobRepository.findByWorkspace_IdOrderByNameAsc(workspaceId)) {
            jobs.put(job.getName(), job);
        }
        return jobs;
    }

    private List<String> fieldDiffs(JobDefinition current, JobFile.JobBlock incoming) {
        List<String> lines = new ArrayList<>();
        differ(lines, "description", blankToNull(current.getDescription()), blankToNull(incoming.description()));
        JobType incomingType = parseType(incoming.jobType());
        differ(lines, "type", current.getJobType().name(), incomingType == null ? incoming.jobType() : incomingType.name());
        differ(lines, "payload", blankToNull(current.getPayload()), blankToNull(incoming.payload()));
        differ(lines, "preferred agent", blankToNull(current.getPreferredAgent()), blankToNull(incoming.preferredAgent()));
        boolean enabled = incoming.enabled() == null || incoming.enabled();
        if (current.isEnabled() != enabled) {
            lines.add("enabled " + current.isEnabled() + " -> " + enabled);
        }
        int retries = incoming.maxRetries() == null ? 0 : incoming.maxRetries();
        int timeout = incoming.timeoutSeconds() == null ? 300 : incoming.timeoutSeconds();
        int concurrent = incoming.maxConcurrent() == null ? 1 : incoming.maxConcurrent();
        if (current.getMaxRetries() != retries) {
            lines.add("retries " + current.getMaxRetries() + " -> " + retries);
        }
        if (current.getTimeoutSeconds() != timeout) {
            lines.add("timeout " + current.getTimeoutSeconds() + " -> " + timeout);
        }
        if (current.getMaxConcurrent() != concurrent) {
            lines.add("max concurrent " + current.getMaxConcurrent() + " -> " + concurrent);
        }
        return lines;
    }

    private static void differ(List<String> lines, String label, String current, String incoming) {
        if (current == null ? incoming != null : !current.equals(incoming)) {
            lines.add(label + " " + show(current) + " -> " + show(incoming));
        }
    }

    private static String describeNew(JobFile.JobBlock job) {
        return job.jobType() + (StringUtils.hasText(job.preferredAgent())
                ? ", preferred agent " + job.preferredAgent().trim()
                : ", no preferred agent");
    }

    private static String show(String value) {
        if (value == null) {
            return "(empty)";
        }
        String flat = value.replace('\n', ' ');
        if (flat.length() > 80) {
            return flat.substring(0, 77) + "...";
        }
        return flat;
    }

    private static boolean sameText(String left, String right) {
        if (left == null || right == null) {
            return left == null && right == null;
        }
        return left.equalsIgnoreCase(right);
    }

    private static String changeId(String kind, String slug, String name) {
        return kind + "\t" + slug + "\t" + name;
    }

    private static String limitLabel(String label) {
        if (label.length() <= 256) {
            return label;
        }
        return label.substring(0, 253) + "...";
    }

    private static String slug(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private static JobType parseType(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return JobType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static StepCondition parseCondition(String value) {
        if (!StringUtils.hasText(value)) {
            return StepCondition.ALWAYS;
        }
        try {
            return StepCondition.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private JobFile parse(String json) {
        if (json == null || json.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Job file is empty");
        }
        if (json.length() > MAX_DOCUMENT_CHARS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Job file is too large");
        }
        String body = json.startsWith("\uFEFF") ? json.substring(1) : json;
        try {
            JobFile file = objectMapper.readValue(body, JobFile.class);
            if (file.workspaces() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Job file has no workspaces");
            }
            return file;
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Job file is not valid JSON");
        }
    }

    private String write(JobFile file) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(file);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not write the job file");
        }
    }

    private DefinitionPlan requirePending(Long planId) {
        DefinitionPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Plan not found"));
        if (!"PENDING".equals(plan.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This plan was already applied");
        }
        return plan;
    }

    private void requireAdmin() {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
    }
}
