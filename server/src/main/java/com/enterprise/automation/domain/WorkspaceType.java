package com.enterprise.automation.domain;

public enum WorkspaceType {
    /** One per user — private default home. */
    PERSONAL,
    /** Shared team workspace with explicit membership. */
    GROUP,
    /** Company-shared definitions (demo, common jobs). Visible to all authenticated users. */
    PLATFORM
}
