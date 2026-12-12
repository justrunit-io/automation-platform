package com.enterprise.automation.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Hibernate update adds indexes and never drops old ones. Postgres deployments that
 * already have the earlier execution indexes drop those after the replacements exist.
 */
@Component
public class DatabaseIndexMaintenance implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DatabaseIndexMaintenance.class);

    private final DataSource dataSource;
    private final JdbcTemplate jdbc;

    public DatabaseIndexMaintenance(DataSource dataSource, JdbcTemplate jdbc) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!postgres()) {
            return;
        }
        jdbc.execute("DROP INDEX IF EXISTS idx_exec_started");
        Long replacement = jdbc.queryForObject("""
                SELECT count(*) FROM pg_indexes
                WHERE schemaname = 'public' AND indexname = 'idx_exec_status_queued'
                """, Long.class);
        if (replacement != null && replacement > 0) {
            jdbc.execute("DROP INDEX IF EXISTS idx_exec_status");
        }
        log.info("Execution indexes are current");
    }

    private boolean postgres() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return product != null && product.toLowerCase(Locale.ROOT).contains("postgres");
        }
    }
}
