package com.enterprise.automation.web;

import com.enterprise.automation.domain.AuditEvent;
import com.enterprise.automation.repo.AuditEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiCatalogAndAuditWebTest {

    @Autowired MockMvc mockMvc;
    @Autowired AuditEventRepository auditEvents;

    @Test
    void swaggerAndAuditRequireLogin() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
        mockMvc.perform(get("/audit"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
    }

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void viewerCannotOpenTheApi() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isForbidden());
        mockMvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isForbidden());
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().isForbidden());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/jobs")).andExpect(status().isForbidden());

        String home = mockMvc.perform(get("/")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(home).doesNotContain("swagger-ui.html");
        assertThat(home).doesNotContain("/actuator/health");
        assertThat(home).doesNotContain(">REST API<");
        assertThat(home).doesNotContain(">Health<");
    }

    @Test
    @WithMockUser(username = "operator", roles = "OPERATOR")
    void operatorCanCallTheApiButCannotOpenTheCatalog() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isForbidden());
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().isForbidden());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/jobs")).andExpect(status().isOk());

        String home = mockMvc.perform(get("/")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(home).doesNotContain("swagger-ui.html");
        assertThat(home).doesNotContain("/actuator/health");
        assertThat(home).doesNotContain(">REST API<");
        assertThat(home).doesNotContain(">Health<");
        assertThat(home).doesNotContain(">Administration<");
        assertThat(home).doesNotContain(">Local users<");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminSeesTheApiCatalog() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Just Run It API"))
                .andExpect(jsonPath("$.paths['/api/v1/jobs']").exists())
                .andExpect(jsonPath("$.paths['/actuator/health']").doesNotExist());

        MvcResult welcome = mockMvc.perform(get("/swagger-ui.html")).andReturn();
        int status = welcome.getResponse().getStatus();
        if (status >= 300 && status < 400) {
            String location = welcome.getResponse().getRedirectedUrl();
            assertThat(location).contains("swagger-ui");
            String path = location.startsWith("http") ? location.substring(location.indexOf("/swagger-ui")) : location;
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                            .string(containsString("Swagger UI")));
        } else {
            assertThat(status).isEqualTo(200);
            assertThat(welcome.getResponse().getContentAsString()).contains("Swagger UI");
        }
    }

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void auditPageAndMenuLinkRender() throws Exception {
        mockMvc.perform(get("/audit"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(containsString("Change history")));

        mockMvc.perform(get("/audit").param("from", "not-a-date"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(containsString("Use dates as YYYY-MM-DD.")));

        String home = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(home.indexOf(">Executions<")).isLessThan(home.indexOf(">Audit<"));
        assertThat(home.indexOf(">Audit<")).isLessThan(home.indexOf(">Theme<"));
        assertThat(home).doesNotContain("swagger-ui.html");
        assertThat(home).doesNotContain("/actuator/health");
        assertThat(home).doesNotContain(">Health<");
        assertThat(home).doesNotContain(">Administration<");
        assertThat(home).contains("Audit trail");
    }

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void auditSearchWithReservedCharactersRenders() throws Exception {
        mockMvc.perform(get("/audit").param("q", "a&b #c"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Change history")));
    }

    @Test
    @Transactional
    @WithMockUser(username = "admin", roles = "ADMIN")
    void auditSearchWithAHashRendersTheNextPageLink() throws Exception {
        for (int i = 0; i < 21; i++) {
            auditEvents.save(AuditEvent.of("UPDATE", "JobDefinition", (long) i, "hash-marker # " + i));
        }
        String html = mockMvc.perform(get("/audit").param("q", "#").param("size", "20"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html).contains("hash-marker #");
        assertThat(html).contains("q=%23");
        assertThat(html).doesNotContain("q=#");
    }
}
