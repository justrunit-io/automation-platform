package com.enterprise.automation.service;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.engine.ProcessRegistry;
import com.enterprise.automation.security.WorkspaceAccess;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.repo.WorkflowExecutionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

@Service
public class ExecutionService {

    private final JobExecutionRepository jobExecutionRepository;
    private final WorkflowExecutionRepository workflowExecutionRepository;
    private final JobService jobService;
    private final AuditService auditService;
    private final AgentService agentService;
    private final ProcessRegistry processRegistry;
    private final WorkspaceAccess workspaceAccess;

    public ExecutionService(JobExecutionRepository jobExecutionRepository,
                            WorkflowExecutionRepository workflowExecutionRepository,
                            JobService jobService,
                            AuditService auditService,
                            AgentService agentService,
                            ProcessRegistry processRegistry,
                            WorkspaceAccess workspaceAccess) {
        this.jobExecutionRepository = jobExecutionRepository;
        this.workflowExecutionRepository = workflowExecutionRepository;
        this.jobService = jobService;
        this.auditService = auditService;
        this.agentService = agentService;
        this.processRegistry = processRegistry;
        this.workspaceAccess = workspaceAccess;
    }

    private boolean adminAll() {
        return workspaceAccess.adminAll();
    }

    private java.util.Collection<Long> visibleIds() {
        java.util.Set<Long> ids = workspaceAccess.visibleWorkspaceIds();
        return ids.isEmpty() ? java.util.Set.of(-1L) : ids;
    }

    @Transactional
    public JobExecution enqueueJob(Long jobId, String triggerSource) {
        JobDefinition job = jobService.get(jobId);
        workspaceAccess.requireRun(job.getWorkspace());
        if (!job.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Job is disabled: " + job.getName());
        }
        long active = jobExecutionRepository.countByJobIdAndStatusIn(
                jobId, EnumSet.of(ExecutionStatus.QUEUED, ExecutionStatus.RUNNING));
        if (active >= job.getMaxConcurrent()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Max concurrent executions reached for job: " + job.getName());
        }
        JobExecution exec = new JobExecution();
        exec.setJob(job);
        exec.setTriggerSource(triggerSource);
        exec.setStatus(ExecutionStatus.QUEUED);
        if (job.getWorkspace() != null) {
            exec.setWorkspaceId(job.getWorkspace().getId());
        }
        JobExecution saved = jobExecutionRepository.save(exec);
        auditService.record("ENQUEUE", "JobExecution", saved.getId(), job.getName());
        return saved;
    }

    @Transactional(readOnly = true)
    public JobExecution getJobExecution(Long id) {
        JobExecution exec = jobExecutionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Execution not found"));
        if (exec.getJob() != null) {
            workspaceAccess.requireView(exec.getJob().getWorkspace());
        }
        return exec;
    }

    private void requireRun(JobExecution exec) {
        if (exec.getJob() != null && exec.getJob().getWorkspace() != null) {
            workspaceAccess.requireRun(exec.getJob().getWorkspace());
        }
    }

    @Transactional(readOnly = true)
    public List<JobExecution> recentJobExecutions(int limit) {
        return recentJobExecutions(limit, null);
    }

    @Transactional(readOnly = true)
    public List<JobExecution> recentJobExecutions(int limit, Long filterWorkspaceId) {
        return jobExecutionRepository.findRecentScoped(adminAll(), visibleIds(), filterWorkspaceId,
                PageRequest.of(0, limit));
    }

    @Transactional(readOnly = true)
    public Page<JobExecution> searchJobExecutions(String q, ExecutionStatus status, Pageable pageable) {
        return searchJobExecutions(q, status, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<JobExecution> searchJobExecutions(String q, ExecutionStatus status, Long filterWorkspaceId,
                                                  Pageable pageable) {
        String query = StringUtils.hasText(q) ? q.trim() : null;
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "queuedAt"));
        return jobExecutionRepository.search(query, status, adminAll(), visibleIds(), filterWorkspaceId, sorted);
    }

    @Transactional(readOnly = true)
    public Page<WorkflowExecution> searchWorkflowExecutions(String q, ExecutionStatus status, Pageable pageable) {
        return searchWorkflowExecutions(q, status, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<WorkflowExecution> searchWorkflowExecutions(String q, ExecutionStatus status,
                                                            Long filterWorkspaceId, Pageable pageable) {
        String query = StringUtils.hasText(q) ? q.trim() : null;
        Pageable sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "startedAt"));
        return workflowExecutionRepository.search(query, status, adminAll(), visibleIds(), filterWorkspaceId, sorted);
    }

    @Transactional(readOnly = true)
    public List<JobExecution> queuedAndRunning() {
        return jobExecutionRepository.findByStatusInOrderByQueuedAtAsc(
                EnumSet.of(ExecutionStatus.QUEUED, ExecutionStatus.RUNNING));
    }

