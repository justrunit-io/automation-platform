package com.enterprise.automation.service;

import com.enterprise.automation.config.NotificationProperties;
import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobExecution;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class EmailNotificationService {

    private static final Logger log = LoggerFactory.getLogger(EmailNotificationService.class);

    private final NotificationProperties properties;
    private final ObjectProvider<JavaMailSender> mailSender;

    public EmailNotificationService(NotificationProperties properties,
                                    ObjectProvider<JavaMailSender> mailSender) {
        this.properties = properties;
        this.mailSender = mailSender;
    }

    /**
     * Notify for a terminal job execution status (SUCCESS or FAILED).
     * No-ops when disabled, misconfigured, or status is not terminal success/failure.
     */
    public void notifyJobTerminal(JobExecution exec) {
        if (exec == null || exec.getStatus() == null) {
            return;
        }
        ExecutionStatus status = exec.getStatus();
        if (status == ExecutionStatus.FAILED && properties.isNotifyOnFailure()) {
            send(exec, "FAILED");
        } else if (status == ExecutionStatus.SUCCESS && properties.isNotifyOnSuccess()) {
            send(exec, "SUCCESS");
        }
    }

    private void send(JobExecution exec, String outcome) {
        if (!properties.isEnabled()) {
            return;
        }
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) {
            log.debug("Email notifications enabled but JavaMailSender is not available (set spring.mail.host)");
            return;
        }
        List<String> recipients = resolveRecipients();
        if (recipients.isEmpty()) {
            log.warn("Email notifications enabled but automation.notifications.email.to is empty");
            return;
        }
        String jobName = exec.getJob() != null ? exec.getJob().getName() : "?";
        String subject = properties.getSubjectPrefix() + " Job " + outcome + ": " + jobName
                + " (exec #" + exec.getId() + ")";
        String body = """
                Job execution notification

                Outcome: %s
                Execution ID: %s
                Job: %s
                Trigger: %s
                Attempt: %s
                Agent: %s
                Queued: %s
                Started: %s
                Finished: %s
                Error: %s

                Log (truncated):
                %s
                """.formatted(
                outcome,
                exec.getId(),
                jobName,
                exec.getTriggerSource(),
                exec.getAttempt(),
                exec.getAgent() != null ? exec.getAgent().getName() : "—",
                exec.getQueuedAt(),
                exec.getStartedAt(),
                exec.getFinishedAt(),
                exec.getErrorMessage() != null ? exec.getErrorMessage() : "—",
                truncate(exec.getLogOutput(), 4000)
        );
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(properties.getFrom());
            message.setTo(recipients.toArray(String[]::new));
            message.setSubject(subject);
            message.setText(body);
            sender.send(message);
            log.info("Sent {} notification for execution #{} to {}", outcome, exec.getId(), recipients);
        } catch (Exception ex) {
            log.warn("Failed to send email notification for execution #{}: {}", exec.getId(), ex.getMessage());
        }
    }

    private List<String> resolveRecipients() {
        List<String> all = new java.util.ArrayList<>();
        if (StringUtils.hasText(properties.getTo())) {
            Arrays.stream(properties.getTo().split(","))
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .forEach(all::add);
        }
        if (properties.getRecipients() != null) {
            properties.getRecipients().stream()
                    .filter(StringUtils::hasText)
                    .map(String::trim)
                    .forEach(all::add);
        }
        return all.stream().distinct().collect(Collectors.toList());
    }

    private static String truncate(String s, int max) {
        if (s == null || s.isBlank()) {
            return "(no output)";
        }
        if (s.length() <= max) {
            return s;
        }
        return s.substring(0, max) + "\n...[truncated]";
    }
}
