package com.enterprise.automation.api;

import com.enterprise.automation.domain.Agent;
import com.enterprise.automation.service.AgentService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/agents")
public class AgentRestController {

    private final AgentService agentService;

    public AgentRestController(AgentService agentService) {
        this.agentService = agentService;
    }

    @GetMapping
    public List<Agent> list() {
        return agentService.findAll();
    }

    @GetMapping("/{name}")
    public Agent get(@PathVariable String name) {
        return agentService.getByName(name);
    }

    @PostMapping("/register")
    public Agent register(@RequestBody Map<String, Object> body) {
        String name = String.valueOf(body.get("name"));
        String hostname = body.get("hostname") == null ? "unknown" : String.valueOf(body.get("hostname"));
        int capacity = body.get("capacity") == null ? 5 : ((Number) body.get("capacity")).intValue();
        return agentService.register(name, hostname, capacity);
    }

    @PostMapping("/{name}/heartbeat")
    public Agent heartbeat(@PathVariable String name) {
        return agentService.heartbeat(name);
    }

    @DeleteMapping("/{name}")
    public Map<String, String> delete(@PathVariable String name,
                                      @RequestParam(defaultValue = "false") boolean force) {
        agentService.deleteByName(name, force);
        return Map.of("status", "deleted", "name", name);
    }
}
