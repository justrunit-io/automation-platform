package com.enterprise.automation.engine;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.repo.ScheduleDefinitionRepository;
import com.enterprise.automation.service.AgentService;
import com.enterprise.automation.service.AuditService;
import com.enterprise.automation.service.ExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

@Component
public class AutomationEngine {

    private static final Logger log = LoggerFactory.getLogger(AutomationEngine.class);

    private final SchedulerLeaseService leaseService;
    private final JobExecutionRepository jobExecutionRepository;
    private final ScheduleDefinitionRepository scheduleRepository;
    private final AgentService agentService;
    private final WorkflowOrchestrator workflowOrchestrator;
    private final AuditService auditService;
    private final JobRunService jobRunService;
    private final ExecutionService executionService;

    public AutomationEngine(SchedulerLeaseService leaseService,
                            JobExecutionRepository jobExecutionRepository,
                            ScheduleDefinitionRepository scheduleRepository,
                            AgentService agentService,
                            WorkflowOrchestrator workflowOrchestrator,
                            AuditService auditService,
                            JobRunService jobRunService,
                            ExecutionService executionService) {
        this.leaseService = leaseService;
        this.jobExecutionRepository = jobExecutionRepository;
        this.scheduleRepository = scheduleRepository;
        this.agentService = agentService;
        this.workflowOrchestrator = workflowOrchestrator;
        this.auditService = auditService;
        this.jobRunService = jobRunService;
        this.executionService = executionService;
    }

    @Scheduled(fixedDelayString = "${automation.scheduler.tick-ms:2000}")
    public void tick() {
        if (!leaseService.tryAcquire()) {
            return;
        }
        try {
            if (jobRunService.isLocalMode()) {
                // In-process execution: keep seeded/local agents visible as ONLINE
                agentService.touchAllAgentsOnline();
            } else {
                List<Agent> newlyOffline = agentService.markStaleAgentsOffline(Instant.now().minusSeconds(45));
                int orphaned = executionService.markOrphanedForAgents(newlyOffline,
                        "Agent heartbeat stale; marked offline");
                // Safety net for any RUNNING work still tied to an offline agent
                orphaned += executionService.markOrphanedForOfflineAgents();
                if (orphaned > 0) {
                    log.warn("Marked {} job execution(s) ORPHANED after agent loss", orphaned);
                }
            }
            // Load is a copy of RUNNING rows. Repair it even when a claim and a complete overlapped.
            agentService.reconcileAllRunningJobs();
            processSchedules();
            jobRunService.processQueuedJobs();
            workflowOrchestrator.advanceRunningWorkflows();
        } catch (Exception ex) {
            log.error("Scheduler tick failed", ex);
        }
    }

    /** Exposed for tests and manual ops. */
    public void processQueuedJobs() {
        jobRunService.processQueuedJobs();
    }

    @Transactional
    public void processSchedules() {
        Instant now = Instant.now();
        ZonedDateTime zdt = ZonedDateTime.ofInstant(now, ZoneId.systemDefault());
        for (ScheduleDefinition schedule : scheduleRepository.findByEnabledTrue()) {
            try {
                CronExpression cron = CronExpression.parse(schedule.getCronExpression());
                if (schedule.getNextFireAt() == null) {
                    ZonedDateTime next = cron.next(zdt.minusSeconds(1));
                    if (next != null) {
                        schedule.setNextFireAt(next.toInstant());
                    }
                }
                if (schedule.getNextFireAt() != null && !schedule.getNextFireAt().isAfter(now)) {
                    fireSchedule(schedule);
                    ZonedDateTime next = cron.next(zdt);
                    schedule.setLastFiredAt(now);
                    schedule.setNextFireAt(next != null ? next.toInstant() : null);
                }
            } catch (Exception ex) {
                log.warn("Invalid schedule {}: {}", schedule.getName(), ex.getMessage());
            }
        }
    }

    private void fireSchedule(ScheduleDefinition schedule) {
        if (schedule.getJob() != null && schedule.getJob().isEnabled()) {
            JobExecution exec = new JobExecution();
            exec.setJob(schedule.getJob());
            exec.setTriggerSource("SCHEDULE:" + schedule.getName());
            exec.setStatus(ExecutionStatus.QUEUED);
            if (schedule.getJob().getWorkspace() != null) {
                exec.setWorkspaceId(schedule.getJob().getWorkspace().getId());
            } else if (schedule.getWorkspace() != null) {
                exec.setWorkspaceId(schedule.getWorkspace().getId());
            }
            jobExecutionRepository.save(exec);
            auditService.record("SCHEDULE_FIRE", "JobExecution", exec.getId(), schedule.getName());
        }
        if (schedule.getWorkflow() != null && schedule.getWorkflow().isEnabled()) {
            workflowOrchestrator.startWorkflow(schedule.getWorkflow().getId(), "SCHEDULE:" + schedule.getName());
        }
    }
}
