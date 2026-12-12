package com.enterprise.automation.service;

import com.enterprise.automation.domain.AuditEvent;
import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkspaceMemberRole;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class AuditTrailTest {

    @Autowired JobService jobService;
    @Autowired WorkspaceService workspaceService;
    @Autowired AuditService auditService;

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void fieldValuesStayInsideWorkspacesThePersonCanSee() {
        SecurityContextHolder.clearContext();
        String groupSecret = "group-secret-" + System.nanoTime();
        String platformSecret = "platform-secret-" + System.nanoTime();

        Workspace group = workspaceService.createGroup("Audit Group " + System.nanoTime(), null);
        JobDefinition groupJob = job(groupSecret);
        groupJob = jobService.create(groupJob, group.getId());
        jobService.update(groupJob.getId(), patch(groupJob.getName(), groupSecret + "-v2"));

        Workspace platform = workspaceService.getPlatform();
        JobDefinition platformJob = job(platformSecret);
        platformJob = jobService.create(platformJob, platform.getId());

        signInAsViewer();
        assertThat(auditService.search(groupSecret, null, null, null, null, PageRequest.of(0, 20)).getContent())
                .isEmpty();

        Page<AuditEvent> byName = auditService.search(
                groupJob.getName(), null, "JobDefinition", null, null, PageRequest.of(0, 20));
        assertThat(byName.getContent()).isNotEmpty();
        assertThat(byName.getContent()).allSatisfy(event -> assertThat(event.getChanges()).isNull());
        assertThat(byName.getContent()).anyMatch(event -> "UPDATE".equals(event.getAction()));

        assertThat(auditService.search(platformSecret, null, null, null, null, PageRequest.of(0, 20)).getContent())
                .anyMatch(event -> event.getChanges() != null && event.getChanges().contains(platformSecret));

        SecurityContextHolder.clearContext();
        workspaceService.addMember(group.getId(), "viewer", WorkspaceMemberRole.MEMBER);
        signInAsViewer();
        assertThat(auditService.search(groupSecret, null, null, null, null, PageRequest.of(0, 20)).getContent())
                .anyMatch(event -> event.getChanges() != null && event.getChanges().contains(groupSecret));
    }

    private static JobDefinition job(String payload) {
        JobDefinition job = new JobDefinition();
        job.setName("audit-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload(payload);
        return job;
    }

    private static JobDefinition patch(String name, String payload) {
        JobDefinition patch = new JobDefinition();
        patch.setName(name);
        patch.setJobType(JobType.NOOP);
        patch.setPayload(payload);
        patch.setEnabled(true);
        return patch;
    }

    private static void signInAsViewer() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "viewer", "n/a", List.of(new SimpleGrantedAuthority("ROLE_VIEWER"))));
    }
}
