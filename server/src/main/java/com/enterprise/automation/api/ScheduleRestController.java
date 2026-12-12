package com.enterprise.automation.api;

import com.enterprise.automation.domain.ScheduleDefinition;
import com.enterprise.automation.dto.PageResponse;
import com.enterprise.automation.service.ScheduleService;
import com.enterprise.automation.web.PageSupport;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/schedules")
public class ScheduleRestController {

    private final ScheduleService scheduleService;

    public ScheduleRestController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping
    public PageResponse<ScheduleDefinition> list(@RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(required = false) String enabled) {
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        return PageResponse.of(scheduleService.search(
                q, enabledFilter,
                PageSupport.pageable(page, size, Sort.by("name"))));
    }

    @GetMapping("/{id}")
    public ScheduleDefinition get(@PathVariable Long id) {
        return scheduleService.get(id);
    }

    @PostMapping
    public ScheduleDefinition create(@RequestBody Map<String, Object> body) {
        String name = String.valueOf(body.get("name"));
        String cron = String.valueOf(body.get("cronExpression"));
        Long jobId = asLong(body.get("jobId"));
        Long workflowId = asLong(body.get("workflowId"));
        return scheduleService.create(name, cron, jobId, workflowId);
    }

    @PutMapping("/{id}")
    public ScheduleDefinition update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String name = body.get("name") == null ? null : String.valueOf(body.get("name"));
        String cron = body.get("cronExpression") == null ? null : String.valueOf(body.get("cronExpression"));
        boolean replaceTargets = body.containsKey("jobId") || body.containsKey("workflowId");
        Long jobId = asLong(body.get("jobId"));
        Long workflowId = asLong(body.get("workflowId"));
        Boolean enabled = body.get("enabled") == null ? null
                : Boolean.parseBoolean(String.valueOf(body.get("enabled")));
        return scheduleService.update(id, name, cron, jobId, workflowId, replaceTargets, enabled);
    }

    private static Long asLong(Object o) {
        if (o == null || "null".equals(String.valueOf(o)) || String.valueOf(o).isBlank()) {
            return null;
        }
        if (o instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(String.valueOf(o));
    }
}
