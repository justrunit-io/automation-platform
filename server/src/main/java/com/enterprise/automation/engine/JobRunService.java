package com.enterprise.automation.engine;

import com.enterprise.automation.domain.Agent;
import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.service.AgentService;
import com.enterprise.automation.service.EmailNotificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;

@Service
public class JobRunService {

    private final JobExecutionRepository jobExecutionRepository;
    private final AgentService agentService;
    private final JobExecutor jobExecutor;
    private final EmailNotificationService emailNotificationService;
    private final String executionMode;

    public JobRunService(JobExecutionRepository jobExecutionRepository,
                         AgentService agentService,
                         JobExecutor jobExecutor,
                         EmailNotificationService emailNotificationService,
                         @Value("${automation.execution.mode:local}") String executionMode) {
        this.jobExecutionRepository = jobExecutionRepository;
        this.agentService = agentService;
        this.jobExecutor = jobExecutor;
        this.emailNotificationService = emailNotificationService;
        this.executionMode = executionMode;
    }

    /**
     * local = control plane executes jobs; agent = wait for external agents to claim work.
     */
    public boolean isLocalMode() {
        return !"agent".equalsIgnoreCase(executionMode);
    }

    @Transactional
    public void processQueuedJobs() {
        if (!isLocalMode()) {
            return;
        }
        List<JobExecution> queued = jobExecutionRepository.findByStatusInOrderByQueuedAtAsc(
                EnumSet.of(ExecutionStatus.QUEUED));
        for (JobExecution exec : queued) {
            runOne(exec.getId());
        }
    }

    @Transactional
    public void runOne(Long executionId) {
        JobExecution exec = jobExecutionRepository.findById(executionId).orElse(null);
        if (exec == null || exec.getStatus() != ExecutionStatus.QUEUED) {
            return;
        }
        JobDefinition job = exec.getJob();
        var agentOpt = agentService.selectAgentForLocalExecution(job.getPreferredAgent());
        Agent agent = null;
        if (agentOpt.isPresent()) {
            agent = agentOpt.get();
            exec.setAgent(agent);
        }
        Long agentId = agent == null ? null : agent.getId();
        exec.setStatus(ExecutionStatus.RUNNING);
        exec.setStartedAt(Instant.now());
        jobExecutionRepository.saveAndFlush(exec);

        JobExecutor.ExecutionResult result = jobExecutor.execute(job, executionId);

        // Re-load: cancel may have set CANCELLED while process ran
        JobExecution current = jobExecutionRepository.findById(executionId).orElse(null);
        if (current == null) {
            refreshLoad(agentId);
            return;
        }
        if (current.getStatus() == ExecutionStatus.CANCELLED) {
            if (current.getLogOutput() == null && result != null) {
                current.setLogOutput(result.log() != null ? result.log() : result.error());
            }
            jobExecutionRepository.saveAndFlush(current);
            refreshLoad(agentId);
            return;
        }
        applyResult(current, job, result);
        jobExecutionRepository.saveAndFlush(current);
        refreshLoad(agentId);
    }

    private void refreshLoad(Long agentId) {
        if (agentId != null) {
            agentService.reconcileRunningJobs(agentId);
        }
    }

    private void applyResult(JobExecution exec, JobDefinition job,
                             JobExecutor.ExecutionResult result) {
        exec.setFinishedAt(Instant.now());
        // Prefer stdout/log; on failure also persist error text so detail page always has diagnostics
        String log = result.log();
        if ((log == null || log.isBlank()) && result.error() != null) {
            log = result.error();
        }
        exec.setLogOutput(truncate(log, 8000));
        if (result.success()) {
            exec.setStatus(ExecutionStatus.SUCCESS);
            exec.setErrorMessage(null);
        } else if (exec.getAttempt() <= job.getMaxRetries()) {
            exec.setAttempt(exec.getAttempt() + 1);
            exec.setStatus(ExecutionStatus.QUEUED);
            exec.setStartedAt(null);
            exec.setFinishedAt(null);
            exec.setErrorMessage(truncate("Retry after: " + result.error(), 1024));
            exec.setAgent(null);
        } else {
            exec.setStatus(ExecutionStatus.FAILED);
            exec.setErrorMessage(truncate(result.error(), 1024));
        }
        if (exec.getStatus() == ExecutionStatus.SUCCESS || exec.getStatus() == ExecutionStatus.FAILED) {
            emailNotificationService.notifyJobTerminal(exec);
        }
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
