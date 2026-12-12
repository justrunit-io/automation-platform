package com.enterprise.automation.api;

import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.service.AgentWorkService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/agent")
public class AgentWorkRestController {

    private final AgentWorkService agentWorkService;

    public AgentWorkRestController(AgentWorkService agentWorkService) {
        this.agentWorkService = agentWorkService;
    }

    @PostMapping("/{agentName}/claim")
    public ResponseEntity<?> claim(@PathVariable String agentName) {
        return agentWorkService.claimNext(agentName)
                .<ResponseEntity<?>>map(exec -> ResponseEntity.ok(agentWorkService.toWorkDto(exec)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/{agentName}/complete/{executionId}")
    public JobExecution complete(@PathVariable String agentName,
                                 @PathVariable Long executionId,
                                 @RequestBody Map<String, Object> body) {
        boolean success = Boolean.TRUE.equals(body.get("success"))
                || "true".equalsIgnoreCase(String.valueOf(body.get("success")));
        String log = body.get("log") == null ? null : String.valueOf(body.get("log"));
        String error = body.get("error") == null ? null : String.valueOf(body.get("error"));
        return agentWorkService.complete(agentName, executionId, success, log, error);
    }
}
