package com.enterprise.automation.security;

import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkspaceMember;
import com.enterprise.automation.domain.WorkspaceMemberRole;
import com.enterprise.automation.domain.WorkspaceType;
import com.enterprise.automation.repo.WorkspaceMemberRepository;
import com.enterprise.automation.repo.WorkspaceRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Resolves the current principal and enforces workspace visibility / manage / run rules.
 * Unauthenticated (engine, bootstrap, many unit tests) is treated as <strong>system</strong> — full access.
 */
@Component
public class WorkspaceAccess {

    public static final String SESSION_WORKSPACE_KEY = "workspaceFilterId";
    public static final String FILTER_ALL = "all";

    private final WorkspaceMemberRepository memberRepository;
    private final WorkspaceRepository workspaceRepository;

    public WorkspaceAccess(WorkspaceMemberRepository memberRepository,
                           WorkspaceRepository workspaceRepository) {
        this.memberRepository = memberRepository;
        this.workspaceRepository = workspaceRepository;
    }

    public Optional<String> currentUsername() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        String name = auth.getName();
        if (name == null || name.isBlank() || "anonymousUser".equalsIgnoreCase(name)) {
            return Optional.empty();
        }
        return Optional.of(name);
    }

    /** No authenticated user → system paths (scheduler, agents, seeders, some tests). */
    public boolean isSystem() {
        return currentUsername().isEmpty();
    }

    public boolean isAdmin() {
        return hasAuthority("ROLE_ADMIN");
    }

    public boolean isOperator() {
        return hasAuthority("ROLE_OPERATOR") || isAdmin();
    }

    private boolean hasAuthority(String role) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return false;
        }
        for (GrantedAuthority a : auth.getAuthorities()) {
            if (role.equals(a.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    public String actorName() {
        return currentUsername().orElse("system");
    }

    /**
     * Workspace IDs the user may view (membership + PLATFORM).
     * Unused when {@link #adminAll()} is true.
     */
    public Set<Long> visibleWorkspaceIds() {
        if (isSystem() || isAdmin()) {
            return Set.of();
        }
        String user = currentUsername().orElseThrow();
        Set<Long> ids = new HashSet<>(memberRepository.findWorkspaceIdsByUsername(user));
        workspaceRepository.findByType(WorkspaceType.PLATFORM).ifPresent(w -> ids.add(w.getId()));
        return ids;
    }

    public Set<Long> manageableWorkspaceIds() {
        if (isSystem() || isAdmin()) {
            return Set.of();
        }
        if (!isOperator()) {
            return Set.of();
        }
        String user = currentUsername().orElseThrow();
        return new HashSet<>(memberRepository.findWorkspaceIdsByUsernameAndRoles(
                user, EnumSet.of(WorkspaceMemberRole.OWNER, WorkspaceMemberRole.MANAGER)));
    }

    public boolean canView(Workspace workspace) {
        if (workspace == null) {
            return false;
        }
        if (isSystem() || isAdmin()) {
            return true;
        }
        if (workspace.getType() == WorkspaceType.PLATFORM) {
            return currentUsername().isPresent();
        }
        return isMember(workspace.getId());
    }

    public boolean canManage(Workspace workspace) {
        if (workspace == null) {
            return false;
        }
        if (isSystem() || isAdmin()) {
            return true;
        }
        // A sign-in viewer stays read-only even as a workspace owner or manager.
        if (!isOperator()) {
            return false;
        }
        if (workspace.getType() == WorkspaceType.PLATFORM) {
            return false;
        }
        return memberRepository.findByWorkspaceIdAndUsername(workspace.getId(), currentUsername().orElse(""))
                .map(m -> m.getMemberRole() == WorkspaceMemberRole.OWNER
                        || m.getMemberRole() == WorkspaceMemberRole.MANAGER)
                .orElse(false);
    }

    public boolean canRun(Workspace workspace) {
        if (workspace == null) {
            return false;
        }
        if (isSystem() || isAdmin()) {
            return true;
        }
        if (!isOperator()) {
            return false;
        }
        if (workspace.getType() == WorkspaceType.PLATFORM) {
            return true;
        }
        return isMember(workspace.getId());
    }

    private boolean isMember(Long workspaceId) {
        return currentUsername()
                .map(u -> memberRepository.existsByWorkspaceIdAndUsername(workspaceId, u))
                .orElse(false);
    }

    public void requireView(Workspace workspace) {
        if (!canView(workspace)) {
            throw notFound();
        }
    }

    public void requireManage(Workspace workspace) {
        if (!canManage(workspace)) {
            throw notFound();
        }
    }

    public void requireRun(Workspace workspace) {
        if (!canRun(workspace)) {
            throw notFound();
        }
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
    }

    /** Whether list queries should skip membership filters. */
    public boolean adminAll() {
        return isSystem() || isAdmin();
    }

    public List<WorkspaceMember> membershipsForCurrentUser() {
        return currentUsername()
                .map(memberRepository::findByUsernameOrderByWorkspace_NameAsc)
                .orElse(List.of());
    }
}
