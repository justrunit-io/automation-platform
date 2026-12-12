package com.enterprise.automation.transfer;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.ArrayList;
import java.util.List;

/**
 * Portable definitions. Identity is the workspace slug plus the name of the job,
 * workflow, or schedule. Database ids, hosts, pool members, and run history are not in the file.
 * <p>
 * Version 1 has jobs only. Missing workflow and schedule lists mean those objects stay as they are.
 * Version 2 includes both lists. An empty list means none are wanted.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record JobFile(String format, Integer version, String exportedAt, List<WorkspaceBlock> workspaces) {

    public static final String FORMAT = "justrunit-jobs";
    public static final int VERSION = 2;

    public JobFile {
        workspaces = workspaces == null ? new ArrayList<>() : workspaces;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WorkspaceBlock(String slug,
                                 String name,
                                 String pool,
                                 Boolean existed,
                                 List<JobBlock> jobs,
                                 List<WorkflowBlock> workflows,
                                 List<ScheduleBlock> schedules) {
        public WorkspaceBlock {
            jobs = jobs == null ? new ArrayList<>() : jobs;
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record JobBlock(String name,
                           String description,
                           String jobType,
                           String payload,
                           String preferredAgent,
                           Boolean enabled,
                           Integer maxRetries,
                           Integer timeoutSeconds,
                           Integer maxConcurrent) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WorkflowBlock(String name,
                                String description,
                                Boolean enabled,
                                List<StepBlock> steps) {
        public WorkflowBlock {
            steps = steps == null ? new ArrayList<>() : steps;
        }
    }

    /**
     * A step names a job in the same workspace. {@code order} is the step number
     * used by {@code dependsOn}, not a database id.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StepBlock(Integer order,
                            String job,
                            String dependsOn,
                            Boolean parallel,
                            String condition,
                            String expression) {
    }

    /**
     * Last and next fire times are runtime state and are not stored.
     * {@code job} and {@code workflow} are names in the same workspace.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ScheduleBlock(String name,
                                String cron,
                                Boolean enabled,
                                String job,
                                String workflow) {
    }
}
