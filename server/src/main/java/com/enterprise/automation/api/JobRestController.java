package com.enterprise.automation.api;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.dto.PageResponse;
import com.enterprise.automation.service.ExecutionService;
import com.enterprise.automation.service.JobService;
import com.enterprise.automation.web.PageSupport;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobRestController {

    private final JobService jobService;
    private final ExecutionService executionService;

    public JobRestController(JobService jobService, ExecutionService executionService) {
        this.jobService = jobService;
        this.executionService = executionService;
    }

    @GetMapping
    public PageResponse<JobDefinition> list(@RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(required = false) String type,
                                            @RequestParam(required = false) String enabled,
                                            @RequestParam(required = false) Long workspaceId) {
        JobType jobType = PageSupport.parseEnum(JobType.class, type);
        Boolean enabledFilter = PageSupport.parseBoolean(enabled);
        return PageResponse.of(jobService.search(
                q, jobType, enabledFilter, workspaceId,
                PageSupport.pageable(page, size, Sort.by("name"))));
    }

    @GetMapping("/{id}")
    public JobDefinition get(@PathVariable Long id) {
        return jobService.get(id);
    }

    @PostMapping
    public JobDefinition create(@Valid @RequestBody JobDefinition job) {
        return jobService.create(job);
    }

    @PutMapping("/{id}")
    public JobDefinition update(@PathVariable Long id, @Valid @RequestBody JobDefinition job) {
        return jobService.update(id, job);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id) {
        jobService.delete(id);
        return Map.of("status", "deleted");
    }

    @PostMapping("/{id}/run")
    public JobExecution run(@PathVariable Long id) {
        return executionService.enqueueJob(id, "API");
    }
}
