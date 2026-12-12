package com.enterprise.automation.web;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ErrorPageWebTest {

    @Autowired MockMvc mockMvc;

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminSeesARedactedExceptionAndStack() throws Exception {
        mockMvc.perform(get("/error")
                        .accept(MediaType.TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/audit?q=password=s3cret-value")
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION,
                                new IllegalStateException("connect password=s3cret-value")))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(containsString("System error")))
                .andExpect(content().string(containsString("IllegalStateException")))
                .andExpect(content().string(containsString("password=[redacted]")))
                .andExpect(content().string(not(containsString("s3cret-value"))))
                .andExpect(content().string(containsString("/audit")))
                .andExpect(content().string(not(containsString("?q="))))
                .andExpect(content().string(containsString("ErrorPageWebTest")));
    }

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void viewerSeesTheExceptionWithoutTheStack() throws Exception {
        String html = mockMvc.perform(get("/error")
                        .accept(MediaType.TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/audit")
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION,
                                new IllegalStateException("password=s3cret-value")))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string(containsString("IllegalStateException")))
                .andExpect(content().string(containsString("password=[redacted]")))
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(html).doesNotContain("at com.enterprise");
        org.assertj.core.api.Assertions.assertThat(html).doesNotContain("s3cret-value");
    }

    @Test
    void apiErrorOmitsTheStackAndTheSecret() throws Exception {
        mockMvc.perform(get("/error")
                        .accept(MediaType.APPLICATION_JSON)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 500)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/jobs")
                        .requestAttr(RequestDispatcher.ERROR_EXCEPTION,
                                new IllegalStateException("password=s3cret-value")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value(containsString("[redacted]")))
                .andExpect(jsonPath("$.message").value(not(containsString("s3cret-value"))))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    @WithMockUser(username = "viewer", roles = "VIEWER")
    void missingPageSaysItWasNotFound() throws Exception {
        mockMvc.perform(get("/error")
                        .accept(MediaType.TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
                        .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/missing"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Page not found")))
                .andExpect(content().string(not(containsString("System error"))));
    }
}
