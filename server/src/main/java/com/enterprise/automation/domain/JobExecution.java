package com.enterprise.automation.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "job_executions", indexes = {
        // Claim scans QUEUED rows oldest first. The status column still serves status counts.
        @Index(name = "idx_exec_status_queued", columnList = "status, queuedAt"),
        // Load reconcile counts RUNNING rows for one agent.
        @Index(name = "idx_exec_agent_status", columnList = "agent_id, status"),
        // Execution lists filter by workspace and sort by queue time.
        @Index(name = "idx_exec_workspace_queued", columnList = "workspace_id, queuedAt"),
        // Deleting a job deletes its history by job id.
        @Index(name = "idx_exec_job", columnList = "job_id")
})
public class JobExecution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.EAGER)
    @JoinColumn(name = "job_id")
    private JobDefinition job;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "agent_id")
    private Agent agent;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ExecutionStatus status = ExecutionStatus.QUEUED;

    private int attempt = 1;

    @Column(nullable = false, updatable = false)
    private Instant queuedAt = Instant.now();

    private Instant startedAt;
    private Instant finishedAt;

    @Column(length = 8000)
    private String logOutput;

    @Column(length = 1024)
    private String errorMessage;

    /** Optional parent workflow execution id */
    private Long workflowExecutionId;

    private Integer workflowStepOrder;

    private String triggerSource = "MANUAL";

    /** Denormalized from job.workspace for list filtering. */
    @Column(name = "workspace_id")
    private Long workspaceId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public JobDefinition getJob() { return job; }
    public void setJob(JobDefinition job) { this.job = job; }
    public Agent getAgent() { return agent; }
    public void setAgent(Agent agent) { this.agent = agent; }
    public ExecutionStatus getStatus() { return status; }
    public void setStatus(ExecutionStatus status) { this.status = status; }
    public int getAttempt() { return attempt; }
    public void setAttempt(int attempt) { this.attempt = attempt; }
    public Instant getQueuedAt() { return queuedAt; }
    public Instant getStartedAt() { return startedAt; }
    public void setStartedAt(Instant startedAt) { this.startedAt = startedAt; }
    public Instant getFinishedAt() { return finishedAt; }
    public void setFinishedAt(Instant finishedAt) { this.finishedAt = finishedAt; }
    public String getLogOutput() { return logOutput; }
    public void setLogOutput(String logOutput) { this.logOutput = logOutput; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public Long getWorkflowExecutionId() { return workflowExecutionId; }
    public void setWorkflowExecutionId(Long workflowExecutionId) { this.workflowExecutionId = workflowExecutionId; }
    public Integer getWorkflowStepOrder() { return workflowStepOrder; }
    public void setWorkflowStepOrder(Integer workflowStepOrder) { this.workflowStepOrder = workflowStepOrder; }
    public String getTriggerSource() { return triggerSource; }
    public void setTriggerSource(String triggerSource) { this.triggerSource = triggerSource; }
    public Long getWorkspaceId() { return workspaceId; }
    public void setWorkspaceId(Long workspaceId) { this.workspaceId = workspaceId; }
}
