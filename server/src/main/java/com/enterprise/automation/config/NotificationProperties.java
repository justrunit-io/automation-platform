package com.enterprise.automation.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "automation.notifications.email")
public class NotificationProperties {

    /** Master switch. When false, no emails are sent. */
    private boolean enabled = false;

    /** Send email when a job execution ends FAILED (after retries exhausted). */
    private boolean notifyOnFailure = true;

    /** Send email when a job execution ends SUCCESS. Off by default. */
    private boolean notifyOnSuccess = false;

    private String from = "automation@localhost";

    /**
     * Recipient addresses. Prefer comma-separated string via env
     * {@code AUTOMATION_NOTIFICATIONS_EMAIL_TO}. List binding also supported in YAML.
     */
    private String to = "";

    private List<String> recipients = new ArrayList<>();

    private String subjectPrefix = "[Automation]";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isNotifyOnFailure() {
        return notifyOnFailure;
    }

    public void setNotifyOnFailure(boolean notifyOnFailure) {
        this.notifyOnFailure = notifyOnFailure;
    }

    public boolean isNotifyOnSuccess() {
        return notifyOnSuccess;
    }

    public void setNotifyOnSuccess(boolean notifyOnSuccess) {
        this.notifyOnSuccess = notifyOnSuccess;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public String getTo() {
        return to;
    }

    public void setTo(String to) {
        this.to = to;
    }

    public List<String> getRecipients() {
        return recipients;
    }

    public void setRecipients(List<String> recipients) {
        this.recipients = recipients;
    }

    public String getSubjectPrefix() {
        return subjectPrefix;
    }

    public void setSubjectPrefix(String subjectPrefix) {
        this.subjectPrefix = subjectPrefix;
    }
}
