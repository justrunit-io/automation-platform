package com.enterprise.automation.transfer;

import java.util.List;

public record PlanView(Long planId, String mode, List<PlannedChange> changes, List<String> errors) {

    /** JavaBeans names so the plan page can read them. */
    public boolean isBlocked() {
        return !errors.isEmpty();
    }

    public boolean isEmpty() {
        return changes.isEmpty() && errors.isEmpty();
    }

    public long getAdditions() {
        return changes.stream().filter(change -> "ADD".equals(change.kind())).count();
    }

    public long getUpdates() {
        return changes.stream().filter(change -> "UPDATE".equals(change.kind()) || "POOL".equals(change.kind())
                || "WORKSPACE".equals(change.kind())).count();
    }

    public long getRemovals() {
        return changes.stream().filter(change -> "REMOVE".equals(change.kind())).count();
    }
}
