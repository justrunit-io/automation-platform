package com.enterprise.automation.engine;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Tracks OS processes for in-flight local-mode executions so cancel/kill can destroy them.
 */
@Component
public class ProcessRegistry {

    private final ConcurrentMap<Long, Process> processes = new ConcurrentHashMap<>();

    public void register(Long executionId, Process process) {
        if (executionId == null || process == null) {
            return;
        }
        processes.put(executionId, process);
    }

    public void clear(Long executionId) {
        if (executionId != null) {
            processes.remove(executionId);
        }
    }

    public Optional<Process> get(Long executionId) {
        return Optional.ofNullable(processes.get(executionId));
    }

    /** Destroy process if registered. Returns true if a live process was signalled. */
    public boolean kill(Long executionId) {
        Process process = processes.get(executionId);
        if (process == null) {
            return false;
        }
        if (process.isAlive()) {
            process.destroyForcibly();
            return true;
        }
        return false;
    }
}
