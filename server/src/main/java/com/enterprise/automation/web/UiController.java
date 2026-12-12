package com.enterprise.automation.web;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.engine.SchedulerLeaseService;
import com.enterprise.automation.engine.WorkflowOrchestrator;
import com.enterprise.automation.service.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpSession;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Controller
public class UiController {

    private final JobService jobService;
    private final WorkflowService workflowService;
    private final AgentService agentService;
    private final ExecutionService executionService;
    private final ScheduleService scheduleService;
    private final AuditService auditService;
    private final WorkflowOrchestrator workflowOrchestrator;
    private final SchedulerLeaseService leaseService;
    private final WorkspaceWebSupport workspaceWebSupport;
    private final AgentPoolService agentPoolService;

    public UiController(JobService jobService,
                        WorkflowService workflowService,
                        AgentService agentService,
                        ExecutionService executionService,
                        ScheduleService scheduleService,
                        AuditService auditService,
                        WorkflowOrchestrator workflowOrchestrator,
                        SchedulerLeaseService leaseService,
                        WorkspaceWebSupport workspaceWebSupport,
                        AgentPoolService agentPoolService) {
        this.jobService = jobService;
        this.workflowService = workflowService;
        this.agentService = agentService;
        this.executionService = executionService;
        this.scheduleService = scheduleService;
        this.auditService = auditService;
        this.workflowOrchestrator = workflowOrchestrator;
        this.leaseService = leaseService;
        this.workspaceWebSupport = workspaceWebSupport;
        this.agentPoolService = agentPoolService;
    }

    @PostMapping("/workspace")
    public String switchWorkspace(@RequestParam String workspaceId,
                                  @RequestParam(required = false) String redirect,
                                  HttpSession session,
                                  RedirectAttributes ra) {
        workspaceWebSupport.setFilter(session, workspaceId);
        ra.addFlashAttribute("message", "Workspace filter updated");
        if (redirect != null && redirect.startsWith("/")) {
            return "redirect:" + redirect;
        }
        return "redirect:/";
    }

    @GetMapping("/")
    public String dashboard(Model model, HttpSession session) {
        Long wf = workspaceWebSupport.resolveFilter(session);
        workspaceWebSupport.addModelAttrs(model, session);
        model.addAttribute("pageTitle", "Operations Dashboard");
        model.addAttribute("activeNav", "dashboard");
        model.addAttribute("jobCount", jobService.count(wf));
        model.addAttribute("workflowCount", workflowService.count(wf));
        model.addAttribute("agentCount", agentService.findAll().size());
        model.addAttribute("onlineAgents", agentService.findAll().stream()
                .filter(a -> a.getStatus() == AgentStatus.ONLINE).count());
        model.addAttribute("queued", executionService.countByStatus(ExecutionStatus.QUEUED, wf));
        model.addAttribute("running", executionService.countByStatus(ExecutionStatus.RUNNING, wf));
        model.addAttribute("success", executionService.countByStatus(ExecutionStatus.SUCCESS, wf));
        model.addAttribute("failed", executionService.countByStatus(ExecutionStatus.FAILED, wf));
        model.addAttribute("orphaned", executionService.countByStatus(ExecutionStatus.ORPHANED, wf));
        model.addAttribute("recentExecutions", executionService.recentJobExecutions(12, wf));
        model.addAttribute("recentWorkflows", executionService.recentWorkflows(8, wf));
        model.addAttribute("audit", auditService.recent(10));
        model.addAttribute("nodeId", leaseService.getNodeId());
        return "dashboard";
    }

