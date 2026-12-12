package com.enterprise.automation.domain;

public enum ExecutionStatus {
    QUEUED,
    RUNNING,
    SUCCESS,
    FAILED,
    CANCELLED,
    WAITING,
    /**
     * Agent that claimed this work went offline (or was removed) before complete.
     * The OS process may still be running on the agent host — operators decide cancel vs requeue.
     */
    ORPHANED
}
