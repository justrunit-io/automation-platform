package com.enterprise.automation.service;

import com.enterprise.automation.domain.ExecutionStatus;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobExecution;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.repo.JobDefinitionRepository;
import com.enterprise.automation.repo.JobExecutionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class JobServiceTest {

    @Autowired
    JobService jobService;
    @Autowired
    JobDefinitionRepository jobRepository;
    @Autowired
    JobExecutionRepository executionRepository;

    @Test
    void createAndGetJob() {
        JobDefinition job = new JobDefinition();
        job.setName("unit-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("hello");
        JobDefinition saved = jobService.create(job);

        JobDefinition found = jobService.get(saved.getId());
        assertThat(found.getName()).isEqualTo(job.getName());
        assertThat(found.getJobType()).isEqualTo(JobType.NOOP);
    }

    @Test
    void rejectsDuplicateNames() {
        String name = "dup-job-" + System.nanoTime();
        JobDefinition job = new JobDefinition();
        job.setName(name);
        job.setJobType(JobType.NOOP);
        jobService.create(job);

        JobDefinition again = new JobDefinition();
        again.setName(name);
        again.setJobType(JobType.COMMAND);
        assertThatThrownBy(() -> jobService.create(again))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "OPERATOR", "VIEWER"})
    void adminDelete_removesJobAndItsHistory() {
        JobDefinition job = new JobDefinition();
        job.setName("delete-history-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        JobDefinition saved = jobService.create(job);

        JobExecution execution = new JobExecution();
        execution.setJob(saved);
        execution.setWorkspaceId(saved.getWorkspace().getId());
        execution.setStatus(ExecutionStatus.SUCCESS);
        JobExecution savedExecution = executionRepository.save(execution);

        jobService.delete(saved.getId());

        assertThat(jobRepository.findById(saved.getId())).isEmpty();
        assertThat(executionRepository.findById(savedExecution.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = "operator", roles = {"OPERATOR", "VIEWER"})
    void operatorCannotDeleteJob() {
        JobDefinition job = new JobDefinition();
        job.setName("operator-no-delete-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        JobDefinition saved = jobService.create(job, null);

        assertThatThrownBy(() -> jobService.delete(saved.getId()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Admin only");
    }
}
