package com.enterprise.automation.api;

import com.enterprise.automation.domain.WorkflowDefinition;
import com.enterprise.automation.domain.WorkflowExecution;
import com.enterprise.automation.dto.PageResponse;
import com.enterprise.automation.engine.WorkflowOrchestrator;
import com.enterprise.automation.service.WorkflowService;
import com.enterprise.automation.web.PageSupport;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowRestController {

    private final WorkflowService workflowService;
    private final WorkflowOrchestrator orchestrator;

    public WorkflowRestController(WorkflowService workflowService, WorkflowOrchestrator orchestrator) {
        this.workflowService = workflowService;
        this.orchestrator = orchestrator;
    }

    @GetMapping
    public PageResponse<WorkflowDefinition> list(@RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(required = false) String enabled) {
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        return PageResponse.of(workflowService.search(
                q, enabledFilter,
                PageSupport.pageable(page, size, Sort.by("name"))));
    }

    @GetMapping("/{id}")
    public WorkflowDefinition get(@PathVariable Long id) {
        return workflowService.get(id);
    }

    @PostMapping
    public WorkflowDefinition create(@RequestBody Map<String, Object> body) {
        String name = String.valueOf(body.get("name"));
        String description = body.get("description") == null ? null : String.valueOf(body.get("description"));
        @SuppressWarnings("unchecked")
        List<Number> jobIds = (List<Number>) body.get("jobIds");
        List<Long> ids = jobIds.stream().map(Number::longValue).toList();
        boolean continueOnFailure = body.get("continueOnFailure") != null
                && Boolean.parseBoolean(String.valueOf(body.get("continueOnFailure")));
        return workflowService.create(name, description, ids, continueOnFailure);
    }

    @PutMapping("/{id}")
    public WorkflowDefinition update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String name = body.get("name") == null ? null : String.valueOf(body.get("name"));
        String description = body.get("description") == null ? null : String.valueOf(body.get("description"));
        Boolean enabled = body.get("enabled") == null ? null
                : Boolean.parseBoolean(String.valueOf(body.get("enabled")));
        Boolean continueOnFailure = body.containsKey("continueOnFailure")
                ? Boolean.parseBoolean(String.valueOf(body.get("continueOnFailure")))
                : null;
        List<Long> ids = null;
        if (body.get("jobIds") instanceof List<?> list) {
            ids = list.stream().map(o -> ((Number) o).longValue()).toList();
        }
        return workflowService.update(id, name, description, enabled, ids, continueOnFailure);
    }

    @PostMapping("/{id}/run")
    public WorkflowExecution run(@PathVariable Long id) {
        return orchestrator.startWorkflow(id, "API");
    }

    @PostMapping("/executions/{executionId}/restart")
    public WorkflowExecution restart(@PathVariable Long executionId,
                                     @RequestBody Map<String, Object> body) {
        int fromStep = body.get("fromStepOrder") == null ? 1
                : ((Number) body.get("fromStepOrder")).intValue();
        return orchestrator.restartFromStep(executionId, fromStep);
    }
}
