package com.enterprise.automation.api;

import com.enterprise.automation.service.AgentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "admin", roles = {"ADMIN", "OPERATOR", "VIEWER"})
class JobRestControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired AgentService agentService;

    @BeforeEach
    void setup() {
        agentService.register("api-agent", "localhost", 5);
    }

    @Test
    void createListAndRunJob() throws Exception {
        String name = "api-job-" + System.nanoTime();
        String body = objectMapper.writeValueAsString(Map.of(
                "name", name,
                "jobType", "NOOP",
                "payload", "from-api",
                "enabled", true,
                "maxRetries", 0,
                "timeoutSeconds", 60,
                "maxConcurrent", 2
        ));

        String response = mockMvc.perform(post("/api/v1/jobs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(name))
                .andReturn().getResponse().getContentAsString();

        long id = objectMapper.readTree(response).get("id").asLong();

        mockMvc.perform(get("/api/v1/jobs").param("q", name))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.name=='" + name + "')]").exists())
                .andExpect(jsonPath("$.totalElements").isNumber())
                .andExpect(jsonPath("$.page").value(0));

        mockMvc.perform(post("/api/v1/jobs/" + id + "/run"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"));
    }
}