    @Transactional(readOnly = true)
    public long countByStatus(ExecutionStatus status) {
        return countByStatus(status, null);
    }

    @Transactional(readOnly = true)
    public long countByStatus(ExecutionStatus status, Long filterWorkspaceId) {
        return jobExecutionRepository.countByStatusScoped(status, adminAll(), visibleIds(), filterWorkspaceId);
    }

    @Transactional(readOnly = true)
    public List<WorkflowExecution> recentWorkflows(int limit) {
        return recentWorkflows(limit, null);
    }

    @Transactional(readOnly = true)
    public List<WorkflowExecution> recentWorkflows(int limit, Long filterWorkspaceId) {
        return workflowExecutionRepository.findRecentScoped(adminAll(), visibleIds(), filterWorkspaceId,
                PageRequest.of(0, limit));
    }

    @Transactional(readOnly = true)
    public WorkflowExecution getWorkflowExecution(Long id) {
        WorkflowExecution we = workflowExecutionRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workflow execution not found"));
        if (we.getWorkflow() != null) {
            workspaceAccess.requireView(we.getWorkflow().getWorkspace());
        }
        return we;
    }

    @Transactional(readOnly = true)
    public List<JobExecution> stepsForWorkflowExecution(Long workflowExecutionId) {
        return jobExecutionRepository.findByWorkflowExecutionIdOrderByWorkflowStepOrderAscIdAsc(workflowExecutionId);
    }

    /**
     * Cancel a queued, running, or orphaned execution.
     * <ul>
     *   <li>QUEUED → CANCELLED immediately</li>
     *   <li>RUNNING → destroy local process if tracked + mark CANCELLED; agents observe cancel on complete/poll</li>
     *   <li>ORPHANED → CANCELLED (OS process may still be running on the dead agent host — operator responsibility)</li>
     * </ul>
     */
    @Transactional
    public JobExecution cancelJobExecution(Long id) {
        JobExecution exec = getJobExecution(id);
        requireRun(exec);
        ExecutionStatus status = exec.getStatus();
        if (status == ExecutionStatus.CANCELLED) {
            return exec;
        }
        if (status == ExecutionStatus.SUCCESS || status == ExecutionStatus.FAILED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot cancel execution in terminal status: " + status);
        }
        if (status == ExecutionStatus.WAITING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot cancel WAITING workflow step directly; cancel the parent workflow or wait");
        }

        boolean killed = false;
        Long agentId = exec.getAgent() == null ? null : exec.getAgent().getId();
        if (status == ExecutionStatus.RUNNING) {
            killed = processRegistry.kill(id);
        }

        exec.setStatus(ExecutionStatus.CANCELLED);
        exec.setFinishedAt(Instant.now());
        String note = killed
                ? "Cancelled and process kill signalled"
                : (status == ExecutionStatus.QUEUED
                ? "Cancelled while queued"
                : (status == ExecutionStatus.ORPHANED
                ? "Cancelled after orphan (OS process may still run on agent host)"
                : "Cancelled (agent should stop; process kill if local)"));
        if (exec.getErrorMessage() == null || exec.getErrorMessage().isBlank()) {
            exec.setErrorMessage(note);
        } else {
            exec.setErrorMessage(note + "; prior: " + exec.getErrorMessage());
        }
        auditService.record("CANCEL", "JobExecution", exec.getId(), note);
        jobExecutionRepository.saveAndFlush(exec);
        if (agentId != null) {
            agentService.reconcileRunningJobs(agentId);
        }
        refreshParentWorkflowAfterOrphanResolution(exec);
        return exec;
    }

