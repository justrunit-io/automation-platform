package com.enterprise.automation.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;

@Entity
@Table(name = "workflow_steps")
public class WorkflowStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_id")
    private WorkflowDefinition workflow;

    @ManyToOne(optional = false, fetch = FetchType.EAGER)
    @JoinColumn(name = "job_id")
    private JobDefinition job;

    @Column(nullable = false)
    private int stepOrder;

    /** Comma-separated prior step orders that must complete first (empty = previous serial order) */
    @Column(length = 128)
    private String dependsOnOrders;

    private boolean parallelGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private StepCondition stepCondition = StepCondition.ALWAYS;

    /**
     * Optional simple expression evaluated against prior step outcomes.
     * Supported forms: empty, {@code STATUS:SUCCESS}, {@code STATUS:FAILED},
     * {@code STEP:n=SUCCESS}, {@code STEP:n=FAILED}.
     */
    @Column(length = 256)
    private String conditionExpression;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public WorkflowDefinition getWorkflow() { return workflow; }
    public void setWorkflow(WorkflowDefinition workflow) { this.workflow = workflow; }
    public JobDefinition getJob() { return job; }
    public void setJob(JobDefinition job) { this.job = job; }
    public int getStepOrder() { return stepOrder; }
    public void setStepOrder(int stepOrder) { this.stepOrder = stepOrder; }
    public String getDependsOnOrders() { return dependsOnOrders; }
    public void setDependsOnOrders(String dependsOnOrders) { this.dependsOnOrders = dependsOnOrders; }
    public boolean isParallelGroup() { return parallelGroup; }
    public void setParallelGroup(boolean parallelGroup) { this.parallelGroup = parallelGroup; }
    public StepCondition getStepCondition() { return stepCondition; }
    public void setStepCondition(StepCondition stepCondition) { this.stepCondition = stepCondition; }
    public String getConditionExpression() { return conditionExpression; }
    public void setConditionExpression(String conditionExpression) { this.conditionExpression = conditionExpression; }
}
