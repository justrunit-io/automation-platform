package com.enterprise.automation.api;

import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.WorkflowExecution;
import com.enterprise.automation.dto.PageResponse;
import com.enterprise.automation.service.ExecutionService;
import com.enterprise.automation.web.PageSupport;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/executions")
public class ExecutionRestController {

    private final ExecutionService executionService;

    public ExecutionRestController(ExecutionService executionService) {
        this.executionService = executionService;
    }

    @GetMapping("/jobs")
    public PageResponse<JobExecution> jobs(@RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size,
                                           @RequestParam(required = false) String q,
                                           @RequestParam(required = false) String status) {
        ExecutionStatus statusFilter = PageSupport.parseEnum(ExecutionStatus.class, status);
        return PageResponse.of(executionService.searchJobExecutions(
                q, statusFilter, PageSupport.pageable(page, size)));
    }

    /** List all ORPHANED job executions (must be registered before /jobs/{id}). */
    @GetMapping("/jobs/orphaned")
    public java.util.List<JobExecution> orphanedJobs() {
        return executionService.listOrphanedJobExecutions();
    }

    @GetMapping("/jobs/{id}")
    public JobExecution job(@PathVariable Long id) {
        return executionService.getJobExecution(id);
    }

    /** Cancel a queued, running, or orphaned execution. */
    @PostMapping("/jobs/{id}/cancel")
    public JobExecution cancelJob(@PathVariable Long id) {
        return executionService.cancelJobExecution(id);
    }

    /**
     * Requeue an ORPHANED job execution so an agent can claim it again.
     * May double-run COMMAND if the original OS process is still alive on the dead agent host.
     */
    @PostMapping("/jobs/{id}/requeue")
    public JobExecution requeueOrphaned(@PathVariable Long id) {
        return executionService.requeueOrphanedJobExecution(id);
    }

    @GetMapping("/workflows")
    public PageResponse<WorkflowExecution> workflows(@RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "20") int size,
                                                     @RequestParam(required = false) String q,
                                                     @RequestParam(required = false) String status) {
        ExecutionStatus statusFilter = PageSupport.parseEnum(ExecutionStatus.class, status);
        return PageResponse.of(executionService.searchWorkflowExecutions(
                q, statusFilter, PageSupport.pageable(page, size)));
    }

    @GetMapping("/workflows/{id}")
    public WorkflowExecution workflow(@PathVariable Long id) {
        return executionService.getWorkflowExecution(id);
    }
}
