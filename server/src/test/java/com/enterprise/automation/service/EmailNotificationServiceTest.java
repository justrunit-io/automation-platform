package com.enterprise.automation.service;

import com.enterprise.automation.config.NotificationProperties;
import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmailNotificationServiceTest {

    private NotificationProperties properties;
    private JavaMailSender mailSender;
    private EmailNotificationService service;
    private final AtomicReference<SimpleMailMessage> last = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        properties = new NotificationProperties();
        properties.setEnabled(true);
        properties.setNotifyOnFailure(true);
        properties.setNotifyOnSuccess(false);
        properties.setFrom("from@test.local");
        properties.setTo("ops@test.local");
        mailSender = mock(JavaMailSender.class);
        doAnswer(inv -> {
            last.set(inv.getArgument(0));
            return null;
        }).when(mailSender).send(any(SimpleMailMessage.class));
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);
        service = new EmailNotificationService(properties, provider);
    }

    @Test
    void sendsOnFailureWhenEnabled() {
        JobExecution exec = sample(ExecutionStatus.FAILED);
        service.notifyJobTerminal(exec);
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));
        assertThat(last.get().getSubject()).contains("FAILED");
        assertThat(last.get().getTo()).contains("ops@test.local");
    }

    @Test
    void skipsSuccessWhenNotifyOnSuccessFalse() {
        service.notifyJobTerminal(sample(ExecutionStatus.SUCCESS));
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void sendsSuccessWhenEnabled() {
        properties.setNotifyOnSuccess(true);
        service.notifyJobTerminal(sample(ExecutionStatus.SUCCESS));
        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));
        assertThat(last.get().getSubject()).contains("SUCCESS");
    }

    @Test
    void noOpWhenMasterDisabled() {
        properties.setEnabled(false);
        service.notifyJobTerminal(sample(ExecutionStatus.FAILED));
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    private static JobExecution sample(ExecutionStatus status) {
        JobDefinition job = new JobDefinition();
        job.setId(1L);
        job.setName("nightly");
        job.setJobType(JobType.NOOP);
        JobExecution exec = new JobExecution();
        exec.setId(42L);
        exec.setJob(job);
        exec.setStatus(status);
        exec.setTriggerSource("TEST");
        exec.setAttempt(1);
        exec.setErrorMessage(status == ExecutionStatus.FAILED ? "boom" : null);
        exec.setLogOutput("log line");
        return exec;
    }
}