    @GetMapping("/jobs")
    public String jobs(@RequestParam(defaultValue = "0") int page,
                       @RequestParam(defaultValue = "20") int size,
                       @RequestParam(required = false) String q,
                       @RequestParam(required = false) String type,
                       @RequestParam(required = false) String enabled,
                       Model model,
                       HttpSession session) {
        Long wf = workspaceWebSupport.resolveFilter(session);
        workspaceWebSupport.addModelAttrs(model, session);
        JobType jobType = PageSupport.parseEnum(JobType.class, type);
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        Page<JobDefinition> result = jobService.search(
                q, jobType, enabledFilter, wf,
                PageSupport.pageable(page, size, Sort.by("name")));
        model.addAttribute("pageTitle", "Jobs");
        model.addAttribute("activeNav", "jobs");
        model.addAttribute("jobs", result.getContent());
        model.addAttribute("jobTypes", JobType.values());
        model.addAttribute("typeFilter", type == null ? "" : type);
        model.addAttribute("enabledFilter", enabled == null ? "" : enabled);
        Map<String, String> extra = new LinkedHashMap<>();
        if (jobType != null) {
            extra.put("type", jobType.name());
        }
        if (enabledFilter != null) {
            extra.put("enabled", String.valueOf(enabledFilter));
        }
        PageSupport.addPaging(model, result, q, extra);
        return "jobs/list";
    }

    @PostMapping("/jobs")
    public String createJob(@RequestParam String name,
                            @RequestParam(required = false) String description,
                            @RequestParam JobType jobType,
                            @RequestParam(required = false) String payload,
                            @RequestParam(required = false) String preferredAgent,
                            @RequestParam(defaultValue = "0") int maxRetries,
                            @RequestParam(defaultValue = "1") int maxConcurrent,
                            @RequestParam(defaultValue = "300") int timeoutSeconds,
                            @RequestParam(required = false) String gitProvider,
                            @RequestParam(required = false) String gitOwner,
                            @RequestParam(required = false) String gitRepo,
                            @RequestParam(required = false) String gitTag,
                            @RequestParam(required = false) String gitLatest,
                            @RequestParam(required = false) String gitAssetName,
                            @RequestParam(required = false) String gitAssetPattern,
                            @RequestParam(required = false) String gitTokenEnv,
                            @RequestParam(required = false) String gitSha256,
                            @RequestParam(required = false) String gitArgs,
                            @RequestParam(required = false) String gitDirectUrl,
                            @RequestParam(required = false) Long workspaceId,
                            RedirectAttributes ra,
                            HttpSession session) {
        JobDefinition job = new JobDefinition();
        job.setName(name);
        job.setDescription(description);
        job.setJobType(jobType);
        job.setPreferredAgent(preferredAgent);
        job.setMaxRetries(maxRetries);
        job.setMaxConcurrent(maxConcurrent);
        job.setTimeoutSeconds(timeoutSeconds);
        job.setEnabled(true);
        if (jobType == JobType.GIT_RELEASE) {
            job.setPayload(buildGitReleasePayload(gitProvider, gitOwner, gitRepo, gitTag, gitLatest,
                    gitAssetName, gitAssetPattern, gitTokenEnv, gitSha256, gitArgs, gitDirectUrl));
        } else {
            job.setPayload(payload);
        }
        Long ws = workspaceId != null ? workspaceId : workspaceWebSupport.resolveFilter(session);
        JobDefinition created = jobService.create(job, ws);
        ra.addFlashAttribute("message",
                "Job created: " + name + " (id=" + created.getId()
                        + "). Click Schedule on the job row, or open Schedules with this job pre-filled.");
        return "redirect:/schedules?jobId=" + created.getId();
    }

