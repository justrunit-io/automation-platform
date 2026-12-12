package com.enterprise.automation.config;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.service.AgentService;
import com.enterprise.automation.service.JobService;
import com.enterprise.automation.service.ScheduleService;
import com.enterprise.automation.service.WorkflowService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.util.List;

@Configuration
public class DemoDataLoader {

    @Bean
    @Profile("!test")
    CommandLineRunner seed(JobService jobService,
                           AgentService agentService,
                           WorkflowService workflowService,
                           ScheduleService scheduleService) {
        return args -> {
            if (!jobService.findAll().isEmpty()) {
                return;
            }
            agentService.register("agent-local-1", "localhost", 5);
            agentService.register("agent-local-2", "localhost", 5);

            JobDefinition extract = new JobDefinition();
            extract.setName("extract-source");
            extract.setDescription("Extract records from source system");
            extract.setJobType(JobType.NOOP);
            extract.setPayload("extract batch=1000");
            extract = jobService.create(extract);

            JobDefinition transform = new JobDefinition();
            transform.setName("transform-data");
            transform.setDescription("Transform and validate");
            transform.setJobType(JobType.NOOP);
            transform.setPayload("transform rules=v2");
            transform = jobService.create(transform);

            JobDefinition load = new JobDefinition();
            load.setName("load-target");
            load.setDescription("Load into target warehouse");
            load.setJobType(JobType.NOOP);
            load.setPayload("load target=dwh");
            load = jobService.create(load);

            JobDefinition health = new JobDefinition();
            health.setName("http-health-sample");
            health.setDescription("Sample HTTP probe");
            health.setJobType(JobType.HTTP);
            health.setPayload("https://example.com");
            health.setMaxRetries(1);
            jobService.create(health);

            workflowService.create(
                    "nightly-etl",
                    "Serial extract → transform → load",
                    List.of(extract.getId(), transform.getId(), load.getId()));

            // every minute demo schedule (Spring 6-field cron)
            scheduleService.create("demo-minute-health", "0 * * * * *", health.getId(), null);
        };
    }
}
