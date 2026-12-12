package com.enterprise.automation.domain;

/**
 * When a workflow step is eligible after its dependencies complete.
 * <p>
 * Serial workflows created in the UI default later steps to {@link #ON_SUCCESS}
 * (fail-fast). Choose {@link #ALWAYS} via “continue on failure” to run all steps.
 */
public enum StepCondition {
    /** Run when dependencies are finished (success or failure). */
    ALWAYS,
    /** Run only if every dependency step succeeded (fail-fast happy path). */
    ON_SUCCESS,
    /** Run only if at least one dependency step failed (compensation / alternate path). */
    ON_FAILURE
}
