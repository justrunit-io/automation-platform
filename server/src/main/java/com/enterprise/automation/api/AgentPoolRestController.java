package com.enterprise.automation.api;

import com.enterprise.automation.domain.AgentPool;
import com.enterprise.automation.domain.AgentPoolMember;
import com.enterprise.automation.service.AgentPoolService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/agent-pools")
@PreAuthorize("hasRole('ADMIN')")
public class AgentPoolRestController {

    private final AgentPoolService agentPoolService;

    public AgentPoolRestController(AgentPoolService agentPoolService) {
        this.agentPoolService = agentPoolService;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return agentPoolService.list().stream().map(this::toMap).toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable Long id) {
        Map<String, Object> body = toMap(agentPoolService.get(id));
        body.put("members", agentPoolService.members(id).stream().map(AgentPoolMember::getAgentName).toList());
        body.put("workspaces", agentPoolService.workspacesUsing(id).stream().map(w -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", w.getId());
            row.put("name", w.getName());
            row.put("slug", w.getSlug());
            return row;
        }).toList());
        return body;
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, String> body) {
        return toMap(agentPoolService.create(body.get("name"), body.get("description")));
    }

    @PostMapping("/{id}/members")
    public Map<String, String> addMember(@PathVariable Long id, @RequestBody Map<String, String> body) {
        AgentPoolMember member = agentPoolService.addMember(id, body.get("agentName"));
        return Map.of("status", "added", "agentName", member.getAgentName());
    }

    @DeleteMapping("/{id}/members/{agentName}")
    public Map<String, String> removeMember(@PathVariable Long id, @PathVariable String agentName) {
        agentPoolService.removeMember(id, agentName);
        return Map.of("status", "removed", "agentName", agentName);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id) {
        AgentPool pool = agentPoolService.get(id);
        agentPoolService.delete(id);
        return Map.of("status", "deleted", "name", pool.getName());
    }

    private Map<String, Object> toMap(AgentPool pool) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", pool.getId());
        body.put("name", pool.getName());
        body.put("description", pool.getDescription());
        return body;
    }
}
