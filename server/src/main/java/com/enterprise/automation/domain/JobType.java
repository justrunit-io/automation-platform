package com.enterprise.automation.domain;

public enum JobType {
    /**
     * Real OS shell command. Payload is the command line executed via
     * {@code /bin/sh -c} (Unix) or {@code cmd.exe /c} (Windows) on the executor host
     * (control plane in local mode, agent host in agent mode).
     */
    COMMAND,
    /** HTTP GET request job; payload is an absolute http(s) URL */
    HTTP,
    /** No-op / echo for testing workflows and control-plane plumbing */
    NOOP,
    /**
     * Download a release asset from GitHub/GitLab (or direct asset URL) into a local cache,
     * then execute it. Payload is JSON — see GitReleaseSpec.
     */
    GIT_RELEASE
}
