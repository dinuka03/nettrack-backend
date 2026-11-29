package com.nettrack.backend.repository;

import com.nettrack.backend.model.AppUsage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;

/**
 * JDBC repository for storing and querying persisted per-app data usage records in {@code network_app_usage}.
 */
@Repository
public class NetworkAppUsageRepository {

    private static final String UPSERT_SQL = """
            INSERT INTO network_app_usage
                (connection_name, app_name, app_category, period_type, period_key, rx_bytes, tx_bytes, total_bytes, last_updated_epoch_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(connection_name, app_name, period_type, period_key)
            DO UPDATE SET
                app_category = excluded.app_category,
                rx_bytes = excluded.rx_bytes,
                tx_bytes = excluded.tx_bytes,
                total_bytes = excluded.total_bytes,
                last_updated_epoch_ms = excluded.last_updated_epoch_ms
            """;

    private static final String FIND_BY_CONNECTION_AND_PERIOD_SQL = """
            SELECT app_name, app_category, rx_bytes, tx_bytes, total_bytes
            FROM network_app_usage
            WHERE connection_name = ? AND period_type = ? AND period_key = ?
            ORDER BY total_bytes DESC
            """;

    private final JdbcTemplate jdbcTemplate;

    public NetworkAppUsageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "JdbcTemplate must not be null");
    }

    public void saveAll(String connectionName, String periodType, String periodKey, List<AppUsage> apps, long nowEpochMs) {
        if (connectionName == null || periodType == null || periodKey == null || apps == null || apps.isEmpty()) {
            return;
        }

        jdbcTemplate.batchUpdate(UPSERT_SQL, apps, apps.size(), (ps, app) -> {
            ps.setString(1, connectionName);
            ps.setString(2, app.appName());
            ps.setString(3, app.category());
            ps.setString(4, periodType);
            ps.setString(5, periodKey);
            ps.setLong(6, app.rxBytes());
            ps.setLong(7, app.txBytes());
            ps.setLong(8, app.totalBytes());
            ps.setLong(9, nowEpochMs);
        });
    }

    public List<AppUsage> findByConnectionAndPeriod(String connectionName, String periodType, String periodKey) {
        if (connectionName == null || periodType == null || periodKey == null) {
            return List.of();
        }

        return jdbcTemplate.query(
                FIND_BY_CONNECTION_AND_PERIOD_SQL,
                (rs, rowNum) -> new AppUsage(
                        rs.getString("app_name"),
                        rs.getString("app_category"),
                        rs.getLong("rx_bytes"),
                        rs.getLong("tx_bytes"),
                        rs.getLong("total_bytes")
                ),
                connectionName,
                periodType,
                periodKey
        );
    }
}
