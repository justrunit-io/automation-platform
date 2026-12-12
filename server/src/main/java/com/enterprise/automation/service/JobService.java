package com.enterprise.automation.service;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.repo.JobDefinitionRepository;
import com.enterprise.automation.repo.JobExecutionRepository;
import com.enterprise.automation.repo.ScheduleDefinitionRepository;
import com.enterprise.automation.repo.WorkflowDefinitionRepository;
import com.enterprise.automation.security.WorkspaceAccess;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collection;
import java.util.List;
import java.util.Set;

@Service
public class JobService {

    private final JobDefinitionRepository repository;
    private final JobExecutionRepository executionRepository;
    private final ScheduleDefinitionRepository scheduleRepository;
    private final WorkflowDefinitionRepository workflowRepository;
    private final AuditService auditService;
    private final WorkspaceAccess workspaceAccess;
    private final WorkspaceService workspaceService;

    public JobService(JobDefinitionRepository repository,
                      JobExecutionRepository executionRepository,
                      ScheduleDefinitionRepository scheduleRepository,
                      WorkflowDefinitionRepository workflowRepository,
                      AuditService auditService,
                      WorkspaceAccess workspaceAccess,
                      WorkspaceService workspaceService) {
        this.repository = repository;
        this.executionRepository = executionRepository;
        this.scheduleRepository = scheduleRepository;
        this.workflowRepository = workflowRepository;
        this.auditService = auditService;
        this.workspaceAccess = workspaceAccess;
        this.workspaceService = workspaceService;
    }

    private boolean adminAll() {
        return workspaceAccess.adminAll();
    }

    private Collection<Long> visibleIds() {
        Set<Long> ids = workspaceAccess.visibleWorkspaceIds();
        // JPQL "in :empty" is problematic — use sentinel when empty and not admin
        return ids.isEmpty() ? Set.of(-1L) : ids;
    }

    @Transactional(readOnly = true)
    public List<JobDefinition> findAll() {
        return findAll(null);
    }

    @Transactional(readOnly = true)
    public List<JobDefinition> findAll(Long filterWorkspaceId) {
        return repository.findAllScoped(adminAll(), visibleIds(), filterWorkspaceId);
    }

    @Transactional(readOnly = true)
    public long count() {
        return count(null);
    }

    @Transactional(readOnly = true)
    public long count(Long filterWorkspaceId) {
        return repository.countScoped(adminAll(), visibleIds(), filterWorkspaceId);
    }

    @Transactional(readOnly = true)
    public Page<JobDefinition> search(String q, JobType type, Boolean enabled, Pageable pageable) {
        return search(q, type, enabled, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<JobDefinition> search(String q, JobType type, Boolean enabled,
                                      Long filterWorkspaceId, Pageable pageable) {
        String query = StringUtils.hasText(q) ? q.trim() : null;
        Page<JobDefinition> page = repository.search(query, type, enabled, adminAll(), visibleIds(), filterWorkspaceId, pageable);
        page.getContent().forEach(job -> workspaceService.prepareForView(job.getWorkspace()));
        return page;
    }

    @Transactional(readOnly = true)
    public JobDefinition get(Long id) {
        JobDefinition job = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found: " + id));
        workspaceAccess.requireView(job.getWorkspace());
        workspaceService.prepareForView(job.getWorkspace());
        return job;
    }

    /** Unscoped load for engine/internal use. */
    @Transactional(readOnly = true)
    public JobDefinition getInternal(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found: " + id));
    }

    @Transactional
    public JobDefinition create(JobDefinition job) {
        return create(job, null);
    }

    @Transactional
    public JobDefinition create(JobDefinition job, Long workspaceId) {
        Workspace workspace = job.getWorkspace() != null
                ? job.getWorkspace()
                : workspaceService.resolveForCreate(workspaceId);
        workspaceAccess.requireManage(workspace);
        if (repository.existsByNameAndWorkspaceId(job.getName(), workspace.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Job name already exists in workspace: " + job.getName());
        }
        job.setWorkspace(workspace);
        JobDefinition saved = repository.save(job);
        auditService.record("CREATE", "JobDefinition", saved.getId(), saved.getName(),
                AuditChanges.snapshot(AuditChanges.job(saved)), workspaceId(saved));
        return saved;
    }

    @Transactional
    public JobDefinition update(Long id, JobDefinition incoming) {
        JobDefinition existing = get(id);
        workspaceAccess.requireManage(existing.getWorkspace());
        var before = AuditChanges.job(existing);
        if (StringUtils.hasText(incoming.getName()) && !incoming.getName().equals(existing.getName())) {
            if (repository.existsByNameAndWorkspaceId(incoming.getName(), existing.getWorkspace().getId())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Job name already exists in workspace: " + incoming.getName());
            }
            existing.setName(incoming.getName().trim());
        }
        existing.setDescription(incoming.getDescription());
        existing.setJobType(incoming.getJobType());
        existing.setPayload(incoming.getPayload());
        existing.setPreferredAgent(incoming.getPreferredAgent());
        existing.setEnabled(incoming.isEnabled());
        existing.setMaxRetries(incoming.getMaxRetries());
        existing.setTimeoutSeconds(incoming.getTimeoutSeconds());
        existing.setMaxConcurrent(incoming.getMaxConcurrent());
        auditService.record("UPDATE", "JobDefinition", id, existing.getName(),
                AuditChanges.between(before, AuditChanges.job(existing)), workspaceId(existing));
        return existing;
    }

    /**
     * Admin only. Removes the job, its run history, and schedules or workflow steps that point at it.
     */
    @Transactional
    public void delete(Long id) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        JobDefinition job = get(id);
        String name = job.getName();
        Long workspaceId = workspaceId(job);
        executionRepository.deleteByJobId(id);
        scheduleRepository.deleteByJobId(id);
        workflowRepository.deleteStepsByJobId(id);
        repository.deleteById(id);
        auditService.record("DELETE", "JobDefinition", id, name, null, workspaceId);
    }

    private static Long workspaceId(JobDefinition job) {
        return job.getWorkspace() == null ? null : job.getWorkspace().getId();
    }
}
