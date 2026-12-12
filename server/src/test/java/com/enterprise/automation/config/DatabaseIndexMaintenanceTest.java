package com.enterprise.automation.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class DatabaseIndexMaintenanceTest {

    @Autowired JdbcTemplate jdbc;

    @Test
    void executionAndAuditIndexesMatchTheQueries() {
        List<String> execution = indexNames("JOB_EXECUTIONS");
        assertThat(execution).anyMatch(name -> name.equalsIgnoreCase("idx_exec_status_queued"));
        assertThat(execution).anyMatch(name -> name.equalsIgnoreCase("idx_exec_agent_status"));
        assertThat(execution).anyMatch(name -> name.equalsIgnoreCase("idx_exec_workspace_queued"));
        assertThat(execution).anyMatch(name -> name.equalsIgnoreCase("idx_exec_job"));
        assertThat(execution).noneMatch(name -> name.equalsIgnoreCase("idx_exec_started"));
        assertThat(execution).noneMatch(name -> name.equalsIgnoreCase("idx_exec_status"));

        List<String> audit = indexNames("AUDIT_EVENTS");
        assertThat(audit).anyMatch(name -> name.equalsIgnoreCase("idx_audit_created"));
    }

    private List<String> indexNames(String table) {
        return jdbc.queryForList("""
                SELECT INDEX_NAME FROM INFORMATION_SCHEMA.INDEXES
                WHERE UPPER(TABLE_NAME) = ?
                """, String.class, table);
    }
}
