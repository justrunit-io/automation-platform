package com.enterprise.automation.service;

import com.enterprise.automation.domain.*;
import com.enterprise.automation.repo.*;
import com.enterprise.automation.security.WorkspaceAccess;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class WorkspaceService {

    public static final String PLATFORM_SLUG = "platform";

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMemberRepository memberRepository;
    private final JobDefinitionRepository jobRepository;
    private final WorkflowDefinitionRepository workflowRepository;
    private final ScheduleDefinitionRepository scheduleRepository;
    private final JobExecutionRepository jobExecutionRepository;
    private final WorkflowExecutionRepository workflowExecutionRepository;
    private final AgentPoolRepository agentPoolRepository;
    private final WorkspaceAccess workspaceAccess;
    private final AuditService auditService;

    public WorkspaceService(WorkspaceRepository workspaceRepository,
                            WorkspaceMemberRepository memberRepository,
                            JobDefinitionRepository jobRepository,
                            WorkflowDefinitionRepository workflowRepository,
                            ScheduleDefinitionRepository scheduleRepository,
                            JobExecutionRepository jobExecutionRepository,
                            WorkflowExecutionRepository workflowExecutionRepository,
                            AgentPoolRepository agentPoolRepository,
                            WorkspaceAccess workspaceAccess,
                            AuditService auditService) {
        this.workspaceRepository = workspaceRepository;
        this.memberRepository = memberRepository;
        this.jobRepository = jobRepository;
        this.workflowRepository = workflowRepository;
        this.scheduleRepository = scheduleRepository;
        this.jobExecutionRepository = jobExecutionRepository;
        this.workflowExecutionRepository = workflowExecutionRepository;
        this.agentPoolRepository = agentPoolRepository;
        this.workspaceAccess = workspaceAccess;
        this.auditService = auditService;
    }

    @Transactional
    public Workspace ensurePlatform() {
        return workspaceRepository.findBySlug(PLATFORM_SLUG).orElseGet(() -> {
            Workspace w = new Workspace();
            w.setName("Platform");
            w.setSlug(PLATFORM_SLUG);
            w.setType(WorkspaceType.PLATFORM);
            Workspace saved = workspaceRepository.save(w);
            auditService.record("CREATE", "Workspace", saved.getId(), "PLATFORM");
            return saved;
        });
    }

    @Transactional
    public Workspace ensurePersonalWorkspace(String username) {
        if (!StringUtils.hasText(username)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Username required");
        }
        String slug = personalSlug(username);
        Optional<Workspace> existing = workspaceRepository.findBySlug(slug);
        if (existing.isPresent()) {
            ensureMember(existing.get(), username, WorkspaceMemberRole.OWNER);
            return existing.get();
        }
        Workspace w = new Workspace();
        w.setName(username + " (personal)");
        w.setSlug(slug);
        w.setType(WorkspaceType.PERSONAL);
        Workspace saved = workspaceRepository.save(w);
        ensureMember(saved, username, WorkspaceMemberRole.OWNER);
        auditService.record("CREATE", "Workspace", saved.getId(), "PERSONAL " + username);
        return saved;
    }

    public static String personalSlug(String username) {
        String safe = username.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9._-]+", "-");
        if (safe.length() > 100) {
            safe = safe.substring(0, 100);
        }
        return "user-" + safe;
    }

    @Transactional
    public void ensureMember(Workspace workspace, String username, WorkspaceMemberRole role) {
        memberRepository.findByWorkspaceIdAndUsername(workspace.getId(), username).ifPresentOrElse(m -> {
            if (role == WorkspaceMemberRole.OWNER
                    && m.getMemberRole() != WorkspaceMemberRole.OWNER) {
                m.setMemberRole(WorkspaceMemberRole.OWNER);
            }
        }, () -> {
            WorkspaceMember m = new WorkspaceMember();
            m.setWorkspace(workspace);
            m.setUsername(username);
            m.setMemberRole(role);
            memberRepository.save(m);
        });
    }

    @Transactional(readOnly = true)
    public Workspace getPlatform() {
        return prepareForView(workspaceRepository.findBySlug(PLATFORM_SLUG)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                        "PLATFORM workspace missing")));
    }

    @Transactional(readOnly = true)
    public Workspace get(Long id) {
        return prepareForView(workspaceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Workspace not found")));
    }

    @Transactional(readOnly = true)
    public Workspace getRequired(Long id) {
        Workspace w = get(id);
        workspaceAccess.requireView(w);
        return w;
    }

    /**
     * Resolve workspace for create. Defaults: personal for users, PLATFORM for system.
     */
    @Transactional
    public Workspace resolveForCreate(Long requestedWorkspaceId) {
        if (requestedWorkspaceId != null) {
            Workspace w = get(requestedWorkspaceId);
            workspaceAccess.requireManage(w);
            return w;
        }
        if (workspaceAccess.isSystem() || workspaceAccess.isAdmin()) {
            // Prefer personal when admin creates without selection; PLATFORM for pure system
            Optional<String> user = workspaceAccess.currentUsername();
            if (user.isPresent()) {
                return ensurePersonalWorkspace(user.get());
            }
            return ensurePlatform();
        }
        String user = workspaceAccess.currentUsername()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Login required"));
        Workspace personal = ensurePersonalWorkspace(user);
        workspaceAccess.requireManage(personal);
        return personal;
    }

    @Transactional(readOnly = true)
    public List<Workspace> listVisible() {
        List<Workspace> out;
        if (workspaceAccess.adminAll()) {
            out = workspaceRepository.findAll();
        } else {
            out = new ArrayList<>();
            workspaceRepository.findByType(WorkspaceType.PLATFORM).ifPresent(out::add);
            for (WorkspaceMember m : workspaceAccess.membershipsForCurrentUser()) {
                if (m.getWorkspace().getType() != WorkspaceType.PLATFORM) {
                    out.add(m.getWorkspace());
                }
            }
        }
        out.forEach(this::prepareForView);
        return out;
    }

    @Transactional
    public Workspace createGroup(String name, String slug) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        if (!StringUtils.hasText(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name required");
        }
        String s = StringUtils.hasText(slug) ? slug.trim().toLowerCase(Locale.ROOT)
                : name.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        if (s.isBlank() || workspaceRepository.existsBySlug(s)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Slug unavailable: " + s);
        }
        Workspace w = new Workspace();
        w.setName(name.trim());
        w.setSlug(s);
        w.setType(WorkspaceType.GROUP);
        Workspace saved = workspaceRepository.save(w);
        auditService.record("CREATE", "Workspace", saved.getId(), "GROUP " + s);
        return saved;
    }

    /** Admin only. Changes the display name and leaves the slug in place. */
    @Transactional
    public Workspace rename(Long id, String name) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        if (!StringUtils.hasText(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name required");
        }
        Workspace workspace = get(id);
        workspace.setName(name.trim());
        auditService.record("RENAME", "Workspace", id, workspace.getSlug() + " -> " + workspace.getName());
        return workspace;
    }

    /**
     * Assign the workspace's agent pool. A null pool means any online agent may claim
     * jobs that do not name a preferred agent.
     */
    @Transactional
    public Workspace assignAgentPool(Long workspaceId, Long poolId) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        Workspace workspace = get(workspaceId);
        if (poolId == null) {
            workspace.setAgentPool(null);
            auditService.record("POOL", "Workspace", workspaceId, "cleared");
            return workspace;
        }
        AgentPool pool = agentPoolRepository.findById(poolId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Agent pool not found: " + poolId));
        workspace.setAgentPool(pool);
        auditService.record("POOL", "Workspace", workspaceId, pool.getName());
        return workspace;
    }

    @Transactional
    public WorkspaceMember addMember(Long workspaceId, String username, WorkspaceMemberRole role) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        Workspace w = get(workspaceId);
        if (w.getType() == WorkspaceType.PLATFORM) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot add members to PLATFORM");
        }
        if (w.getType() == WorkspaceType.PERSONAL) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot add members to personal workspace");
        }
        WorkspaceMemberRole r = role != null ? role : WorkspaceMemberRole.MEMBER;
        Optional<WorkspaceMember> existing = memberRepository.findByWorkspaceIdAndUsername(workspaceId, username);
        if (existing.isPresent()) {
            existing.get().setMemberRole(r);
            auditService.record("UPDATE", "WorkspaceMember", existing.get().getId(),
                    username + " -> " + r);
            return existing.get();
        }
        WorkspaceMember m = new WorkspaceMember();
        m.setWorkspace(w);
        m.setUsername(username.trim());
        m.setMemberRole(r);
        WorkspaceMember saved = memberRepository.save(m);
        auditService.record("CREATE", "WorkspaceMember", saved.getId(), username + " @ " + w.getSlug());
        return saved;
    }

    @Transactional
    public void removeMember(Long workspaceId, String username) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        memberRepository.deleteByWorkspaceIdAndUsername(workspaceId, username);
        auditService.record("DELETE", "WorkspaceMember", workspaceId, username);
    }

    @Transactional(readOnly = true)
    public List<WorkspaceMember> listMembers(Long workspaceId) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        return memberRepository.findByWorkspaceIdOrderByUsernameAsc(workspaceId);
    }

    @Transactional(readOnly = true)
    public List<Workspace> listGroups() {
        List<Workspace> groups = workspaceRepository.findByTypeOrderByNameAsc(WorkspaceType.GROUP);
        groups.forEach(this::prepareForView);
        return groups;
    }

    /**
     * Read the agent pool while the persistence session is open. Pages render after
     * the transaction ends, and open-in-view is off.
     */
    public Workspace prepareForView(Workspace workspace) {
        if (workspace != null && workspace.getAgentPool() != null) {
            workspace.getAgentPool().getName();
        }
        return workspace;
    }

    /**
     * Remove a group and everything that belongs to it: members, jobs, workflows,
     * schedules, and run history. Platform stays. A personal workspace is recreated
     * on the owner's next sign-in, so it is not deleted here.
     */
    @Transactional
    public void deleteGroup(Long id) {
        if (!workspaceAccess.isAdmin() && !workspaceAccess.isSystem()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin only");
        }
        Workspace workspace = get(id);
        if (workspace.getType() != WorkspaceType.GROUP) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a group workspace can be deleted");
        }
        Long workspaceId = workspace.getId();
        scheduleRepository.deleteByWorkspaceId(workspaceId);
        scheduleRepository.deleteReferencingJobsInWorkspace(workspaceId);
        scheduleRepository.deleteReferencingWorkflowsInWorkspace(workspaceId);
        jobExecutionRepository.deleteByWorkspaceId(workspaceId);
        jobExecutionRepository.deleteByJobWorkspaceId(workspaceId);
        workflowExecutionRepository.deleteByWorkspaceId(workspaceId);
        workflowExecutionRepository.deleteByWorkflowWorkspaceId(workspaceId);
        workflowRepository.deleteStepsInWorkspace(workspaceId);
        workflowRepository.deleteStepsReferencingJobsInWorkspace(workspaceId);
        workflowRepository.deleteByWorkspaceId(workspaceId);
        jobRepository.deleteByWorkspaceId(workspaceId);
        memberRepository.deleteByWorkspaceId(workspaceId);
        workspaceRepository.deleteById(workspaceId);
        auditService.record("DELETE", "Workspace", workspaceId, "GROUP " + workspace.getSlug());
    }

    /**
     * Assign any definitions/executions missing a workspace to PLATFORM (migration / bootstrap).
     */
    @Transactional
    public int backfillNullWorkspacesToPlatform() {
        Workspace platform = ensurePlatform();
        int n = 0;
        for (JobDefinition j : jobRepository.findAll()) {
            if (j.getWorkspace() == null) {
                j.setWorkspace(platform);
                n++;
            }
        }
        for (WorkflowDefinition w : workflowRepository.findAll()) {
            if (w.getWorkspace() == null) {
                w.setWorkspace(platform);
                n++;
            }
        }
        for (ScheduleDefinition s : scheduleRepository.findAll()) {
            if (s.getWorkspace() == null) {
                s.setWorkspace(platform);
                n++;
            }
        }
        for (JobExecution e : jobExecutionRepository.findAll()) {
            if (e.getWorkspaceId() == null && e.getJob() != null && e.getJob().getWorkspace() != null) {
                e.setWorkspaceId(e.getJob().getWorkspace().getId());
                n++;
            } else if (e.getWorkspaceId() == null) {
                e.setWorkspaceId(platform.getId());
                n++;
            }
        }
        for (WorkflowExecution e : workflowExecutionRepository.findAll()) {
            if (e.getWorkspaceId() == null && e.getWorkflow() != null && e.getWorkflow().getWorkspace() != null) {
                e.setWorkspaceId(e.getWorkflow().getWorkspace().getId());
                n++;
            } else if (e.getWorkspaceId() == null) {
                e.setWorkspaceId(platform.getId());
                n++;
            }
        }
        return n;
    }
}
