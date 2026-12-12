package com.enterprise.automation.web;

import com.enterprise.automation.repo.JobDefinitionRepository;
import com.enterprise.automation.repo.WorkspaceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DefinitionTransferWebTest {

    @Autowired MockMvc mockMvc;
    @Autowired JobDefinitionRepository jobs;
    @Autowired WorkspaceRepository workspaces;

    @Test
    void anonymousIsSentToLogin() throws Exception {
        mockMvc.perform(get("/admin/definitions"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
        mockMvc.perform(get("/admin/definitions/export"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
    }

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void viewerCannotSeeOrOpenTheJobFile() throws Exception {
        mockMvc.perform(get("/admin/definitions")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/definitions/import").with(csrf())).andExpect(status().isForbidden());
        String home = mockMvc.perform(get("/")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(home).doesNotContain("/admin/definitions");
    }

    @Test
    @WithMockUser(username = "operator", roles = "OPERATOR")
    void operatorCannotSeeOrOpenTheJobFile() throws Exception {
        mockMvc.perform(get("/admin/definitions")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/definitions/export")).andExpect(status().isForbidden());
        mockMvc.perform(multipart("/admin/definitions/import").file(jsonFile("{}")).with(csrf()))
                .andExpect(status().isForbidden());
        String home = mockMvc.perform(get("/")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(home).doesNotContain("/admin/definitions");
    }

    @Test
    @WithMockUser(username = "admin", roles = {"ADMIN", "OPERATOR", "VIEWER"})
    void adminReviewsAndAppliesAnAddition() throws Exception {
        String home = mockMvc.perform(get("/")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(home).contains("/admin/definitions");
        assertThat(home).contains("sidebar-section");
        assertThat(home.indexOf("sidebar-section")).isLessThan(home.indexOf(">Administration<"));
        assertThat(home.indexOf(">Executions<")).isLessThan(home.indexOf(">Administration<"));
        assertThat(home.indexOf(">Administration<")).isLessThan(home.indexOf(">Audit<"));
        assertThat(home.indexOf(">Audit<")).isLessThan(home.indexOf(">Local users<"));
        assertThat(home.indexOf(">Local users<")).isLessThan(home.indexOf(">Groups<"));
        assertThat(home.indexOf(">Groups<")).isLessThan(home.indexOf(">Job file<"));
        assertThat(home.indexOf(">Job file<")).isLessThan(home.indexOf("swagger-ui.html"));
        assertThat(home.indexOf("swagger-ui.html")).isLessThan(home.indexOf("/actuator/health"));
        assertThat(home.indexOf("/actuator/health")).isLessThan(home.indexOf(">Theme<"));
        assertThat(countOf(home, ">Audit<")).isEqualTo(1);

        mockMvc.perform(get("/admin/definitions"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Download job file")))
                .andExpect(content().string(containsString("Run history that was deleted")))
                .andExpect(content().string(containsString("version 1 file")))
                .andExpect(content().string(containsString("starts unchecked")));
        mockMvc.perform(get("/admin/definitions/export"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(content().string(containsString("justrunit-jobs")));

        String slug = "web-" + Long.toUnsignedString(System.nanoTime(), 36);
        String json = """
                {"format":"justrunit-jobs","version":1,"workspaces":[{"slug":"%s","name":"Web %s","jobs":[{"name":"from-file","jobType":"NOOP","payload":"ping"}]}]}
                """.formatted(slug, slug);
        MvcResult uploaded = mockMvc.perform(multipart("/admin/definitions/import")
                        .file(jsonFile(json))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String location = uploaded.getResponse().getRedirectedUrl();
        assertThat(location).startsWith("/admin/definitions/plans/");

        String page = mockMvc.perform(get(location))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(page).contains("Import plan");
        assertThat(page).contains("from-file");
        assertThat(page).contains(">ADD<");
        assertThat(page).contains("Create group");
        assertThat(page).contains("add\t" + slug + "\tfrom-file");

        mockMvc.perform(post(location + "/apply")
                        .param("change", "workspace-create\t" + slug + "\t")
                        .param("change", "add\t" + slug + "\tfrom-file")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/definitions"))
                .andExpect(flash().attribute("message", containsString("Snapshot")));

        var workspace = workspaces.findBySlug(slug).orElseThrow();
        assertThat(jobs.findByNameAndWorkspaceId("from-file", workspace.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void badJsonReturnsToThePage() throws Exception {
        mockMvc.perform(multipart("/admin/definitions/import")
                        .file(jsonFile("not-json"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/definitions"))
                .andExpect(flash().attribute("message", containsString("not valid JSON")));
    }

    private static int countOf(String text, String token) {
        int count = 0;
        int from = 0;
        while (true) {
            int found = text.indexOf(token, from);
            if (found < 0) {
                return count;
            }
            count++;
            from = found + token.length();
        }
    }

    private static MockMultipartFile jsonFile(String json) {
        return new MockMultipartFile("file", "jobs.json", "application/json", json.getBytes(StandardCharsets.UTF_8));
    }
}
