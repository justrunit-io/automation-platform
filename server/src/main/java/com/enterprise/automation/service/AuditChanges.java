package com.enterprise.automation.service;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.ScheduleDefinition;
import com.enterprise.automation.domain.StepCondition;
import com.enterprise.automation.domain.WorkflowDefinition;
import com.enterprise.automation.domain.WorkflowStep;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Field snapshots for definition audit rows. Run history is not a configuration change
 * and is not diffed here.
 */
public final class AuditChanges {

    public static final int VALUE_LIMIT = 180;
    public static final int TEXT_LIMIT = 4000;

    private AuditChanges() {}

    public static Map<String, String> job(JobDefinition job) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", job.getName());
        fields.put("description", job.getDescription());
        fields.put("type", job.getJobType() == null ? null : job.getJobType().name());
        fields.put("payload", job.getPayload());
        fields.put("preferredAgent", job.getPreferredAgent());
        fields.put("enabled", Boolean.toString(job.isEnabled()));
        fields.put("retries", Integer.toString(job.getMaxRetries()));
        fields.put("timeout", Integer.toString(job.getTimeoutSeconds()));
        fields.put("concurrency", Integer.toString(job.getMaxConcurrent()));
        fields.put("workspace", job.getWorkspace() == null ? null : job.getWorkspace().getSlug());
        return fields;
    }

    public static Map<String, String> workflow(WorkflowDefinition workflow) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", workflow.getName());
        fields.put("description", workflow.getDescription());
        fields.put("enabled", Boolean.toString(workflow.isEnabled()));
        fields.put("continueOnFailure", Boolean.toString(continuesOnFailure(workflow)));
        fields.put("steps", stepNames(workflow));
        fields.put("workspace", workflow.getWorkspace() == null ? null : workflow.getWorkspace().getSlug());
        return fields;
    }

    public static Map<String, String> schedule(ScheduleDefinition schedule) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", schedule.getName());
        fields.put("cron", schedule.getCronExpression());
        fields.put("enabled", Boolean.toString(schedule.isEnabled()));
        fields.put("job", schedule.getJob() == null ? null : schedule.getJob().getName());
        fields.put("workflow", schedule.getWorkflow() == null ? null : schedule.getWorkflow().getName());
        fields.put("workspace", schedule.getWorkspace() == null ? null : schedule.getWorkspace().getSlug());
        return fields;
    }

    /** One line per set field. Blank values are omitted. */
    public static String snapshot(Map<String, String> fields) {
        if (fields == null || fields.isEmpty()) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            String value = normalize(entry.getValue());
            if (value == null) {
                continue;
            }
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(entry.getKey()).append(": ").append(plain(value));
        }
        return limit(text.toString());
    }

    /** One line per changed field, {@code name: "old" -> "new"}. */
    public static String between(Map<String, String> before, Map<String, String> after) {
        Map<String, String> left = before == null ? Map.of() : before;
        Map<String, String> right = after == null ? Map.of() : after;
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(left.keySet());
        keys.addAll(right.keySet());
        StringBuilder text = new StringBuilder();
        for (String key : keys) {
            String oldValue = normalize(left.get(key));
            String newValue = normalize(right.get(key));
            if (java.util.Objects.equals(oldValue, newValue)) {
                continue;
            }
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(key).append(": ").append(display(oldValue)).append(" -> ").append(display(newValue));
        }
        if (text.length() == 0) {
            return "no field changes";
        }
        return limit(text.toString());
    }

    public static String limit(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.length() <= TEXT_LIMIT) {
            return trimmed;
        }
        return trimmed.substring(0, TEXT_LIMIT - 1) + "…";
    }

    private static boolean continuesOnFailure(WorkflowDefinition workflow) {
        if (workflow.getSteps() == null) {
            return false;
        }
        return workflow.getSteps().stream()
                .filter(step -> step.getStepOrder() > 1)
                .anyMatch(step -> step.getStepCondition() == StepCondition.ALWAYS);
    }

    private static String stepNames(WorkflowDefinition workflow) {
        if (workflow.getSteps() == null || workflow.getSteps().isEmpty()) {
            return null;
        }
        return workflow.getSteps().stream()
                .sorted(Comparator.comparingInt(WorkflowStep::getStepOrder))
                .map(step -> step.getJob() == null || step.getJob().getName() == null
                        ? "?"
                        : step.getJob().getName())
                .collect(Collectors.joining(" > "));
    }

    private static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String plain(String value) {
        String shown = escape(value);
        if (shown.length() <= VALUE_LIMIT) {
            return shown;
        }
        return shown.substring(0, VALUE_LIMIT - 1) + "…";
    }

    private static String display(String value) {
        if (value == null) {
            return "\"\"";
        }
        return "\"" + plain(value) + "\"";
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n");
    }
}
