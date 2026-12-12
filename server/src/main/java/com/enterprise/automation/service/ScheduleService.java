package com.enterprise.automation.service;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.ScheduleDefinition;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkflowDefinition;
import com.enterprise.automation.repo.ScheduleDefinitionRepository;
import com.enterprise.automation.security.WorkspaceAccess;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collection;
import java.util.List;
import java.util.Set;

@Service
public class ScheduleService {

    private final ScheduleDefinitionRepository repository;
    private final JobService jobService;
    private final WorkflowService workflowService;
    private final AuditService auditService;
    private final WorkspaceAccess workspaceAccess;
    private final WorkspaceService workspaceService;

    public ScheduleService(ScheduleDefinitionRepository repository,
                           JobService jobService,
                           WorkflowService workflowService,
                           AuditService auditService,
                           WorkspaceAccess workspaceAccess,
                           WorkspaceService workspaceService) {
        this.repository = repository;
        this.jobService = jobService;
        this.workflowService = workflowService;
        this.auditService = auditService;
        this.workspaceAccess = workspaceAccess;
        this.workspaceService = workspaceService;
    }

    private boolean adminAll() {
        return workspaceAccess.adminAll();
    }

    private Collection<Long> visibleIds() {
        Set<Long> ids = workspaceAccess.visibleWorkspaceIds();
        return ids.isEmpty() ? Set.of(-1L) : ids;
    }

    @Transactional(readOnly = true)
    public List<ScheduleDefinition> findAll() {
        return findAll(null);
    }

    @Transactional(readOnly = true)
    public List<ScheduleDefinition> findAll(Long filterWorkspaceId) {
        return repository.findAllScoped(adminAll(), visibleIds(), filterWorkspaceId);
    }

    @Transactional(readOnly = true)
    public Page<ScheduleDefinition> search(String q, Boolean enabled, Pageable pageable) {
        return search(q, enabled, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ScheduleDefinition> search(String q, Boolean enabled, Long filterWorkspaceId, Pageable pageable) {
        String query = StringUtils.hasText(q) ? q.trim() : null;
        return repository.search(query, enabled, adminAll(), visibleIds(), filterWorkspaceId, pageable);
    }

    @Transactional
    public ScheduleDefinition create(String name, String cron, Long jobId, Long workflowId) {
        return create(name, cron, jobId, workflowId, null);
    }

    @Transactional
    public ScheduleDefinition create(String name, String cron, Long jobId, Long workflowId, Long workspaceId) {
        try {
            CronExpression.parse(cron);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cron: " + ex.getMessage());
        }
        if (jobId == null && workflowId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "jobId or workflowId required");
        }
        Workspace workspace = workspaceService.resolveForCreate(workspaceId);
        workspaceAccess.requireManage(workspace);
        if (repository.existsByNameAndWorkspaceId(name, workspace.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Schedule name exists: " + name);
        }
        ScheduleDefinition s = new ScheduleDefinition();
        s.setName(name);
        s.setCronExpression(cron);
        s.setWorkspace(workspace);
        if (jobId != null) {
            JobDefinition job = jobService.get(jobId);
            requireSameWorkspace(workspace, job.getWorkspace(), "job");
            s.setJob(job);
        }
        if (workflowId != null) {
            WorkflowDefinition wf = workflowService.get(workflowId);
            requireSameWorkspace(workspace, wf.getWorkspace(), "workflow");
            s.setWorkflow(wf);
        }
        ScheduleDefinition saved = repository.save(s);
        auditService.record("CREATE", "ScheduleDefinition", saved.getId(), name,
                AuditChanges.snapshot(AuditChanges.schedule(saved)), workspaceId(saved));
        return saved;
    }

    private static void requireSameWorkspace(Workspace scheduleWs, Workspace targetWs, String label) {
        if (scheduleWs == null || targetWs == null || !scheduleWs.getId().equals(targetWs.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Schedule and " + label + " must be in the same workspace");
        }
    }

    @Transactional(readOnly = true)
    public ScheduleDefinition get(Long id) {
        ScheduleDefinition s = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Schedule not found: " + id));
        workspaceAccess.requireView(s.getWorkspace());
        return s;
    }

    @Transactional
    public ScheduleDefinition update(Long id, String name, String cron,
                                     Long jobId, Long workflowId, boolean replaceTargets,
                                     Boolean enabled) {
        ScheduleDefinition s = get(id);
        workspaceAccess.requireManage(s.getWorkspace());
        var before = AuditChanges.schedule(s);
        if (StringUtils.hasText(name) && !name.equals(s.getName())) {
            if (repository.existsByNameAndWorkspaceId(name.trim(), s.getWorkspace().getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Schedule name exists: " + name);
            }
            s.setName(name.trim());
        }
        if (StringUtils.hasText(cron)) {
            try {
                CronExpression.parse(cron);
            } catch (Exception ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cron: " + ex.getMessage());
            }
            s.setCronExpression(cron.trim());
            s.setNextFireAt(null);
        }
        if (replaceTargets) {
            s.setJob(jobId != null ? jobService.get(jobId) : null);
            s.setWorkflow(workflowId != null ? workflowService.get(workflowId) : null);
            if (s.getJob() == null && s.getWorkflow() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "jobId or workflowId required");
            }
            if (s.getJob() != null) {
                requireSameWorkspace(s.getWorkspace(), s.getJob().getWorkspace(), "job");
            }
            if (s.getWorkflow() != null) {
                requireSameWorkspace(s.getWorkspace(), s.getWorkflow().getWorkspace(), "workflow");
            }
        }
        if (enabled != null) {
            s.setEnabled(enabled);
        }
        auditService.record("UPDATE", "ScheduleDefinition", id, s.getName(),
                AuditChanges.between(before, AuditChanges.schedule(s)), workspaceId(s));
        return s;
    }

    private static Long workspaceId(ScheduleDefinition schedule) {
        return schedule.getWorkspace() == null ? null : schedule.getWorkspace().getId();
    }
}
