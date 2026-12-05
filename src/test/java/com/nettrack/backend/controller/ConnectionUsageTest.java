package com.nettrack.backend.controller;

import com.nettrack.backend.model.ConnectionUsage;
import com.nettrack.backend.model.ConnectionUsageSummary;
import com.nettrack.backend.repository.NetworkIntervalUsageRepository;
import com.nettrack.backend.service.NetworkMonitoringStateHolder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionUsageTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("ConnectionUsage endpoint aggregates separate totals for two connections and preserves unassigned records")
    void connectionUsageEndpointAggregatesCorrectly() {
        Path dbPath = tempDir.resolve("conn_test.db");
        DriverManagerDataSource ds = new DriverManagerDataSource("jdbc:sqlite:" + dbPath.toAbsolutePath(), "sa", "");
        JdbcTemplate jdbc = new JdbcTemplate(ds);

        jdbc.execute("""
                CREATE TABLE network_interval_usage (
                    id INTEGER PRIMARY KEY,
                    interface_name TEXT NOT NULL,
                    rx_bytes_delta INTEGER NOT NULL,
                    tx_bytes_delta INTEGER NOT NULL,
                    duration_seconds REAL NOT NULL,
                    recorded_at_epoch_ms INTEGER NOT NULL,
                    connection_name TEXT
                )
                """);

        long now = Instant.now().toEpochMilli();
        // Insert record for Home-Wifi
        jdbc.update("INSERT INTO network_interval_usage VALUES (1, 'Wi-Fi', 5000, 2000, 1.0, ?, 'Home-Wifi')", now - 5000);
        // Insert record for Office-Wifi
        jdbc.update("INSERT INTO network_interval_usage VALUES (2, 'Wi-Fi', 12000, 8000, 1.0, ?, 'Office-Wifi')", now - 3000);
        // Insert legacy record with NULL connection_name
        jdbc.update("INSERT INTO network_interval_usage VALUES (3, 'Wi-Fi', 3000, 1000, 1.0, ?, NULL)", now - 1000);

        NetworkIntervalUsageRepository repo = new NetworkIntervalUsageRepository(jdbc);
        NetworkMonitoringStateHolder stateHolder = new NetworkMonitoringStateHolder();

        NetworkMonitoringController controller = new NetworkMonitoringController(
                stateHolder, repo, Clock.systemUTC(), ZoneId.systemDefault()
        );

        ResponseEntity<ConnectionUsageSummary> response = controller.getConnectionUsage();
        assertNotNull(response);
        assertEquals(200, response.getStatusCode().value());

        ConnectionUsageSummary summary = response.getBody();
        assertNotNull(summary);

        List<ConnectionUsage> todayList = summary.today();
        assertNotNull(todayList);
        assertTrue(todayList.size() >= 3, "Expected at least Home-Wifi, Office-Wifi, and legacy/active connections");

        // Verify Office-Wifi has rx=12000, tx=8000, total=20000
        ConnectionUsage office = todayList.stream()
                .filter(c -> "Office-Wifi".equalsIgnoreCase(c.connectionName()))
                .findFirst().orElse(null);
        assertNotNull(office, "Office-Wifi entry should exist");
        assertEquals(12000, office.rxBytes());
        assertEquals(8000, office.txBytes());
        assertEquals(20000, office.totalBytes());

        // Verify Home-Wifi has rx=5000, tx=2000, total=7000
        ConnectionUsage home = todayList.stream()
                .filter(c -> "Home-Wifi".equalsIgnoreCase(c.connectionName()))
                .findFirst().orElse(null);
        assertNotNull(home, "Home-Wifi entry should exist");
        assertEquals(5000, home.rxBytes());
        assertEquals(2000, home.txBytes());
        assertEquals(7000, home.totalBytes());

        // Verify legacy record is present with null connectionName
        ConnectionUsage legacy = todayList.stream()
                .filter(c -> c.connectionName() == null)
                .findFirst().orElse(null);
        assertNotNull(legacy, "Legacy null connectionName entry should exist");
        assertEquals(3000, legacy.rxBytes());
        assertEquals(1000, legacy.txBytes());
        assertEquals(4000, legacy.totalBytes());
    }
}