    /**
     * Mark RUNNING executions claimed by the given agents as {@link ExecutionStatus#ORPHANED}.
     * Does not requeue — operators decide cancel vs requeue (OS process may still be running).
     *
     * @return number of job executions marked orphaned
     */
    @Transactional
    public int markOrphanedForAgents(List<Agent> agents, String reason) {
        if (agents == null || agents.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (Agent agent : agents) {
            List<JobExecution> running = jobExecutionRepository.findByAgentIdAndStatusIn(
                    agent.getId(), EnumSet.of(ExecutionStatus.RUNNING));
            for (JobExecution exec : running) {
                markOneOrphaned(exec, agent, reason);
                count++;
            }
        }
        return count;
    }

    /**
     * Safety net: any RUNNING execution whose agent is already OFFLINE becomes ORPHANED.
     */
    @Transactional
    public int markOrphanedForOfflineAgents() {
        int count = 0;
        for (Agent agent : agentService.findAll()) {
            if (agent.getStatus() != AgentStatus.OFFLINE) {
                continue;
            }
            List<JobExecution> running = jobExecutionRepository.findByAgentIdAndStatusIn(
                    agent.getId(), EnumSet.of(ExecutionStatus.RUNNING));
            for (JobExecution exec : running) {
                markOneOrphaned(exec, agent, "Agent offline while execution RUNNING");
                count++;
            }
        }
        return count;
    }

    private void markOneOrphaned(JobExecution exec, Agent agent, String reason) {
        if (exec.getStatus() != ExecutionStatus.RUNNING) {
            return;
        }
        String agentName = agent != null ? agent.getName() : "unknown";
        String msg = "Orphaned: agent '" + agentName + "' offline before complete. "
                + "OS command/process may still be running on that host. "
                + "Cancel or Requeue from the UI. "
                + (reason != null ? "(" + reason + ")" : "");
        exec.setStatus(ExecutionStatus.ORPHANED);
        exec.setFinishedAt(Instant.now());
        exec.setErrorMessage(truncate(msg, 1024));
        jobExecutionRepository.saveAndFlush(exec);
        if (agent != null && agent.getId() != null) {
            agentService.reconcileRunningJobs(agent.getId());
        }
        auditService.record("ORPHAN", "JobExecution", exec.getId(), agentName);

        if (exec.getWorkflowExecutionId() != null) {
            workflowExecutionRepository.findById(exec.getWorkflowExecutionId()).ifPresent(we -> {
                if (we.getStatus() == ExecutionStatus.RUNNING
                        || we.getStatus() == ExecutionStatus.WAITING
                        || we.getStatus() == ExecutionStatus.ORPHANED) {
                    we.setStatus(ExecutionStatus.ORPHANED);
                    we.setMessage("Step orphaned (agent lost mid-run); cancel or restart from UI");
                    we.setFinishedAt(null);
                    workflowExecutionRepository.saveAndFlush(we);
                }
            });
        }
    }

    /**
     * Requeue an orphaned execution so another agent (or the same after restart) can claim it.
     * Warning: if the original OS process is still running, this may double-execute COMMAND work.
     */
    @Transactional
    public JobExecution requeueOrphanedJobExecution(Long id) {
        JobExecution exec = getJobExecution(id);
        requireRun(exec);
        if (exec.getStatus() != ExecutionStatus.ORPHANED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only ORPHANED executions can be requeued (status=" + exec.getStatus() + ")");
        }
        String prior = exec.getErrorMessage();
        exec.setStatus(ExecutionStatus.QUEUED);
        exec.setStartedAt(null);
        exec.setFinishedAt(null);
        exec.setAgent(null);
        exec.setAttempt(exec.getAttempt() + 1);
        exec.setErrorMessage(truncate(
                "Requeued after orphan"
                        + (prior != null && !prior.isBlank() ? "; prior: " + prior : ""),
                1024));
        auditService.record("REQUEUE_ORPHAN", "JobExecution", exec.getId(), "attempt=" + exec.getAttempt());

        if (exec.getWorkflowExecutionId() != null) {
            workflowExecutionRepository.findById(exec.getWorkflowExecutionId()).ifPresent(we -> {
                we.setStatus(ExecutionStatus.RUNNING);
                we.setFinishedAt(null);
                we.setMessage("Step requeued after orphan");
            });
        }
        return exec;
    }

    @Transactional(readOnly = true)
    public List<JobExecution> listOrphanedJobExecutions() {
        List<JobExecution> all = jobExecutionRepository.findByStatus(ExecutionStatus.ORPHANED);
        if (adminAll()) {
            return all;
        }
        return all.stream()
                .filter(e -> e.getJob() != null && workspaceAccess.canView(e.getJob().getWorkspace()))
                .toList();
    }

    private void refreshParentWorkflowAfterOrphanResolution(JobExecution exec) {
        if (exec.getWorkflowExecutionId() == null) {
            return;
        }
        workflowExecutionRepository.findById(exec.getWorkflowExecutionId()).ifPresent(we -> {
            if (we.getStatus() != ExecutionStatus.ORPHANED) {
                return;
            }
            List<JobExecution> steps = jobExecutionRepository
                    .findByWorkflowExecutionIdOrderByWorkflowStepOrderAscIdAsc(we.getId());
            boolean stillOrphaned = steps.stream().anyMatch(s -> s.getStatus() == ExecutionStatus.ORPHANED);
            if (!stillOrphaned) {
                // Leave non-terminal so engine/operator can advance or restart
                boolean anyActive = steps.stream().anyMatch(s ->
                        s.getStatus() == ExecutionStatus.QUEUED || s.getStatus() == ExecutionStatus.RUNNING);
                if (anyActive) {
                    we.setStatus(ExecutionStatus.RUNNING);
                    we.setMessage("Orphan step resolved; work active again");
                } else {
                    we.setStatus(ExecutionStatus.FAILED);
                    we.setFinishedAt(Instant.now());
                    we.setMessage("Orphan step cancelled; restart workflow from failed step if needed");
                }
            }
        });
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        if (s.length() <= max) {
            return s;
        }
        return s.substring(0, max - 20) + "\n...[truncated]";
    }
}
