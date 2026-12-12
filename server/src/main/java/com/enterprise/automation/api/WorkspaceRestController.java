package com.enterprise.automation.api;

import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkspaceMember;
import com.enterprise.automation.domain.WorkspaceMemberRole;
import com.enterprise.automation.service.WorkspaceService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/workspaces")
public class WorkspaceRestController {

    private final WorkspaceService workspaceService;

    public WorkspaceRestController(WorkspaceService workspaceService) {
        this.workspaceService = workspaceService;
    }

    @GetMapping
    public List<Map<String, Object>> listMine() {
        return workspaceService.listVisible().stream().map(this::toMap).toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable Long id) {
        return toMap(workspaceService.getRequired(id));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> createGroup(@RequestBody Map<String, String> body) {
        Workspace w = workspaceService.createGroup(body.get("name"), body.get("slug"));
        return toMap(w);
    }

    @GetMapping("/{id}/members")
    @PreAuthorize("hasRole('ADMIN')")
    public List<Map<String, Object>> members(@PathVariable Long id) {
        return workspaceService.listMembers(id).stream().map(this::memberMap).toList();
    }

    @PostMapping("/{id}/members")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> addMember(@PathVariable Long id, @RequestBody Map<String, String> body) {
        WorkspaceMemberRole role = WorkspaceMemberRole.MEMBER;
        if (body.get("role") != null) {
            role = WorkspaceMemberRole.valueOf(body.get("role").trim().toUpperCase());
        }
        return memberMap(workspaceService.addMember(id, body.get("username"), role));
    }

    @PutMapping("/{id}/agent-pool")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> assignPool(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Object raw = body.get("poolId");
        Long poolId = raw == null || String.valueOf(raw).isBlank() ? null : Long.valueOf(String.valueOf(raw));
        return toMap(workspaceService.assignAgentPool(id, poolId));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, String> deleteGroup(@PathVariable Long id) {
        Workspace workspace = workspaceService.get(id);
        workspaceService.deleteGroup(id);
        return Map.of("status", "deleted", "name", workspace.getName(), "slug", workspace.getSlug());
    }

    @DeleteMapping("/{id}/members/{username}")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, String> removeMember(@PathVariable Long id, @PathVariable String username) {
        workspaceService.removeMember(id, username);
        return Map.of("status", "removed", "username", username);
    }

    private Map<String, Object> toMap(Workspace w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.getId());
        m.put("name", w.getName());
        m.put("slug", w.getSlug());
        m.put("type", w.getType().name());
        if (w.getAgentPool() != null) {
            m.put("agentPoolId", w.getAgentPool().getId());
            m.put("agentPoolName", w.getAgentPool().getName());
        }
        return m;
    }

    private Map<String, Object> memberMap(WorkspaceMember mem) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", mem.getId());
        m.put("username", mem.getUsername());
        m.put("role", mem.getMemberRole().name());
        m.put("workspaceId", mem.getWorkspace().getId());
        return m;
    }
}
