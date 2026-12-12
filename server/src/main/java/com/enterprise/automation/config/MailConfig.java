package com.enterprise.automation.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * Only load JavaMail infrastructure when email notifications are enabled.
 * Prevents empty SMTP settings from failing the Actuator mail health indicator
 * and reporting the whole application as DOWN.
 */
@Configuration
@ConditionalOnProperty(prefix = "automation.notifications.email", name = "enabled", havingValue = "true")
@Import(MailSenderAutoConfiguration.class)
public class MailConfig {
}
