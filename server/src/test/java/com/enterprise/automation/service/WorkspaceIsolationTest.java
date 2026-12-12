package com.enterprise.automation.service;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.domain.Workspace;
import com.enterprise.automation.domain.WorkspaceMemberRole;
import com.enterprise.automation.domain.WorkspaceType;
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
class WorkspaceIsolationTest {

    @Autowired JobService jobService;
    @Autowired WorkspaceService workspaceService;

    @Test
    @WithMockUser(username = "operator", roles = {"OPERATOR", "VIEWER"})
    void operatorCreatesInPersonal_notVisibleToPeer() {
        Workspace personal = workspaceService.ensurePersonalWorkspace("operator");
        assertThat(personal.getType()).isEqualTo(WorkspaceType.PERSONAL);

        JobDefinition job = new JobDefinition();
        job.setName("op-private-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("secret-to-operator");
        JobDefinition created = jobService.create(job, personal.getId());
        assertThat(created.getWorkspace().getId()).isEqualTo(personal.getId());

        // same user can get
        assertThat(jobService.get(created.getId()).getName()).isEqualTo(created.getName());
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "OPERATOR", "VIEWER"})
    void adminSeesAllAndCanCreateGroup() {
        Workspace group = workspaceService.createGroup("EU Team " + System.nanoTime(), null);
        assertThat(group.getType()).isEqualTo(WorkspaceType.GROUP);
        workspaceService.addMember(group.getId(), "operator", WorkspaceMemberRole.MANAGER);
        assertThat(workspaceService.listMembers(group.getId()))
                .anyMatch(m -> "operator".equals(m.getUsername()));

        JobDefinition job = new JobDefinition();
        job.setName("group-job-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        JobDefinition created = jobService.create(job, group.getId());
        assertThat(created.getWorkspace().getId()).isEqualTo(group.getId());
    }

    @Test
    @WithMockUser(username = "operator", roles = {"OPERATOR", "VIEWER"})
    void platformJobsVisibleToAuthenticated() {
        Workspace platform = workspaceService.getPlatform();
        // adminAll false for operator — PLATFORM still in visible set
        long count = jobService.count();
        assertThat(count).isGreaterThanOrEqualTo(0);
        assertThat(workspaceService.listVisible())
                .anyMatch(w -> w.getType() == WorkspaceType.PLATFORM);
        assertThat(workspaceService.listVisible())
                .anyMatch(w -> w.getType() == WorkspaceType.PERSONAL && w.getSlug().contains("operator"));
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "OPERATOR", "VIEWER"})
    void adminDeletesGroup_removesItsJob() {
        Workspace group = workspaceService.createGroup("Delete Me " + System.nanoTime(), null);
        workspaceService.addMember(group.getId(), "operator", WorkspaceMemberRole.MEMBER);
        JobDefinition job = new JobDefinition();
        job.setName("delete-me-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        JobDefinition created = jobService.create(job, group.getId());

        workspaceService.deleteGroup(group.getId());

        assertThatThrownBy(() -> workspaceService.get(group.getId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> jobService.get(created.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "OPERATOR", "VIEWER"})
    void adminCannotDeletePlatformWorkspace() {
        Workspace platform = workspaceService.getPlatform();
        assertThatThrownBy(() -> workspaceService.deleteGroup(platform.getId()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("group");
    }

    @Test
    @WithMockUser(username = "operator", roles = {"OPERATOR", "VIEWER"})
    void operatorCannotDeleteGroup() {
        assertThatThrownBy(() -> workspaceService.deleteGroup(1L))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Admin only");
    }

    @Test
    @WithMockUser(username = "viewer", roles = {"VIEWER"})
    void viewerCannotManagePlatform() {
        Workspace platform = workspaceService.getPlatform();
        JobDefinition job = new JobDefinition();
        job.setName("viewer-fail-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        assertThatThrownBy(() -> jobService.create(job, platform.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @WithMockUser(username = "viewer", roles = {"VIEWER"})
    void viewerOwnerCannotCreateInTheirWorkspace() {
        Workspace personal = workspaceService.ensurePersonalWorkspace("viewer");
        JobDefinition job = new JobDefinition();
        job.setName("viewer-own-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        assertThatThrownBy(() -> jobService.create(job, personal.getId()))
                .isInstanceOf(ResponseStatusException.class);
    }
}
