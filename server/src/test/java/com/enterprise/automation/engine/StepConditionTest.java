package com.enterprise.automation.engine;

import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.StepCondition;
import com.enterprise.automation.domain.WorkflowStep;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StepConditionTest {

    private final WorkflowOrchestrator orchestrator = new WorkflowOrchestrator(null, null, null, null, null);

    @Test
    void onFailureAllowsWhenDepFailed() {
        WorkflowStep step = new WorkflowStep();
        step.setStepOrder(2);
        step.setDependsOnOrders("1");
        step.setStepCondition(StepCondition.ON_FAILURE);
        assertThat(orchestrator.conditionAllows(step, Map.of(1, ExecutionStatus.FAILED))).isTrue();
        assertThat(orchestrator.conditionAllows(step, Map.of(1, ExecutionStatus.SUCCESS))).isFalse();
    }

    @Test
    void onSuccessRequiresDepSuccess() {
        WorkflowStep step = new WorkflowStep();
        step.setStepOrder(2);
        step.setDependsOnOrders("1");
        step.setStepCondition(StepCondition.ON_SUCCESS);
        assertThat(orchestrator.conditionAllows(step, Map.of(1, ExecutionStatus.SUCCESS))).isTrue();
        assertThat(orchestrator.conditionAllows(step, Map.of(1, ExecutionStatus.FAILED))).isFalse();
    }

    @Test
    void expressionStepEquals() {
        WorkflowStep step = new WorkflowStep();
        step.setStepOrder(3);
        step.setDependsOnOrders("1");
        step.setStepCondition(StepCondition.ALWAYS);
        step.setConditionExpression("STEP:1=FAILED");
        assertThat(orchestrator.conditionAllows(step, Map.of(1, ExecutionStatus.FAILED))).isTrue();
        assertThat(orchestrator.conditionAllows(step, Map.of(1, ExecutionStatus.SUCCESS))).isFalse();
    }
}
