package com.enterprise.automation.web;

import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkspaceMemberRole;
import com.enterprise.automation.security.WorkspaceAccess;
import com.enterprise.automation.service.AgentPoolService;
import com.enterprise.automation.service.WorkspaceService;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/workspaces")
@PreAuthorize("hasRole('ADMIN')")
public class AdminWorkspaceController {

    private final WorkspaceService workspaceService;
    private final AgentPoolService agentPoolService;

    public AdminWorkspaceController(WorkspaceService workspaceService, AgentPoolService agentPoolService) {
        this.workspaceService = workspaceService;
        this.agentPoolService = agentPoolService;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("pageTitle", "Groups / Workspaces");
        model.addAttribute("activeNav", "workspaces");
        model.addAttribute("groups", workspaceService.listGroups());
        model.addAttribute("platform", workspaceService.getPlatform());
        model.addAttribute("pools", agentPoolService.list());
        model.addAttribute("memberRoles", WorkspaceMemberRole.values());
        return "admin/workspaces";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Workspace w = workspaceService.get(id);
        model.addAttribute("pageTitle", "Workspace · " + w.getName());
        model.addAttribute("activeNav", "workspaces");
        model.addAttribute("workspace", w);
        model.addAttribute("members", workspaceService.listMembers(id));
        model.addAttribute("memberRoles", WorkspaceMemberRole.values());
        model.addAttribute("pools", agentPoolService.list());
        return "admin/workspace-detail";
    }

    @PostMapping
    public String create(@RequestParam String name,
                         @RequestParam(required = false) String slug,
                         RedirectAttributes ra) {
        Workspace w = workspaceService.createGroup(name, slug);
        ra.addFlashAttribute("message", "Group created: " + w.getName());
        return "redirect:/admin/workspaces/" + w.getId();
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, HttpSession session, RedirectAttributes ra) {
        Workspace workspace = workspaceService.get(id);
        workspaceService.deleteGroup(id);
        if (session != null && String.valueOf(id).equals(
                String.valueOf(session.getAttribute(WorkspaceAccess.SESSION_WORKSPACE_KEY)))) {
            session.setAttribute(WorkspaceAccess.SESSION_WORKSPACE_KEY, WorkspaceAccess.FILTER_ALL);
        }
        ra.addFlashAttribute("message", "Group deleted: " + workspace.getName());
        return "redirect:/admin/workspaces";
    }

    @PostMapping("/{id}/pool")
    public String assignPool(@PathVariable Long id,
                             @RequestParam(required = false) String poolId,
                             RedirectAttributes ra) {
        Long parsed = (poolId == null || poolId.isBlank()) ? null : Long.valueOf(poolId.trim());
        workspaceService.assignAgentPool(id, parsed);
        ra.addFlashAttribute("message", parsed == null ? "Agent pool cleared" : "Agent pool assigned");
        return "redirect:/admin/workspaces/" + id;
    }

    @PostMapping("/{id}/members")
    public String addMember(@PathVariable Long id,
                            @RequestParam String username,
                            @RequestParam(defaultValue = "MEMBER") String role,
                            RedirectAttributes ra) {
        WorkspaceMemberRole r = WorkspaceMemberRole.valueOf(role.trim().toUpperCase());
        workspaceService.addMember(id, username, r);
        ra.addFlashAttribute("message", "Member added: " + username);
        return "redirect:/admin/workspaces/" + id;
    }

    @PostMapping("/{id}/members/remove")
    public String removeMember(@PathVariable Long id,
                               @RequestParam String username,
                               RedirectAttributes ra) {
        workspaceService.removeMember(id, username);
        ra.addFlashAttribute("message", "Member removed: " + username);
        return "redirect:/admin/workspaces/" + id;
    }
}