    private static String buildGitReleasePayload(String provider, String owner, String repo, String tag,
                                                 String latestFlag, String assetName, String assetPattern,
                                                 String tokenEnv, String sha256, String args,
                                                 String directUrl) {
        boolean latest = latestFlag != null;
        StringBuilder argsJson = new StringBuilder("[");
        if (args != null && !args.isBlank()) {
            String[] parts = args.trim().split("\\s+");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    argsJson.append(',');
                }
                argsJson.append('"').append(parts[i].replace("\"", "\\\"")).append('"');
            }
        }
        argsJson.append(']');
        return """
                {"provider":"%s","owner":"%s","repo":"%s","tag":%s,"latest":%s,"assetName":%s,"assetPattern":%s,"tokenEnv":"%s","sha256":%s,"args":%s,"executable":true,"directAssetUrl":%s}
                """.formatted(
                provider == null ? "GITHUB" : provider,
                nullToEmpty(owner),
                nullToEmpty(repo),
                jsonStr(tag),
                latest,
                jsonStr(assetName),
                jsonStr(assetPattern),
                tokenEnv == null || tokenEnv.isBlank() ? "GITHUB_TOKEN" : tokenEnv,
                jsonStr(sha256),
                argsJson,
                jsonStr(directUrl)
        ).trim();
    }

    private static String jsonStr(String s) {
        if (s == null || s.isBlank()) {
            return "null";
        }
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    @PostMapping("/jobs/{id}/delete")
    public String deleteJob(@PathVariable Long id, RedirectAttributes ra) {
        JobDefinition job = jobService.get(id);
        jobService.delete(id);
        ra.addFlashAttribute("message", "Job deleted: " + job.getName());
        return "redirect:/jobs";
    }

    @PostMapping("/jobs/{id}/run")
    public String runJob(@PathVariable Long id, RedirectAttributes ra) {
        JobExecution exec = executionService.enqueueJob(id, "UI");
        ra.addFlashAttribute("message", "Queued execution #" + exec.getId());
        return "redirect:/executions";
    }

    @GetMapping("/jobs/{id}/edit")
    public String editJobForm(@PathVariable Long id, Model model) {
        JobDefinition job = jobService.get(id);
        model.addAttribute("pageTitle", definitionTitle("job", job.getName()));
        model.addAttribute("activeNav", "jobs");
        model.addAttribute("job", job);
        model.addAttribute("jobTypes", JobType.values());
        return "jobs/edit";
    }

    @PostMapping("/jobs/{id}")
    public String updateJob(@PathVariable Long id,
                            @RequestParam String name,
                            @RequestParam(required = false) String description,
                            @RequestParam JobType jobType,
                            @RequestParam(required = false) String payload,
                            @RequestParam(required = false) String preferredAgent,
                            @RequestParam(defaultValue = "0") int maxRetries,
                            @RequestParam(defaultValue = "1") int maxConcurrent,
                            @RequestParam(defaultValue = "300") int timeoutSeconds,
                            @RequestParam(value = "enabled", required = false) String enabledParam,
                            RedirectAttributes ra) {
        JobDefinition incoming = new JobDefinition();
        incoming.setName(name);
        incoming.setDescription(description);
        incoming.setJobType(jobType);
        incoming.setPayload(payload);
        incoming.setPreferredAgent(preferredAgent);
        incoming.setMaxRetries(maxRetries);
        incoming.setMaxConcurrent(maxConcurrent);
        incoming.setTimeoutSeconds(timeoutSeconds);
        incoming.setEnabled(enabledParam != null);
        jobService.update(id, incoming);
        ra.addFlashAttribute("message", "Job updated: " + name);
        return "redirect:/jobs";
    }

    @GetMapping("/workflows")
    public String workflows(@RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "20") int size,
                            @RequestParam(required = false) String q,
                            @RequestParam(required = false) String enabled,
                            Model model,
                            HttpSession session) {
        Long wsf = workspaceWebSupport.resolveFilter(session);
        workspaceWebSupport.addModelAttrs(model, session);
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        Page<WorkflowDefinition> result = workflowService.search(
                q, enabledFilter, wsf,
                PageSupport.pageable(page, size, Sort.by("name")));
        model.addAttribute("pageTitle", "Workflows");
        model.addAttribute("activeNav", "workflows");
        model.addAttribute("workflows", result.getContent());
        model.addAttribute("jobs", jobService.findAll(wsf));
        model.addAttribute("enabledFilter", enabled == null ? "" : enabled);
        Map<String, String> extra = new LinkedHashMap<>();
        if (enabledFilter != null) {
            extra.put("enabled", String.valueOf(enabledFilter));
        }
        PageSupport.addPaging(model, result, q, extra);
        return "workflows/list";
    }

    @PostMapping("/workflows")
    public String createWorkflow(@RequestParam String name,
                                 @RequestParam(required = false) String description,
                                 @RequestParam String jobIds,
                                 @RequestParam(value = "continueOnFailure", defaultValue = "false") String continueOnFailureParam,
                                 @RequestParam(required = false) Long workspaceId,
                                 RedirectAttributes ra,
                                 HttpSession session) {
        List<Long> ids = Arrays.stream(jobIds.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::valueOf)
                .toList();
        boolean continueOnFailure = "true".equalsIgnoreCase(continueOnFailureParam);
        Long wsf = workspaceId != null ? workspaceId : workspaceWebSupport.resolveFilter(session);
        var created = workflowService.create(name, description, ids, continueOnFailure, wsf);
        ra.addFlashAttribute("message",
                "Workflow created: " + name + " (id=" + created.getId()
                        + ", " + (continueOnFailure ? "continue on failure" : "stop on failure")
                        + "). Set a cron below or use Schedule on the workflow row anytime.");
        return "redirect:/schedules?workflowId=" + created.getId();
    }

    @PostMapping("/workflows/{id}/run")
    public String runWorkflow(@PathVariable Long id, RedirectAttributes ra) {
        WorkflowExecution we = workflowOrchestrator.startWorkflow(id, "UI");
        ra.addFlashAttribute("message", "Workflow execution #" + we.getId() + " started");
        return "redirect:/executions";
    }

    @GetMapping("/workflows/{id}/edit")
    public String editWorkflowForm(@PathVariable Long id, Model model, HttpSession session) {
        workspaceWebSupport.addModelAttrs(model, session);
        WorkflowDefinition wf = workflowService.get(id);
        String jobIds = wf.getSteps().stream()
                .map(s -> String.valueOf(s.getJob().getId()))
                .reduce((a, b) -> a + "," + b)
                .orElse("");
        model.addAttribute("pageTitle", definitionTitle("workflow", wf.getName()));
        model.addAttribute("activeNav", "workflows");
        model.addAttribute("workflow", wf);
        model.addAttribute("jobIds", jobIds);
        model.addAttribute("continueOnFailure", workflowService.isContinueOnFailure(wf));
        Long wsf = wf.getWorkspace() != null ? wf.getWorkspace().getId() : workspaceWebSupport.resolveFilter(session);
        model.addAttribute("jobs", jobService.findAll(wsf));
        return "workflows/edit";
    }

    @PostMapping("/workflows/{id}")
    public String updateWorkflow(@PathVariable Long id,
                                 @RequestParam String name,
                                 @RequestParam(required = false) String description,
                                 @RequestParam String jobIds,
                                 @RequestParam(value = "enabled", required = false) String enabledParam,
                                 @RequestParam(value = "continueOnFailure", defaultValue = "false") String continueOnFailureParam,
                                 RedirectAttributes ra) {
        List<Long> ids = Arrays.stream(jobIds.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Long::valueOf)
                .toList();
        boolean enabled = enabledParam != null;
        boolean continueOnFailure = "true".equalsIgnoreCase(continueOnFailureParam);
        workflowService.update(id, name, description, enabled, ids, continueOnFailure);
        ra.addFlashAttribute("message", "Workflow updated: " + name
                + " (" + (continueOnFailure ? "continue on failure" : "stop on failure") + ")");
        return "redirect:/workflows";
    }

    @GetMapping("/agents")
    public String agents(Model model, HttpSession session) {
        agentService.reconcileAllRunningJobs();
        workspaceWebSupport.addModelAttrs(model, session);
        model.addAttribute("pageTitle", "Agents");
        model.addAttribute("activeNav", "agents");
        model.addAttribute("agents", agentService.findAll());
        model.addAttribute("agentPools", agentPoolService.poolNamesByAgent());
        return "agents/list";
    }

    @GetMapping("/agents/{id}")
    public String agentLoad(@PathVariable Long id, Model model, HttpSession session) {
        agentService.reconcileRunningJobs(id);
        Agent agent = agentService.get(id);
        List<JobExecution> running = agentService.runningExecutions(id);
        Map<Long, String> runningFor = new LinkedHashMap<>();
        for (JobExecution exec : running) {
            runningFor.put(exec.getId(), runningFor(exec.getStartedAt()));
        }
        workspaceWebSupport.addModelAttrs(model, session);
        model.addAttribute("pageTitle", agent.getName());
        model.addAttribute("activeNav", "agents");
        model.addAttribute("agent", agent);
        model.addAttribute("running", running);
        model.addAttribute("runningFor", runningFor);
        return "agents/running";
    }

    private static String runningFor(Instant startedAt) {
        if (startedAt == null) {
            return "—";
        }
        Duration duration = Duration.between(startedAt, Instant.now());
        if (duration.isNegative()) {
            duration = Duration.ZERO;
        }
        long hours = duration.toHours();
        long minutes = duration.toMinutesPart();
        long seconds = duration.toSecondsPart();
        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        if (minutes > 0) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    @PostMapping("/agents/register")
    public String registerAgent(@RequestParam String name,
                                @RequestParam(defaultValue = "localhost") String hostname,
                                @RequestParam(defaultValue = "5") int capacity,
                                RedirectAttributes ra) {
        agentService.register(name, hostname, capacity);
        ra.addFlashAttribute("message", "Agent registered: " + name);
        return "redirect:/agents";
    }

    @PostMapping("/agents/{id}/delete")
    public String deleteAgent(@PathVariable Long id,
                              @RequestParam(defaultValue = "false") boolean force,
                              RedirectAttributes ra) {
        Agent agent = agentService.get(id);
        String name = agent.getName();
        try {
            agentService.delete(id, force);
            ra.addFlashAttribute("message", "Agent removed: " + name);
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            ra.addFlashAttribute("message",
                    "Cannot remove agent '" + name + "': "
                            + (ex.getReason() != null ? ex.getReason() : ex.getStatusCode().toString()));
        }
        return "redirect:/agents";
    }

    @GetMapping("/executions")
    public String executions(@RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "0") int wPage,
                             @RequestParam(defaultValue = "20") int size,
                             @RequestParam(required = false) String q,
                             @RequestParam(required = false) String status,
                             Model model,
                             HttpSession session) {
        Long wsf = workspaceWebSupport.resolveFilter(session);
        workspaceWebSupport.addModelAttrs(model, session);
        ExecutionStatus statusFilter = PageSupport.parseEnum(ExecutionStatus.class, status);
        Page<JobExecution> jobPage = executionService.searchJobExecutions(
                q, statusFilter, wsf, PageSupport.pageable(page, size));
        Page<WorkflowExecution> wfPage = executionService.searchWorkflowExecutions(
                q, statusFilter, wsf, PageSupport.pageable(wPage, size));
        model.addAttribute("pageTitle", "Executions");
        model.addAttribute("activeNav", "executions");
        model.addAttribute("jobExecutions", jobPage.getContent());
        model.addAttribute("workflowExecutions", wfPage.getContent());
        model.addAttribute("jobPage", jobPage);
        model.addAttribute("wfPage", wfPage);
        model.addAttribute("statuses", ExecutionStatus.values());
        model.addAttribute("statusFilter", status == null ? "" : status);

        Map<String, String> shared = new LinkedHashMap<>();
        if (statusFilter != null) {
            shared.put("status", statusFilter.name());
        }
        Map<String, String> jobExtra = new LinkedHashMap<>(shared);
        jobExtra.put("wPage", String.valueOf(wPage));
        PageSupport.addPaging(model, jobPage, q, jobExtra);

        Map<String, String> wfExtra = new LinkedHashMap<>(shared);
        wfExtra.put("page", String.valueOf(page));
        model.addAttribute("wPageBaseUrl",
                PageSupport.buildListUrl("/executions", q, size, wfExtra));
        model.addAttribute("pageParam", "wPage");
        return "executions/list";
    }

    @GetMapping("/executions/jobs/{id}")
    public String executionDetail(@PathVariable Long id, Model model) {
        model.addAttribute("pageTitle", "Execution #" + id);
        model.addAttribute("activeNav", "executions");
        model.addAttribute("execution", executionService.getJobExecution(id));
        return "executions/detail";
    }

    @PostMapping("/executions/jobs/{id}/cancel")
    public String cancelJobExecution(@PathVariable Long id, RedirectAttributes ra) {
        try {
            JobExecution exec = executionService.cancelJobExecution(id);
            ra.addFlashAttribute("message", "Execution #" + exec.getId() + " cancelled");
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            ra.addFlashAttribute("message",
                    "Cancel failed: " + (ex.getReason() != null ? ex.getReason() : ex.getStatusCode()));
        }
        return "redirect:/executions/jobs/" + id;
    }

    @PostMapping("/executions/jobs/{id}/requeue")
    public String requeueOrphanedJobExecution(@PathVariable Long id, RedirectAttributes ra) {
        try {
            JobExecution exec = executionService.requeueOrphanedJobExecution(id);
            ra.addFlashAttribute("message",
                    "Execution #" + exec.getId()
                            + " requeued (attempt " + exec.getAttempt()
                            + "). Note: original OS process may still be running on the agent host.");
        } catch (org.springframework.web.server.ResponseStatusException ex) {
            ra.addFlashAttribute("message",
                    "Requeue failed: " + (ex.getReason() != null ? ex.getReason() : ex.getStatusCode()));
        }
        return "redirect:/executions/jobs/" + id;
    }

    @GetMapping("/executions/workflows/{id}")
    public String workflowExecutionDetail(@PathVariable Long id, Model model) {
        model.addAttribute("pageTitle", "Workflow execution #" + id);
        model.addAttribute("activeNav", "executions");
        model.addAttribute("workflowExecution", executionService.getWorkflowExecution(id));
        model.addAttribute("stepExecutions",
                executionService.stepsForWorkflowExecution(id));
        return "executions/workflow-detail";
    }

    @PostMapping("/executions/workflows/{id}/restart")
    public String restartWorkflow(@PathVariable Long id,
                                  @RequestParam int fromStepOrder,
                                  RedirectAttributes ra) {
        WorkflowExecution we = workflowOrchestrator.restartFromStep(id, fromStepOrder);
        ra.addFlashAttribute("message",
                "Workflow #" + we.getId() + " restarted from step " + fromStepOrder);
        return "redirect:/executions/workflows/" + id;
    }

    @GetMapping("/schedules")
    public String schedules(@RequestParam(defaultValue = "0") int page,
                            @RequestParam(defaultValue = "20") int size,
                            @RequestParam(required = false) String q,
                            @RequestParam(required = false) String enabled,
                            @RequestParam(required = false) Long jobId,
                            @RequestParam(required = false) Long workflowId,
                            Model model,
                            HttpSession session) {
        Long wsf = workspaceWebSupport.resolveFilter(session);
        workspaceWebSupport.addModelAttrs(model, session);
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        Page<ScheduleDefinition> result = scheduleService.search(
                q, enabledFilter, wsf,
                PageSupport.pageable(page, size, Sort.by("name")));
        model.addAttribute("pageTitle", "Schedules");
        model.addAttribute("activeNav", "schedules");
        model.addAttribute("schedules", result.getContent());
        model.addAttribute("jobs", jobService.findAll(wsf));
        model.addAttribute("workflows", workflowService.findAll(wsf));
        model.addAttribute("enabledFilter", enabled == null ? "" : enabled);
        model.addAttribute("prefillJobId", jobId);
        model.addAttribute("prefillWorkflowId", workflowId);
        if (jobId != null) {
            try {
                var job = jobService.get(jobId);
                model.addAttribute("prefillScheduleName", "sched-" + job.getName());
                model.addAttribute("prefillTargetLabel", "Job: " + job.getName() + " (id=" + jobId + ")");
            } catch (Exception ignored) {
                model.addAttribute("prefillScheduleName", "sched-job-" + jobId);
                model.addAttribute("prefillTargetLabel", "Job id=" + jobId);
            }
        } else if (workflowId != null) {
            try {
                var wf = workflowService.get(workflowId);
                model.addAttribute("prefillScheduleName", "sched-" + wf.getName());
                model.addAttribute("prefillTargetLabel", "Workflow: " + wf.getName() + " (id=" + workflowId + ")");
            } catch (Exception ignored) {
                model.addAttribute("prefillScheduleName", "sched-wf-" + workflowId);
                model.addAttribute("prefillTargetLabel", "Workflow id=" + workflowId);
            }
        } else {
            model.addAttribute("prefillScheduleName", "");
            model.addAttribute("prefillTargetLabel", "");
        }
        Map<String, String> extra = new LinkedHashMap<>();
        if (enabledFilter != null) {
            extra.put("enabled", String.valueOf(enabledFilter));
        }
        PageSupport.addPaging(model, result, q, extra);
        return "schedules";
    }

    @PostMapping("/schedules")
    public String createSchedule(@RequestParam String name,
                                 @RequestParam String cronExpression,
                                 @RequestParam(required = false) Long jobId,
                                 @RequestParam(required = false) Long workflowId,
                                 @RequestParam(required = false) Long workspaceId,
                                 RedirectAttributes ra,
                                 HttpSession session) {
        Long wsf = workspaceId != null ? workspaceId : workspaceWebSupport.resolveFilter(session);
        scheduleService.create(name, cronExpression, jobId, workflowId, wsf);
        ra.addFlashAttribute("message", "Schedule created: " + name);
        return "redirect:/schedules";
    }

    @GetMapping("/schedules/{id}/edit")
    public String editScheduleForm(@PathVariable Long id, Model model, HttpSession session) {
        workspaceWebSupport.addModelAttrs(model, session);
        ScheduleDefinition schedule = scheduleService.get(id);
        model.addAttribute("pageTitle", definitionTitle("schedule", schedule.getName()));
        model.addAttribute("activeNav", "schedules");
        model.addAttribute("schedule", schedule);
        Long wsf = schedule.getWorkspace() != null ? schedule.getWorkspace().getId() : null;
        model.addAttribute("jobs", jobService.findAll(wsf));
        model.addAttribute("workflows", workflowService.findAll(wsf));
        return "schedules/edit";
    }

    @PostMapping("/schedules/{id}")
    public String updateSchedule(@PathVariable Long id,
                                 @RequestParam String name,
                                 @RequestParam String cronExpression,
                                 @RequestParam(required = false) Long jobId,
                                 @RequestParam(required = false) Long workflowId,
                                 @RequestParam(value = "enabled", required = false) String enabledParam,
                                 RedirectAttributes ra) {
        boolean enabled = enabledParam != null;
        scheduleService.update(id, name, cronExpression, jobId, workflowId, true, enabled);
        ra.addFlashAttribute("message", "Schedule updated: " + name);
        return "redirect:/schedules";
    }

    private String definitionTitle(String noun, String name) {
        return (workspaceWebSupport.canChange() ? "Edit " : "") + noun + ": " + name;
    }
}
