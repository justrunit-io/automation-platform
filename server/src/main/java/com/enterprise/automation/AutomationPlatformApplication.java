package com.enterprise.automation;

import com.enterprise.automation.config.NotificationProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Mail auto-configuration is imported only when
 * {@code automation.notifications.email.enabled=true} (see {@code MailConfig}).
 * That keeps Actuator health green when SMTP is not configured.
 */
@SpringBootApplication(exclude = MailSenderAutoConfiguration.class)
@EnableScheduling
@EnableConfigurationProperties(NotificationProperties.class)
public class AutomationPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(AutomationPlatformApplication.class, args);
    }
}
