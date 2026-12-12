package com.enterprise.automation.service;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.StepCondition;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkflowDefinition;
import com.enterprise.automation.domain.WorkflowStep;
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
public class WorkflowService {

    private final WorkflowDefinitionRepository repository;
    private final JobService jobService;
    private final AuditService auditService;
    private final WorkspaceAccess workspaceAccess;
    private final WorkspaceService workspaceService;

    public WorkflowService(WorkflowDefinitionRepository repository,
                           JobService jobService,
                           AuditService auditService,
                           WorkspaceAccess workspaceAccess,
                           WorkspaceService workspaceService) {
        this.repository = repository;
        this.jobService = jobService;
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
    public List<WorkflowDefinition> findAll() {
        return findAll(null);
    }

    @Transactional(readOnly = true)
    public List<WorkflowDefinition> findAll(Long filterWorkspaceId) {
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
    public Page<WorkflowDefinition> search(String q, Boolean enabled, Pageable pageable) {
        return search(q, enabled, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<WorkflowDefinition> search(String q, Boolean enabled, Long filterWorkspaceId, Pageable pageable) {
        String query = StringUtils.hasText(q) ? q.trim() : null;
        return repository.search(query, enabled, adminAll(), visibleIds(), filterWorkspaceId, pageable);
    }

    @Transactional(readOnly = true)
    public WorkflowDefinition get(Long id) {
        WorkflowDefinition wf = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workflow not found"));
        workspaceAccess.requireView(wf.getWorkspace());
        return wf;
    }

    @Transactional
    public WorkflowDefinition create(String name, String description, List<Long> jobIdsInOrder) {
        return create(name, description, jobIdsInOrder, false, null);
    }

    @Transactional
    public WorkflowDefinition create(String name, String description, List<Long> jobIdsInOrder,
                                     boolean continueOnFailure) {
        return create(name, description, jobIdsInOrder, continueOnFailure, null);
    }

    @Transactional
    public WorkflowDefinition create(String name, String description, List<Long> jobIdsInOrder,
                                     boolean continueOnFailure, Long workspaceId) {
        Workspace workspace = workspaceService.resolveForCreate(workspaceId);
        workspaceAccess.requireManage(workspace);
        if (repository.findByNameAndWorkspaceId(name, workspace.getId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Workflow exists: " + name);
        }
        if (jobIdsInOrder == null || jobIdsInOrder.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Workflow must have at least one job step");
        }
        WorkflowDefinition wf = new WorkflowDefinition();
        wf.setName(name);
        wf.setDescription(description);
        wf.setWorkspace(workspace);
        addSerialSteps(wf, jobIdsInOrder, continueOnFailure, workspace);
        WorkflowDefinition saved = repository.save(wf);
        auditService.record("CREATE", "WorkflowDefinition", saved.getId(), name,
                AuditChanges.snapshot(AuditChanges.workflow(saved)), workspaceId(saved));
        return saved;
    }

    @Transactional
    public WorkflowDefinition update(Long id, String name, String description, Boolean enabled,
                                     List<Long> jobIdsInOrder) {
        return update(id, name, description, enabled, jobIdsInOrder, null);
    }

    @Transactional
    public WorkflowDefinition update(Long id, String name, String description, Boolean enabled,
                                     List<Long> jobIdsInOrder, Boolean continueOnFailure) {
        WorkflowDefinition wf = get(id);
        workspaceAccess.requireManage(wf.getWorkspace());
        var before = AuditChanges.workflow(wf);
        if (StringUtils.hasText(name) && !name.equals(wf.getName())) {
            repository.findByNameAndWorkspaceId(name, wf.getWorkspace().getId()).ifPresent(other -> {
                if (!other.getId().equals(id)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Workflow exists: " + name);
                }
            });
            wf.setName(name.trim());
        }
        if (description != null) {
            wf.setDescription(description);
        }
        if (enabled != null) {
            wf.setEnabled(enabled);
        }
        if (jobIdsInOrder != null) {
            if (jobIdsInOrder.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Workflow must have at least one job step");
            }
            boolean cont = continueOnFailure != null && continueOnFailure;
            wf.getSteps().clear();
            addSerialSteps(wf, jobIdsInOrder, cont, wf.getWorkspace());
        } else if (continueOnFailure != null) {
            applyConditionPolicy(wf, continueOnFailure);
        }
        auditService.record("UPDATE", "WorkflowDefinition", id, wf.getName(),
                AuditChanges.between(before, AuditChanges.workflow(wf)), workspaceId(wf));
        return wf;
    }

    @Transactional(readOnly = true)
    public boolean isContinueOnFailure(WorkflowDefinition wf) {
        return wf.getSteps().stream()
                .filter(s -> s.getStepOrder() > 1)
                .anyMatch(s -> s.getStepCondition() == StepCondition.ALWAYS);
    }

    private void addSerialSteps(WorkflowDefinition wf, List<Long> jobIdsInOrder,
                                boolean continueOnFailure, Workspace workspace) {
        StepCondition later = continueOnFailure ? StepCondition.ALWAYS : StepCondition.ON_SUCCESS;
        int order = 1;
        for (Long jobId : jobIdsInOrder) {
            JobDefinition job = jobService.get(jobId);
            if (job.getWorkspace() == null || workspace == null
                    || !job.getWorkspace().getId().equals(workspace.getId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Job " + job.getName() + " is not in the same workspace as the workflow");
            }
            WorkflowStep step = new WorkflowStep();
            step.setJob(job);
            step.setStepOrder(order);
            if (order > 1) {
                step.setDependsOnOrders(String.valueOf(order - 1));
                step.setStepCondition(later);
            } else {
                step.setStepCondition(StepCondition.ALWAYS);
            }
            wf.addStep(step);
            order++;
        }
    }

    private static Long workspaceId(WorkflowDefinition workflow) {
        return workflow.getWorkspace() == null ? null : workflow.getWorkspace().getId();
    }

    private void applyConditionPolicy(WorkflowDefinition wf, boolean continueOnFailure) {
        StepCondition later = continueOnFailure ? StepCondition.ALWAYS : StepCondition.ON_SUCCESS;
        for (WorkflowStep step : wf.getSteps()) {
            if (step.getStepOrder() > 1) {
                step.setStepCondition(later);
            }
        }
    }
}
