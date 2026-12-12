package com.enterprise.automation.web;

import com.enterprise.automation.domain.JobDefinition;
import com.enterprise.automation.domain.JobType;
import com.enterprise.automation.service.AgentService;
import com.enterprise.automation.service.JobService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ViewerPermissionWebTest {

    @Autowired MockMvc mockMvc;
    @Autowired JobService jobService;
    @Autowired AgentService agentService;

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void viewerPagesAreReadOnlyAndPostsAreRejected() throws Exception {
        SecurityContextHolder.clearContext();
        JobDefinition job = new JobDefinition();
        job.setName("viewer-read-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("visible");
        job = jobService.create(job);
        var agent = agentService.register("viewer-agent-" + System.nanoTime(), "host", 1);
        SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        "viewer", "n/a",
                        java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_VIEWER"))));

        String jobs = page("/jobs");
        assertThat(jobs).doesNotContain("Create job");
        assertThat(jobs).doesNotContain(">Run<");
        assertThat(jobs).doesNotContain(">Schedule<");
        assertThat(jobs).doesNotContain(">Edit<");
        assertThat(jobs).contains(">View<");

        String workflows = page("/workflows");
        assertThat(workflows).doesNotContain("Create workflow");
        assertThat(workflows).doesNotContain("Create serial workflow");
        assertThat(workflows).doesNotContain(">Run<");

        String schedules = page("/schedules");
        assertThat(schedules).doesNotContain("Create schedule");

        String agents = page("/agents");
        assertThat(agents).doesNotContain("Register agent");
        assertThat(agents).doesNotContain(">Remove<");
        assertThat(agents).doesNotContain(">Force<");
        assertThat(agents).contains("/agents/" + agent.getId());

        String edit = page("/jobs/" + job.getId() + "/edit");
        assertThat(edit).contains(job.getName());
        assertThat(edit).contains("Read only.");
        assertThat(edit).contains("disabled=\"disabled\"");
        assertThat(edit).doesNotContain("Save changes");

        mockMvc.perform(post("/jobs").with(csrf()).contentType(MediaType.APPLICATION_FORM_URLENCODED))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/jobs/" + job.getId() + "/run").with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/agents/" + agent.getId() + "/delete").with(csrf()))
                .andExpect(status().isForbidden());

        assertThat(agentService.get(agent.getId()).getName()).isEqualTo(agent.getName());
        SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        "viewer", "n/a",
                        java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_VIEWER"))));
        assertThatThrownBy(() -> agentService.delete(agent.getId(), false))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = "operator", roles = "OPERATOR")
    void operatorStillSeesChangeControls() throws Exception {
        SecurityContextHolder.clearContext();
        JobDefinition job = new JobDefinition();
        job.setName("operator-visible-" + System.nanoTime());
        job.setJobType(JobType.NOOP);
        job.setPayload("x");
        jobService.create(job);
        SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        "operator", "n/a",
                        java.util.List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_OPERATOR"))));

        String jobs = page("/jobs");
        assertThat(jobs).contains("Create job");
        assertThat(jobs).contains(">Edit<");
        assertThat(jobs).contains(">Run<");
        String agents = page("/agents");
        assertThat(agents).contains("Register agent");
    }

    private String page(String path) throws Exception {
        return mockMvc.perform(get(path)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
