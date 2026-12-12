package com.enterprise.automation.domain;

public enum WorkspaceMemberRole {
    /** Full control within the workspace (personal owner or group lead). */
    OWNER,
    /** Create/edit definitions; cannot delete the workspace. */
    MANAGER,
    /** View and run (if global OPERATOR+). */
    MEMBER
}
