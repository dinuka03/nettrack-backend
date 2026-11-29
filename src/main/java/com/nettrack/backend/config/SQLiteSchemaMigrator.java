package com.nettrack.backend.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;

/**
 * Performs an idempotent, transactional SQLite schema migration for existing NetTrack databases
 * created with the legacy {@code CHECK (interface_name = 'wlp3s0')} constraint.
 */
@Component
public class SQLiteSchemaMigrator {

    private static final Logger log = LoggerFactory.getLogger(SQLiteSchemaMigrator.class);

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    public SQLiteSchemaMigrator(DataSource dataSource, JdbcTemplate jdbcTemplate) {
        this.dataSource = Objects.requireNonNull(dataSource, "DataSource must not be null");
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "JdbcTemplate must not be null");
    }

    @PostConstruct
    public void migrateIfNeeded() {
        List<String> ddlList = jdbcTemplate.query(
                "SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'network_interval_usage'",
                (rs, rowNum) -> rs.getString("sql")
        );

        if (ddlList.isEmpty() || ddlList.get(0) == null) {
            return;
        }

        String ddl = ddlList.get(0);
        if (ddl.contains("'wlp3s0'")) {
            log.info("Migrating legacy network_interval_usage table to support multi-adapter interface names...");
            try (Connection conn = dataSource.getConnection()) {
                boolean previousAutoCommit = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute("DROP TABLE IF EXISTS network_interval_usage_new");
                    stmt.execute("""
                            CREATE TABLE network_interval_usage_new (
                                id                   INTEGER PRIMARY KEY,
                                interface_name       TEXT NOT NULL CHECK (length(trim(interface_name)) > 0),
                                rx_bytes_delta       INTEGER NOT NULL CHECK (rx_bytes_delta >= 0),
                                tx_bytes_delta       INTEGER NOT NULL CHECK (tx_bytes_delta >= 0),
                                duration_seconds     REAL NOT NULL CHECK (duration_seconds > 0),
                                recorded_at_epoch_ms INTEGER NOT NULL,
                                connection_name      TEXT
                            )
                            """);
                    stmt.execute("""
                            INSERT INTO network_interval_usage_new
                                (id, interface_name, rx_bytes_delta, tx_bytes_delta, duration_seconds, recorded_at_epoch_ms, connection_name)
                            SELECT id, interface_name, rx_bytes_delta, tx_bytes_delta, duration_seconds, recorded_at_epoch_ms, NULL
                            FROM network_interval_usage
                            """);
                    stmt.execute("DROP TABLE network_interval_usage");
                    stmt.execute("ALTER TABLE network_interval_usage_new RENAME TO network_interval_usage");
                    conn.commit();
                    log.info("SQLite schema migration completed successfully.");
                } catch (SQLException e) {
                    try {
                        conn.rollback();
                    } catch (SQLException suppressed) {
                        e.addSuppressed(suppressed);
                    }
                    throw new IllegalStateException("Failed to migrate SQLite network_interval_usage table", e);
                } finally {
                    conn.setAutoCommit(previousAutoCommit);
                }
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to acquire connection for SQLite schema migration", e);
            }
        }

        // Check if connection_name column exists, if not, add it
        List<String> columns = jdbcTemplate.query(
                "PRAGMA table_info(network_interval_usage)",
                (rs, rowNum) -> rs.getString("name")
        );
        if (!columns.contains("connection_name")) {
            log.info("Adding connection_name column to network_interval_usage table...");
            jdbcTemplate.execute("ALTER TABLE network_interval_usage ADD COLUMN connection_name TEXT");
            log.info("Added connection_name column successfully.");
        }

        // Ensure network_app_usage table exists
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS network_app_usage (
                    id                    INTEGER PRIMARY KEY AUTOINCREMENT,
                    connection_name       TEXT NOT NULL,
                    app_name              TEXT NOT NULL,
                    app_category          TEXT NOT NULL,
                    period_type           TEXT NOT NULL,
                    period_key            TEXT NOT NULL,
                    rx_bytes              INTEGER NOT NULL,
                    tx_bytes              INTEGER NOT NULL,
                    total_bytes           INTEGER NOT NULL,
                    last_updated_epoch_ms INTEGER NOT NULL,
                    UNIQUE(connection_name, app_name, period_type, period_key)
                )
                """);
    }
}
