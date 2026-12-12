package com.enterprise.automation.engine;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.repo.WorkflowDefinitionRepository;
import com.enterprise.automation.repo.WorkflowExecutionRepository;
import com.enterprise.automation.security.WorkspaceAccess;
import com.enterprise.automation.service.AuditService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class WorkflowOrchestrator {

    private final WorkflowDefinitionRepository workflowDefinitionRepository;
    private final WorkflowExecutionRepository workflowExecutionRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final AuditService auditService;
    private final WorkspaceAccess workspaceAccess;

    public WorkflowOrchestrator(WorkflowDefinitionRepository workflowDefinitionRepository,
                                WorkflowExecutionRepository workflowExecutionRepository,
                                JobExecutionRepository jobExecutionRepository,
                                AuditService auditService,
                                WorkspaceAccess workspaceAccess) {
        this.workflowDefinitionRepository = workflowDefinitionRepository;
        this.workflowExecutionRepository = workflowExecutionRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.auditService = auditService;
        this.workspaceAccess = workspaceAccess;
    }

    @Transactional
    public WorkflowExecution startWorkflow(Long workflowId, String triggerSource) {
        WorkflowDefinition wf = workflowDefinitionRepository.findById(workflowId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workflow not found"));
        workspaceAccess.requireRun(wf.getWorkspace());
        if (!wf.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Workflow disabled");
        }
        if (wf.getSteps().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Workflow has no steps");
        }
        WorkflowExecution we = new WorkflowExecution();
        we.setWorkflow(wf);
        we.setStatus(ExecutionStatus.RUNNING);
        we.setTriggerSource(triggerSource);
        if (wf.getWorkspace() != null) {
            we.setWorkspaceId(wf.getWorkspace().getId());
        }
        WorkflowExecution saved = workflowExecutionRepository.save(we);
        enqueueReadySteps(saved, Map.of());
        auditService.record("WORKFLOW_START", "WorkflowExecution", saved.getId(), wf.getName());
        return saved;
    }

    /**
     * Restart a failed workflow from a given step order (inclusive).
     * Prior successful steps are kept; failed/cancelled executions from that step onward are left as history
     * and new executions are enqueued for remaining eligible steps.
     */
    @Transactional
    public WorkflowExecution restartFromStep(Long workflowExecutionId, int fromStepOrder) {
        WorkflowExecution we = workflowExecutionRepository.findById(workflowExecutionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workflow execution not found"));
        if (we.getWorkflow() != null) {
            workspaceAccess.requireRun(we.getWorkflow().getWorkspace());
        }
        if (we.getStatus() != ExecutionStatus.FAILED
                && we.getStatus() != ExecutionStatus.CANCELLED
                && we.getStatus() != ExecutionStatus.ORPHANED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Restart only allowed for FAILED, CANCELLED, or ORPHANED workflows (status="
                            + we.getStatus() + ")");
        }
        WorkflowDefinition def = we.getWorkflow();
        boolean stepExists = def.getSteps().stream().anyMatch(s -> s.getStepOrder() == fromStepOrder);
        if (!stepExists) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown step order: " + fromStepOrder);
        }

        List<JobExecution> history = jobExecutionRepository
                .findByWorkflowExecutionIdOrderByWorkflowStepOrderAscIdAsc(we.getId());
        // Soft-cancel any non-terminal steps at/after fromStepOrder that are stuck
        for (JobExecution ex : history) {
            if (ex.getWorkflowStepOrder() != null
                    && ex.getWorkflowStepOrder() >= fromStepOrder
                    && (ex.getStatus() == ExecutionStatus.QUEUED
                    || ex.getStatus() == ExecutionStatus.RUNNING
                    || ex.getStatus() == ExecutionStatus.WAITING
                    || ex.getStatus() == ExecutionStatus.ORPHANED)) {
                ex.setStatus(ExecutionStatus.CANCELLED);
                ex.setFinishedAt(Instant.now());
                ex.setErrorMessage("Cancelled for restart from step " + fromStepOrder);
            }
        }

        we.setStatus(ExecutionStatus.RUNNING);
        we.setFinishedAt(null);
        we.setMessage("Restarted from step " + fromStepOrder);
        Map<Integer, ExecutionStatus> latestByOrder = latestStatusByStep(we.getId());
        // Mark steps >= from as not done for enqueue purposes by treating only earlier successes as done
        Map<Integer, ExecutionStatus> retained = new HashMap<>();
        latestByOrder.forEach((order, status) -> {
            if (order < fromStepOrder && status == ExecutionStatus.SUCCESS) {
                retained.put(order, status);
            }
        });

        List<WorkflowStep> toStart = def.getSteps().stream()
                .filter(s -> s.getStepOrder() >= fromStepOrder)
                .filter(s -> conditionAllows(s, retained))
                .filter(s -> dependenciesMet(s, retained.keySet(), retained))
                .sorted(Comparator.comparingInt(WorkflowStep::getStepOrder))
                .toList();

        if (toStart.isEmpty()) {
            // enqueue the restart step itself even if condition is ALWAYS with deps on prior success
            def.getSteps().stream()
                    .filter(s -> s.getStepOrder() == fromStepOrder)
                    .findFirst()
                    .ifPresent(s -> enqueueStep(we, s));
        } else {
            WorkflowStep first = toStart.getFirst();
            if (first.isParallelGroup()) {
                toStart.stream()
                        .filter(s -> s.getStepOrder() == first.getStepOrder() || s.isParallelGroup())
                        .filter(s -> s.getStepOrder() >= fromStepOrder)
                        .filter(s -> dependenciesMet(s, retained.keySet(), retained))
                        .forEach(s -> enqueueStep(we, s));
            } else {
                enqueueStep(we, first);
            }
        }

        auditService.record("WORKFLOW_RESTART", "WorkflowExecution", we.getId(),
                "fromStep=" + fromStepOrder);
        return we;
    }

    @Transactional
    public void advanceRunningWorkflows() {
        List<WorkflowExecution> running = workflowExecutionRepository.findByStatusIn(
                EnumSet.of(ExecutionStatus.RUNNING, ExecutionStatus.WAITING));
        for (WorkflowExecution we : running) {
            advanceOne(we.getId());
        }
    }

    @Transactional
    public void advanceOne(Long workflowExecutionId) {
        WorkflowExecution we = workflowExecutionRepository.findById(workflowExecutionId).orElse(null);
        if (we == null || we.getStatus() == ExecutionStatus.SUCCESS || we.getStatus() == ExecutionStatus.FAILED) {
            return;
        }
        List<JobExecution> steps = jobExecutionRepository.findByWorkflowExecutionIdOrderByWorkflowStepOrderAscIdAsc(we.getId());
        Map<Integer, ExecutionStatus> latest = latestStatusByStep(we.getId());

        boolean anyOrphaned = steps.stream().anyMatch(s -> s.getStatus() == ExecutionStatus.ORPHANED);
        if (anyOrphaned) {
            we.setStatus(ExecutionStatus.ORPHANED);
            we.setFinishedAt(null);
            we.setMessage("One or more steps ORPHANED (agent lost mid-run). Cancel step, requeue step, or restart workflow.");
            return;
        }

        boolean anyActive = steps.stream().anyMatch(s ->
                s.getStatus() == ExecutionStatus.QUEUED || s.getStatus() == ExecutionStatus.RUNNING);
        if (anyActive) {
            we.setStatus(ExecutionStatus.RUNNING);
            return;
        }

        Set<Integer> completedOrders = latest.keySet();
        WorkflowDefinition def = we.getWorkflow();

        List<WorkflowStep> pending = def.getSteps().stream()
                .filter(st -> !latest.containsKey(st.getStepOrder())
                        || isRestartableFailure(latest.get(st.getStepOrder())))
                // only treat as pending if no SUCCESS yet for that order
                .filter(st -> latest.get(st.getStepOrder()) != ExecutionStatus.SUCCESS)
                // skip cancelled history unless we need re-run — cancelled without success = pending
                .filter(st -> {
                    ExecutionStatus stStatus = latest.get(st.getStepOrder());
                    return stStatus == null || stStatus == ExecutionStatus.FAILED || stStatus == ExecutionStatus.CANCELLED;
                })
                // if FAILED and no ON_FAILURE branch will handle it, workflow fails when nothing else runs
                .toList();

        // Build set of terminal success/fail for condition evaluation
        Map<Integer, ExecutionStatus> terminal = latest.entrySet().stream()
                .filter(e -> e.getValue() == ExecutionStatus.SUCCESS || e.getValue() == ExecutionStatus.FAILED)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        List<WorkflowStep> neverStarted = def.getSteps().stream()
                .filter(st -> !terminal.containsKey(st.getStepOrder())
                        && latest.get(st.getStepOrder()) != ExecutionStatus.SUCCESS)
                .filter(st -> latest.get(st.getStepOrder()) != ExecutionStatus.FAILED
                        || true) // failed steps are not re-enqueued automatically
                .filter(st -> !latest.containsKey(st.getStepOrder())
                        || latest.get(st.getStepOrder()) == ExecutionStatus.CANCELLED)
                .toList();

        List<WorkflowStep> candidates = def.getSteps().stream()
                .filter(st -> !hasSuccessfulExecution(we.getId(), st.getStepOrder()))
                .filter(st -> !hasActiveExecution(we.getId(), st.getStepOrder()))
                // do not auto re-run FAILED unless restart API used (FAILED counts as terminal for that path)
                .filter(st -> !hasFailedExecution(we.getId(), st.getStepOrder())
                        || conditionIsFailureHandler(st))
                .filter(st -> dependenciesMet(st, dependencyCompletions(terminal), terminal))
                .filter(st -> conditionAllows(st, terminal))
                .sorted(Comparator.comparingInt(WorkflowStep::getStepOrder))
                .toList();

        // Failure handlers: step with ON_FAILURE whose deps include a failed step
        List<WorkflowStep> failureHandlers = candidates.stream()
                .filter(st -> st.getStepCondition() == StepCondition.ON_FAILURE
                        || (st.getConditionExpression() != null
                        && st.getConditionExpression().toUpperCase().contains("FAILED")))
                .toList();

        List<WorkflowStep> normal = candidates.stream()
                .filter(st -> st.getStepCondition() != StepCondition.ON_FAILURE)
                .filter(st -> !hasFailedExecution(we.getId(), st.getStepOrder()))
                .toList();

        if (!normal.isEmpty()) {
            enqueueGroup(we, normal);
            we.setStatus(ExecutionStatus.RUNNING);
            return;
        }

        if (!failureHandlers.isEmpty() && terminal.values().stream().anyMatch(s -> s == ExecutionStatus.FAILED)) {
            // only enqueue handlers not yet run
            List<WorkflowStep> pendingHandlers = failureHandlers.stream()
                    .filter(st -> !hasSuccessfulExecution(we.getId(), st.getStepOrder())
                            && !hasActiveExecution(we.getId(), st.getStepOrder())
                            && !hasFailedExecution(we.getId(), st.getStepOrder()))
                    .toList();
            if (!pendingHandlers.isEmpty()) {
                enqueueGroup(we, pendingHandlers);
                we.setStatus(ExecutionStatus.RUNNING);
                return;
            }
        }

        // Terminal decision
        boolean anyFailed = terminal.values().stream().anyMatch(s -> s == ExecutionStatus.FAILED);
        boolean allRequiredDone = def.getSteps().stream()
                .filter(st -> st.getStepCondition() != StepCondition.ON_FAILURE)
                .allMatch(st -> hasSuccessfulExecution(we.getId(), st.getStepOrder())
                        || wasSkippedByCondition(st, terminal));

        if (allRequiredDone && !anyFailed) {
            we.setStatus(ExecutionStatus.SUCCESS);
            we.setFinishedAt(Instant.now());
            we.setMessage("All required steps completed");
            return;
        }

        if (anyFailed) {
            // if failure handlers all finished (success or fail), mark workflow failed
            boolean handlersPending = def.getSteps().stream()
                    .filter(st -> st.getStepCondition() == StepCondition.ON_FAILURE)
                    .filter(st -> conditionAllows(st, terminal))
                    .anyMatch(st -> !hasSuccessfulExecution(we.getId(), st.getStepOrder())
                            && !hasFailedExecution(we.getId(), st.getStepOrder()));
            if (!handlersPending) {
                we.setStatus(ExecutionStatus.FAILED);
                we.setFinishedAt(Instant.now());
                we.setMessage("Failed due to step failure");
            } else {
                we.setStatus(ExecutionStatus.RUNNING);
            }
            return;
        }

        if (completedOrders.isEmpty()) {
            enqueueReadySteps(we, Map.of());
        }
        we.setStatus(ExecutionStatus.RUNNING);
    }

    private void enqueueGroup(WorkflowExecution we, List<WorkflowStep> steps) {
        if (steps.isEmpty()) {
            return;
        }
        WorkflowStep first = steps.getFirst();
        if (first.isParallelGroup()) {
            int order = first.getStepOrder();
            steps.stream()
                    .filter(s -> s.isParallelGroup() || s.getStepOrder() == order)
                    .forEach(s -> {
                        if (!hasActiveExecution(we.getId(), s.getStepOrder())
                                && !hasSuccessfulExecution(we.getId(), s.getStepOrder())) {
                            enqueueStep(we, s);
                        }
                    });
        } else {
            if (!hasActiveExecution(we.getId(), first.getStepOrder())
                    && !hasSuccessfulExecution(we.getId(), first.getStepOrder())) {
                enqueueStep(we, first);
            }
        }
    }

    private void enqueueReadySteps(WorkflowExecution we, Map<Integer, ExecutionStatus> terminal) {
        WorkflowDefinition def = we.getWorkflow();
        List<WorkflowStep> roots = def.getSteps().stream()
                .filter(st -> st.getDependsOnOrders() == null || st.getDependsOnOrders().isBlank())
                .filter(st -> st.getStepCondition() != StepCondition.ON_FAILURE)
                .sorted(Comparator.comparingInt(WorkflowStep::getStepOrder))
                .toList();
        if (roots.isEmpty()) {
            return;
        }
        enqueueGroup(we, roots);
    }

    private void enqueueStep(WorkflowExecution we, WorkflowStep step) {
        JobExecution exec = new JobExecution();
        exec.setJob(step.getJob());
        exec.setStatus(ExecutionStatus.QUEUED);
        exec.setTriggerSource("WORKFLOW:" + we.getId());
        exec.setWorkflowExecutionId(we.getId());
        exec.setWorkflowStepOrder(step.getStepOrder());
        if (we.getWorkspaceId() != null) {
            exec.setWorkspaceId(we.getWorkspaceId());
        } else if (step.getJob() != null && step.getJob().getWorkspace() != null) {
            exec.setWorkspaceId(step.getJob().getWorkspace().getId());
        }
        jobExecutionRepository.save(exec);
    }

    private boolean dependenciesMet(WorkflowStep step, Set<Integer> completedDeps, Map<Integer, ExecutionStatus> terminal) {
        String deps = step.getDependsOnOrders();
        List<Integer> required = new ArrayList<>();
        if (deps == null || deps.isBlank()) {
            int prev = step.getStepOrder() - 1;
            if (prev >= 1) {
                required.add(prev);
            }
        } else {
            for (String part : deps.split(",")) {
                required.add(Integer.parseInt(part.trim()));
            }
        }
        for (int need : required) {
            ExecutionStatus st = terminal.get(need);
            if (st == null) {
                return false;
            }
            // dependency is "complete" if success or failure (branch conditions decide next)
            if (st != ExecutionStatus.SUCCESS && st != ExecutionStatus.FAILED) {
                return false;
            }
        }
        return true;
    }

    private Set<Integer> dependencyCompletions(Map<Integer, ExecutionStatus> terminal) {
        return terminal.keySet();
    }

    boolean conditionAllows(WorkflowStep step, Map<Integer, ExecutionStatus> terminal) {
        if (step.getConditionExpression() != null && !step.getConditionExpression().isBlank()) {
            return evaluateExpression(step.getConditionExpression(), terminal);
        }
        return switch (step.getStepCondition() == null ? StepCondition.ALWAYS : step.getStepCondition()) {
            case ALWAYS -> true;
            case ON_SUCCESS -> dependencyStatuses(step, terminal).stream().allMatch(s -> s == ExecutionStatus.SUCCESS);
            case ON_FAILURE -> dependencyStatuses(step, terminal).stream().anyMatch(s -> s == ExecutionStatus.FAILED);
        };
    }

    private List<ExecutionStatus> dependencyStatuses(WorkflowStep step, Map<Integer, ExecutionStatus> terminal) {
        String deps = step.getDependsOnOrders();
        List<Integer> required = new ArrayList<>();
        if (deps == null || deps.isBlank()) {
            int prev = step.getStepOrder() - 1;
            if (prev >= 1) {
                required.add(prev);
            }
        } else {
            for (String part : deps.split(",")) {
                required.add(Integer.parseInt(part.trim()));
            }
        }
        if (required.isEmpty()) {
            return List.of(ExecutionStatus.SUCCESS);
        }
        return required.stream().map(terminal::get).filter(Objects::nonNull).toList();
    }

    private boolean evaluateExpression(String expr, Map<Integer, ExecutionStatus> terminal) {
        String e = expr.trim().toUpperCase(Locale.ROOT);
        if (e.equals("STATUS:SUCCESS")) {
            return terminal.values().stream().allMatch(s -> s == ExecutionStatus.SUCCESS) && !terminal.isEmpty();
        }
        if (e.equals("STATUS:FAILED")) {
            return terminal.values().stream().anyMatch(s -> s == ExecutionStatus.FAILED);
        }
        if (e.startsWith("STEP:")) {
            // STEP:2=SUCCESS
            String rest = e.substring(5);
            String[] parts = rest.split("=");
            if (parts.length != 2) {
                return false;
            }
            int order = Integer.parseInt(parts[0].trim());
            ExecutionStatus want = ExecutionStatus.valueOf(parts[1].trim());
            return terminal.get(order) == want;
        }
        return true;
    }

    private boolean wasSkippedByCondition(WorkflowStep step, Map<Integer, ExecutionStatus> terminal) {
        if (!dependenciesMet(step, terminal.keySet(), terminal)) {
            return false;
        }
        return !conditionAllows(step, terminal);
    }

    private boolean conditionIsFailureHandler(WorkflowStep st) {
        return st.getStepCondition() == StepCondition.ON_FAILURE
                || (st.getConditionExpression() != null
                && st.getConditionExpression().toUpperCase(Locale.ROOT).contains("FAILED"));
    }

    private boolean isRestartableFailure(ExecutionStatus status) {
        return status == ExecutionStatus.FAILED
                || status == ExecutionStatus.CANCELLED
                || status == ExecutionStatus.ORPHANED;
    }

    private Map<Integer, ExecutionStatus> latestStatusByStep(Long workflowExecutionId) {
        List<JobExecution> all = jobExecutionRepository
                .findByWorkflowExecutionIdOrderByWorkflowStepOrderAscIdAsc(workflowExecutionId);
        Map<Integer, ExecutionStatus> map = new LinkedHashMap<>();
        for (JobExecution ex : all) {
            if (ex.getWorkflowStepOrder() != null) {
                // later rows overwrite — list is ordered by step then id; prefer non-cancelled if mixed
                map.put(ex.getWorkflowStepOrder(), ex.getStatus());
            }
        }
        return map;
    }

    /** Latest execution status for a step wins (supports restart re-runs). */
    private ExecutionStatus latestStepStatus(Long wfExecId, int stepOrder) {
        return jobExecutionRepository.findByWorkflowExecutionIdOrderByWorkflowStepOrderAscIdAsc(wfExecId).stream()
                .filter(e -> Objects.equals(e.getWorkflowStepOrder(), stepOrder))
                .reduce((a, b) -> b) // last in ordered list by step; among same step, highest id last if ordered by step only
                .map(JobExecution::getStatus)
                .orElse(null);
    }

    private boolean hasSuccessfulExecution(Long wfExecId, int stepOrder) {
        return latestStepStatus(wfExecId, stepOrder) == ExecutionStatus.SUCCESS;
    }

    private boolean hasFailedExecution(Long wfExecId, int stepOrder) {
        return latestStepStatus(wfExecId, stepOrder) == ExecutionStatus.FAILED;
    }

    private boolean hasActiveExecution(Long wfExecId, int stepOrder) {
        ExecutionStatus s = latestStepStatus(wfExecId, stepOrder);
        return s == ExecutionStatus.QUEUED || s == ExecutionStatus.RUNNING;
    }
}
