package com.enterprise.automation.transfer;

/**
 * One line of an import or restore plan. {@code id} is stable for the same file and database state.
 */
public record PlannedChange(String id,
                            String kind,
                            String workspace,
                            String target,
                            String detail,
                            boolean selectedByDefault) {
}
