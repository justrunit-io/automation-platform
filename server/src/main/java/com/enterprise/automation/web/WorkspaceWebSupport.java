package com.enterprise.automation.web;

import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.security.WorkspaceAccess;
import com.enterprise.automation.service.WorkspaceService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Session-based workspace filter for UI lists and dropdowns.
 */
@Component
public class WorkspaceWebSupport {

    private final WorkspaceService workspaceService;
    private final WorkspaceAccess workspaceAccess;

    public WorkspaceWebSupport(WorkspaceService workspaceService, WorkspaceAccess workspaceAccess) {
        this.workspaceService = workspaceService;
        this.workspaceAccess = workspaceAccess;
    }

    public Long resolveFilter(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object raw = session.getAttribute(WorkspaceAccess.SESSION_WORKSPACE_KEY);
        if (raw == null) {
            return null;
        }
        if (WorkspaceAccess.FILTER_ALL.equals(String.valueOf(raw))) {
            return null; // null filter + adminAll = everything
        }
        try {
            return Long.valueOf(String.valueOf(raw));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public void setFilter(HttpSession session, String value) {
        if (!StringUtils.hasText(value) || WorkspaceAccess.FILTER_ALL.equalsIgnoreCase(value.trim())) {
            if (workspaceAccess.isAdmin()) {
                session.setAttribute(WorkspaceAccess.SESSION_WORKSPACE_KEY, WorkspaceAccess.FILTER_ALL);
            } else {
                // non-admin "all" means all visible (null filter)
                session.removeAttribute(WorkspaceAccess.SESSION_WORKSPACE_KEY);
            }
            return;
        }
        long id = Long.parseLong(value.trim());
        Workspace w = workspaceService.get(id);
        workspaceAccess.requireView(w);
        session.setAttribute(WorkspaceAccess.SESSION_WORKSPACE_KEY, id);
    }

    /** Operators and admins may create, edit, run, and remove. Viewers may not. */
    public boolean canChange() {
        return workspaceAccess.isOperator();
    }

    public void addModelAttrs(Model model, HttpSession session) {
        List<Workspace> visible = workspaceService.listVisible();
        Long filterId = resolveFilter(session);
        model.addAttribute("workspaces", visible);
        model.addAttribute("workspaceFilterId", filterId);
        model.addAttribute("workspaceFilterAll",
                session != null && WorkspaceAccess.FILTER_ALL.equals(
                        String.valueOf(session.getAttribute(WorkspaceAccess.SESSION_WORKSPACE_KEY))));
        model.addAttribute("isWorkspaceAdmin", workspaceAccess.isAdmin());
        model.addAttribute("canChange", canChange());
        if (filterId != null) {
            visible.stream().filter(w -> w.getId().equals(filterId)).findFirst()
                    .ifPresent(w -> model.addAttribute("currentWorkspace", w));
        }
    }
}
