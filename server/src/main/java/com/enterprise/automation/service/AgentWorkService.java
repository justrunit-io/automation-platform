package com.enterprise.automation.service;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.repo.JobExecutionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class AgentWorkService {

    private final JobExecutionRepository jobExecutionRepository;
    private final AgentService agentService;
    private final AgentPoolService agentPoolService;
    private final AuditService auditService;
    private final EmailNotificationService emailNotificationService;

    public AgentWorkService(JobExecutionRepository jobExecutionRepository,
                            AgentService agentService,
                            AgentPoolService agentPoolService,
                            AuditService auditService,
                            EmailNotificationService emailNotificationService) {
        this.jobExecutionRepository = jobExecutionRepository;
        this.agentService = agentService;
        this.agentPoolService = agentPoolService;
        this.auditService = auditService;
        this.emailNotificationService = emailNotificationService;
    }

    @Transactional
    public Optional<JobExecution> claimNext(String agentName) {
        Agent agent = agentService.lockForClaim(agentName);
        int running = agentService.reconcileRunningJobs(agent.getId());
        if (running >= agent.getCapacity()) {
            return Optional.empty();
        }

        List<Long> eligible = eligibleQueuedIds(agentName);
        Instant startedAt = Instant.now();
        for (Long executionId : eligible) {
            Agent managed = agentService.get(agent.getId());
            int updated = jobExecutionRepository.claimIfQueued(
                    executionId, managed, startedAt, ExecutionStatus.RUNNING, ExecutionStatus.QUEUED);
            if (updated != 1) {
                continue;
            }
            agentService.reconcileRunningJobs(agent.getId());
            auditService.record("AGENT_CLAIM", "JobExecution", executionId, agentName);
            return jobExecutionRepository.findById(executionId);
        }
        return Optional.empty();
    }

    /**
     * Decide eligibility before the claim update. That update clears the persistence context.
     */
    private List<Long> eligibleQueuedIds(String agentName) {
        List<JobExecution> queued = jobExecutionRepository.findByStatusInOrderByQueuedAtAsc(
                EnumSet.of(ExecutionStatus.QUEUED));
        Map<Long, Set<String>> poolMembers = new HashMap<>();
        List<Long> eligible = new java.util.ArrayList<>();
        for (JobExecution exec : queued) {
            if (exec.getStatus() != ExecutionStatus.QUEUED) {
                continue;
            }
            if (agentMayClaim(agentName, exec.getJob(), poolMembers)) {
                eligible.add(exec.getId());
            }
        }
        return eligible;
    }

    @Transactional
    public JobExecution complete(String agentName, Long executionId, boolean success, String log, String error) {
        JobExecution exec = jobExecutionRepository.findById(executionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Execution not found"));

        // Cancel won the race — keep CANCELLED, optionally attach log
        if (exec.getStatus() == ExecutionStatus.CANCELLED) {
            if (log != null && !log.isBlank()) {
                exec.setLogOutput(log);
            }
            return exec;
        }

        if (exec.getStatus() != ExecutionStatus.RUNNING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Execution is not RUNNING");
        }
        if (exec.getAgent() == null || !agentName.equals(exec.getAgent().getName())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Execution not claimed by this agent");
        }

        Agent agent = exec.getAgent();
        Long agentId = agent.getId();
        agentService.heartbeat(agentName);
        JobDefinition job = exec.getJob();
        String combinedLog = log;
        if ((combinedLog == null || combinedLog.isBlank()) && error != null) {
            combinedLog = error;
        }
        exec.setLogOutput(truncate(combinedLog, 8000));

        if (success) {
            exec.setFinishedAt(Instant.now());
            exec.setStatus(ExecutionStatus.SUCCESS);
            exec.setErrorMessage(null);
        } else if (exec.getAttempt() <= job.getMaxRetries()) {
            exec.setAttempt(exec.getAttempt() + 1);
            exec.setStatus(ExecutionStatus.QUEUED);
            exec.setStartedAt(null);
            exec.setFinishedAt(null);
            exec.setErrorMessage(truncate("Retry after agent error: " + error, 1024));
            exec.setAgent(null);
        } else {
            exec.setFinishedAt(Instant.now());
            exec.setStatus(ExecutionStatus.FAILED);
            exec.setErrorMessage(truncate(error, 1024));
        }
        jobExecutionRepository.saveAndFlush(exec);
        agentService.reconcileRunningJobs(agentId);
        auditService.record("AGENT_COMPLETE", "JobExecution", exec.getId(),
                success ? "SUCCESS" : String.valueOf(exec.getStatus()));
        if (exec.getStatus() == ExecutionStatus.SUCCESS || exec.getStatus() == ExecutionStatus.FAILED) {
            emailNotificationService.notifyJobTerminal(exec);
        }
        return exec;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> toWorkDto(JobExecution exec) {
        JobDefinition job = exec.getJob();
        return Map.of(
                "executionId", exec.getId(),
                "jobId", job.getId(),
                "jobName", job.getName(),
                "jobType", job.getJobType().name(),
                "payload", job.getPayload() == null ? "" : job.getPayload(),
                "timeoutSeconds", job.getTimeoutSeconds(),
                "attempt", exec.getAttempt()
        );
    }

    /**
     * Preferred agent is a hard pin. Otherwise a workspace pool admits only its members.
     * A workspace with no pool keeps the previous rule: any online agent.
     */
    private boolean agentMayClaim(String agentName, JobDefinition job, Map<Long, Set<String>> poolMembers) {
        String preferred = job.getPreferredAgent();
        if (preferred != null && !preferred.isBlank()) {
            return preferred.equals(agentName);
        }
        if (job.getWorkspace() == null || job.getWorkspace().getAgentPool() == null) {
            return true;
        }
        Long poolId = job.getWorkspace().getAgentPool().getId();
        Set<String> members = poolMembers.computeIfAbsent(poolId, agentPoolService::memberNames);
        return members.contains(agentName);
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
