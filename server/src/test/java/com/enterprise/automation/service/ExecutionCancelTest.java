package com.enterprise.automation.service;

import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ExecutionCancelTest {

    @Autowired JobService jobService;
    @Autowired ExecutionService executionService;

    @Test
    void cancelQueuedExecution() {
        JobDefinition job = new JobDefinition();
        job.setName("cancel-queued-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job.setEnabled(true);
        job.setMaxConcurrent(5);
        job = jobService.create(job);

        JobExecution exec = executionService.enqueueJob(job.getId(), "TEST");
        assertThat(exec.getStatus()).isEqualTo(ExecutionStatus.QUEUED);

        JobExecution cancelled = executionService.cancelJobExecution(exec.getId());
        assertThat(cancelled.getStatus()).isEqualTo(ExecutionStatus.CANCELLED);
        assertThat(cancelled.getFinishedAt()).isNotNull();
    }

    @Test
    void cancelIsIdempotentWhenAlreadyCancelled() {
        JobDefinition job = new JobDefinition();
        job.setName("cancel-idem-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        job.setEnabled(true);
        job = jobService.create(job);

        JobExecution exec = executionService.enqueueJob(job.getId(), "TEST");
        executionService.cancelJobExecution(exec.getId());
        JobExecution again = executionService.cancelJobExecution(exec.getId());
        assertThat(again.getStatus()).isEqualTo(ExecutionStatus.CANCELLED);
    }
}
