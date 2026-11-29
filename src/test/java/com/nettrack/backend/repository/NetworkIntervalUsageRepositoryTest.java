package com.nettrack.backend.repository;

import com.nettrack.backend.config.SQLiteDataSourceConfig;
import com.nettrack.backend.model.NetworkIntervalUsage;
import com.nettrack.backend.model.NetworkRateResult;
import com.nettrack.backend.model.PeriodUsageTotals;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.sql.init.SqlInitializationAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Real SQLite integration tests for {@link NetworkIntervalUsageRepository}.
 *
 * <p>Each test runs against a file-backed SQLite database in a JUnit {@code @TempDir}.
 * {@link ApplicationContextRunner} is used to create and close an isolated Spring context
 * (including HikariCP) within each test lambda. The pool is closed before the lambda returns,
 * which happens before {@code @TempDir} cleanup — no resource-ordering hazard exists.</p>
 *
 * <p>No test touches {@code data/nettrack.db}, starts monitoring, or introduces H2.</p>
 */
class NetworkIntervalUsageRepositoryTest {

    @TempDir
    Path tempDir;

    private static final Instant FIXED_INSTANT = Instant.ofEpochMilli(1_776_412_800_000L);

    private static final NetworkRateResult VALID_RESULT = new NetworkRateResult(
            "wlp3s0", 1000L, 500L, 100.0, 50.0, 10.0);

    private ApplicationContextRunner contextRunner(Path dbPath) {
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        DataSourceAutoConfiguration.class,
                        JdbcTemplateAutoConfiguration.class,
                        SqlInitializationAutoConfiguration.class
                ))
                .withUserConfiguration(SQLiteDataSourceConfig.class)
                .withBean(NetworkIntervalUsageRepository.class)
                .withPropertyValues(
                        "spring.datasource.url=jdbc:sqlite:" + dbPath.toAbsolutePath().normalize(),
                        "spring.datasource.driver-class-name=org.sqlite.JDBC",
                        "spring.datasource.hikari.maximum-pool-size=1",
                        "spring.sql.init.mode=always",
                        "spring.sql.init.schema-locations=classpath:schema.sql"
                );
    }

    // -------------------------------------------------------------------------
    // 1. Basic round-trip
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("1. Insert and findById round-trip returns identical stored values")
    void insertAndFindByIdRoundTrip() {
        Path db = tempDir.resolve("roundtrip.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            long id = repo.insert(VALID_RESULT, FIXED_INSTANT);
            assertTrue(id > 0, "Generated id must be positive");

            Optional<NetworkIntervalUsage> found = repo.findById(id);
            assertTrue(found.isPresent());
            NetworkIntervalUsage row = found.get();

            assertEquals(id, row.id());
            assertEquals("wlp3s0", row.interfaceName());
            assertEquals(1000L, row.rxBytesDelta());
            assertEquals(500L, row.txBytesDelta());
            assertEquals(10.0, row.durationSeconds(), 1e-9);
            assertEquals(FIXED_INSTANT, row.recordedAt());
        });
    }

    // -------------------------------------------------------------------------
    // 2. Generated ID actually identifies the inserted row
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("2. Generated ID is correctly associated with its inserted row")
    void generatedIdIsAssociatedWithItsRow() {
        Path db = tempDir.resolve("assoc.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult r1 = new NetworkRateResult("wlp3s0", 100L, 50L, 10.0, 5.0, 10.0);
            NetworkRateResult r2 = new NetworkRateResult("wlp3s0", 200L, 100L, 20.0, 10.0, 10.0);

            long id1 = repo.insert(r1, FIXED_INSTANT);
            long id2 = repo.insert(r2, FIXED_INSTANT);

            assertNotEquals(id1, id2);

            NetworkIntervalUsage row1 = repo.findById(id1).orElseThrow();
            NetworkIntervalUsage row2 = repo.findById(id2).orElseThrow();

            assertEquals(100L, row1.rxBytesDelta(), "id1 must map to r1 rx delta");
            assertEquals(200L, row2.rxBytesDelta(), "id2 must map to r2 rx delta");
        });
    }

    // -------------------------------------------------------------------------
    // 3. Multiple inserts produce distinct IDs
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("3. Multiple inserts produce distinct, increasing IDs")
    void multipleInsertsProduceDistinctIds() {
        Path db = tempDir.resolve("multi.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            long id1 = repo.insert(VALID_RESULT, FIXED_INSTANT);
            long id2 = repo.insert(VALID_RESULT, FIXED_INSTANT);
            long id3 = repo.insert(VALID_RESULT, FIXED_INSTANT);

            assertNotEquals(id1, id2);
            assertNotEquals(id2, id3);
            assertNotEquals(id1, id3);
            assertTrue(id1 < id2 && id2 < id3, "IDs should be monotonically increasing");
        });
    }

    // -------------------------------------------------------------------------
    // 4. Zero byte deltas
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("4. Zero rx and tx deltas are stored and retrieved exactly")
    void zeroByteDeltasStoredExactly() {
        Path db = tempDir.resolve("zero.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult zeroes = new NetworkRateResult("wlp3s0", 0L, 0L, 0.0, 0.0, 1.0);
            long id = repo.insert(zeroes, FIXED_INSTANT);
            NetworkIntervalUsage row = repo.findById(id).orElseThrow();

            assertEquals(0L, row.rxBytesDelta());
            assertEquals(0L, row.txBytesDelta());
        });
    }

    // -------------------------------------------------------------------------
    // 5. Values exceeding Integer.MAX_VALUE
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("5. Long values exceeding Integer.MAX_VALUE are stored without truncation")
    void largeByteValuesWithoutTruncation() {
        Path db = tempDir.resolve("large.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            long bigRx = 5_000_000_000L;  // > Integer.MAX_VALUE = 2_147_483_647
            long bigTx = 3_000_000_000L;
            NetworkRateResult big = new NetworkRateResult("wlp3s0", bigRx, bigTx, 500.0, 300.0, 10.0);

            long id = repo.insert(big, FIXED_INSTANT);
            NetworkIntervalUsage row = repo.findById(id).orElseThrow();

            assertEquals(bigRx, row.rxBytesDelta());
            assertEquals(bigTx, row.txBytesDelta());
        });
    }

    // -------------------------------------------------------------------------
    // 6. Fractional duration
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("6. Fractional durationSeconds is stored and retrieved accurately")
    void fractionalDurationStoredAccurately() {
        Path db = tempDir.resolve("frac.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult frac = new NetworkRateResult("wlp3s0", 100L, 50L, 10.0, 5.0, 1.337);
            long id = repo.insert(frac, FIXED_INSTANT);
            NetworkIntervalUsage row = repo.findById(id).orElseThrow();

            assertEquals(1.337, row.durationSeconds(), 1e-9);
        });
    }

    // -------------------------------------------------------------------------
    // 7. Timestamp millisecond precision
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("7. Sub-millisecond nanoseconds are truncated; millisecond precision is preserved")
    void timestampMillisecondPrecision() {
        Path db = tempDir.resolve("ts.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            // Instant with sub-millisecond nanoseconds
            Instant precise = Instant.ofEpochSecond(1_000_000L, 123_456_789L);
            long id = repo.insert(VALID_RESULT, precise);
            NetworkIntervalUsage row = repo.findById(id).orElseThrow();

            // Nanoseconds are truncated; result matches toEpochMilli() reconstruction
            Instant expected = Instant.ofEpochMilli(precise.toEpochMilli());
            assertEquals(expected, row.recordedAt());
            assertEquals(0, row.recordedAt().getNano() % 1_000_000,
                    "Reconstructed Instant must have zero sub-millisecond nanos");
        });
    }

    // -------------------------------------------------------------------------
    // 8. Equal timestamps create separate rows
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("8. Two inserts with identical timestamps produce two independent rows")
    void equalTimestampsCreateSeparateRows() {
        Path db = tempDir.resolve("dup_ts.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            long id1 = repo.insert(VALID_RESULT, FIXED_INSTANT);
            long id2 = repo.insert(VALID_RESULT, FIXED_INSTANT);

            assertNotEquals(id1, id2, "Identical timestamps must not prevent distinct rows");
            assertTrue(repo.findById(id1).isPresent());
            assertTrue(repo.findById(id2).isPresent());
        });
    }

    // -------------------------------------------------------------------------
    // 9. Missing positive ID returns empty
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("9. findById with a valid positive ID that has no matching row returns Optional.empty()")
    void findByIdForMissingPositiveIdReturnsEmpty() {
        Path db = tempDir.resolve("missing.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            Optional<NetworkIntervalUsage> result = repo.findById(999_999L);
            assertTrue(result.isEmpty());
        });
    }

    // -------------------------------------------------------------------------
    // 10 & 11. Non-positive IDs are rejected
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("10. findById(0) throws IllegalArgumentException")
    void findByIdZeroThrows() {
        Path db = tempDir.resolve("zero_id.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);
            assertThrows(IllegalArgumentException.class, () -> repo.findById(0L));
        });
    }

    @Test
    @DisplayName("11. findById with negative id throws IllegalArgumentException")
    void findByIdNegativeThrows() {
        Path db = tempDir.resolve("neg_id.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);
            assertThrows(IllegalArgumentException.class, () -> repo.findById(-1L));
            assertThrows(IllegalArgumentException.class, () -> repo.findById(Long.MIN_VALUE));
        });
    }

    // -------------------------------------------------------------------------
    // 12-22. Invalid inputs are rejected without inserting rows
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("12. insert with null result throws IllegalArgumentException and creates no row")
    void insertNullResultThrows() {
        Path db = tempDir.resolve("null_result.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(null, FIXED_INSTANT));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("13. insert with null recordedAt throws IllegalArgumentException and creates no row")
    void insertNullRecordedAtThrows() {
        Path db = tempDir.resolve("null_ts.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(VALID_RESULT, null));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("14. insert with any non-blank interface name succeeds (multi-adapter support)")
    void insertAnyNonBlankInterfaceSucceeds() {
        Path db = tempDir.resolve("any_iface.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);
            var jdbc = ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class);

            // eth0 is now valid — multi-adapter support
            NetworkRateResult eth = new NetworkRateResult("eth0", 100L, 50L, 10.0, 5.0, 1.0);
            long id = repo.insert(eth, FIXED_INSTANT);
            assertTrue(id > 0, "Generated key must be positive");
            assertRowCount(jdbc, 1);

            // Wi-Fi (Windows adapter name) is also valid
            NetworkRateResult wifi = new NetworkRateResult("Wi-Fi", 200L, 100L, 20.0, 10.0, 1.0);
            long id2 = repo.insert(wifi, FIXED_INSTANT);
            assertTrue(id2 > 0, "Generated key must be positive");
            assertRowCount(jdbc, 2);
        });
    }

    @Test
    @DisplayName("15. insert with null interface name throws IllegalArgumentException and creates no row")
    void insertNullInterfaceThrows() {
        Path db = tempDir.resolve("null_iface.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult nullIface = new NetworkRateResult(null, 100L, 50L, 10.0, 5.0, 1.0);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(nullIface, FIXED_INSTANT));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("16. insert with negative rxBytesDelta throws IllegalArgumentException and creates no row")
    void insertNegativeRxDeltaThrows() {
        Path db = tempDir.resolve("neg_rx.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult negRx = new NetworkRateResult("wlp3s0", -1L, 50L, 10.0, 5.0, 1.0);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(negRx, FIXED_INSTANT));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("17. insert with negative txBytesDelta throws IllegalArgumentException and creates no row")
    void insertNegativeTxDeltaThrows() {
        Path db = tempDir.resolve("neg_tx.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult negTx = new NetworkRateResult("wlp3s0", 100L, -1L, 10.0, 5.0, 1.0);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(negTx, FIXED_INSTANT));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("18. insert with zero durationSeconds throws IllegalArgumentException and creates no row")
    void insertZeroDurationThrows() {
        Path db = tempDir.resolve("zero_dur.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult zeroDur = new NetworkRateResult("wlp3s0", 100L, 50L, 10.0, 5.0, 0.0);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(zeroDur, FIXED_INSTANT));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("19. insert with negative durationSeconds throws IllegalArgumentException and creates no row")
    void insertNegativeDurationThrows() {
        Path db = tempDir.resolve("neg_dur.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult negDur = new NetworkRateResult("wlp3s0", 100L, 50L, -10.0, -5.0, -1.0);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(negDur, FIXED_INSTANT));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("20. insert with NaN durationSeconds throws IllegalArgumentException and creates no row")
    void insertNaNDurationThrows() {
        Path db = tempDir.resolve("nan_dur.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult nanDur = new NetworkRateResult("wlp3s0", 100L, 50L, 10.0, 5.0, Double.NaN);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(nanDur, FIXED_INSTANT));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("21. insert with positive infinity durationSeconds throws IllegalArgumentException and creates no row")
    void insertPositiveInfinityDurationThrows() {
        Path db = tempDir.resolve("inf_dur.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            NetworkRateResult infDur = new NetworkRateResult("wlp3s0", 100L, 50L,
                    10.0, 5.0, Double.POSITIVE_INFINITY);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(infDur, FIXED_INSTANT));

            NetworkRateResult negInfDur = new NetworkRateResult("wlp3s0", 100L, 50L,
                    10.0, 5.0, Double.NEGATIVE_INFINITY);
            assertThrows(IllegalArgumentException.class, () -> repo.insert(negInfDur, FIXED_INSTANT));

            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    @Test
    @DisplayName("22. insert with Instant.MAX (epoch-ms overflow) throws IllegalArgumentException and creates no row")
    void insertTimestampOverflowThrows() {
        Path db = tempDir.resolve("ts_overflow.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            // Instant.MAX is year 1,000,000,000 — toEpochMilli() overflows long
            assertThrows(IllegalArgumentException.class, () -> repo.insert(VALID_RESULT, Instant.MAX));
            assertRowCount(ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class), 0);
        });
    }

    // -------------------------------------------------------------------------
    // 23. Multiple invalid inputs leave table empty
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("23. Various invalid inputs create no rows in the table")
    void invalidInputsProduceNoRows() {
        Path db = tempDir.resolve("no_rows.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);
            var jdbc = ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class);

            assertThrows(IllegalArgumentException.class, () -> repo.insert(null, FIXED_INSTANT));
            assertThrows(IllegalArgumentException.class, () -> repo.insert(VALID_RESULT, null));
            assertThrows(IllegalArgumentException.class, () -> repo.insert(
                    new NetworkRateResult("eth0", 1L, 1L, 1.0, 1.0, 1.0), FIXED_INSTANT));
            assertThrows(IllegalArgumentException.class, () -> repo.insert(
                    new NetworkRateResult("wlp3s0", -1L, 1L, 1.0, 1.0, 1.0), FIXED_INSTANT));
            assertThrows(IllegalArgumentException.class, () -> repo.insert(
                    new NetworkRateResult("wlp3s0", 1L, 1L, 1.0, 1.0, Double.NaN), FIXED_INSTANT));

            assertRowCount(jdbc, 0);
        });
    }

    // -------------------------------------------------------------------------
    // 24. Database failure propagates as DataAccessException
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("24. Schema CHECK violation propagates as DataAccessException, not Optional.empty()")
    void databaseCheckViolationPropagatesAsDataAccessException() {
        Path db = tempDir.resolve("check_violation.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var jdbc = ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class);

            // Bypass repository validation and attempt a direct write that violates the schema CHECK
            // (negative rx_bytes_delta). This verifies the DataAccessException propagation path
            // is not silently swallowed anywhere in the stack.
            assertThrows(DataAccessException.class, () -> jdbc.update(
                    "INSERT INTO network_interval_usage " +
                    "(interface_name, rx_bytes_delta, tx_bytes_delta, duration_seconds, recorded_at_epoch_ms) " +
                    "VALUES (?, ?, ?, ?, ?)",
                    "wlp3s0", -1L, 0L, 1.0, FIXED_INSTANT.toEpochMilli()
            ));

            // The table must still be empty — the violation did not partially commit
            assertRowCount(jdbc, 0);
        });
    }

    // -------------------------------------------------------------------------
    // 25. Rows survive closing and reopening the database
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("25. Inserted rows are readable through a fresh context after pool closure")
    void rowsSurviveFreshContext() {
        Path db = tempDir.resolve("reopen.db");

        final long[] capturedId = new long[1];

        // First context: insert a row
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);
            capturedId[0] = repo.insert(VALID_RESULT, FIXED_INSTANT);
        });

        // Verify the file exists before opening the second context
        assertTrue(Files.exists(db), "Database file must exist after first context closes");

        // Second context: reopen same database and verify the row is still there
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            Optional<NetworkIntervalUsage> found = repo.findById(capturedId[0]);
            assertTrue(found.isPresent(), "Row must survive pool closure and context reopen");

            NetworkIntervalUsage row = found.get();
            assertEquals("wlp3s0", row.interfaceName());
            assertEquals(1000L, row.rxBytesDelta());
            assertEquals(500L, row.txBytesDelta());
            assertEquals(10.0, row.durationSeconds(), 1e-9);
            assertEquals(FIXED_INSTANT, row.recordedAt());
        });
    }

    // -------------------------------------------------------------------------
    // 26. findRecent on empty table returns empty list
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("26. findRecent on empty table returns empty list")
    void findRecentOnEmptyTableReturnsEmptyList() {
        Path db = tempDir.resolve("recent_empty.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            List<NetworkIntervalUsage> results = repo.findRecent(10);
            assertNotNull(results);
            assertTrue(results.isEmpty());
        });
    }

    // -------------------------------------------------------------------------
    // 27. findRecent maps all fields accurately
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("27. findRecent correctly maps all six NetworkIntervalUsage fields")
    void findRecentMapsAllFieldsAccurately() {
        Path db = tempDir.resolve("recent_mapping.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            long insertedId = repo.insert(VALID_RESULT, FIXED_INSTANT);

            List<NetworkIntervalUsage> results = repo.findRecent(10);
            assertEquals(1, results.size());

            NetworkIntervalUsage row = results.get(0);
            assertEquals(insertedId, row.id());
            assertEquals("wlp3s0", row.interfaceName());
            assertEquals(1000L, row.rxBytesDelta());
            assertEquals(500L, row.txBytesDelta());
            assertEquals(10.0, row.durationSeconds(), 1e-9);
            assertEquals(FIXED_INSTANT, row.recordedAt());
        });
    }

    // -------------------------------------------------------------------------
    // 28. findRecent orders newest first across different timestamps
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("28. findRecent orders records newest first across different timestamps")
    void findRecentOrdersNewestFirstAcrossDifferentTimestamps() {
        Path db = tempDir.resolve("recent_ordering.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            Instant t1 = FIXED_INSTANT;
            Instant t2 = FIXED_INSTANT.plusSeconds(1);
            Instant t3 = FIXED_INSTANT.plusSeconds(2);

            repo.insert(new NetworkRateResult("wlp3s0", 100L, 10L, 100.0, 10.0, 1.0), t1);
            repo.insert(new NetworkRateResult("wlp3s0", 200L, 20L, 200.0, 20.0, 1.0), t2);
            repo.insert(new NetworkRateResult("wlp3s0", 300L, 30L, 300.0, 30.0, 1.0), t3);

            List<NetworkIntervalUsage> results = repo.findRecent(10);
            assertEquals(3, results.size());

            // Order must be t3, t2, t1 (newest first)
            assertEquals(t3, results.get(0).recordedAt());
            assertEquals(300L, results.get(0).rxBytesDelta());

            assertEquals(t2, results.get(1).recordedAt());
            assertEquals(200L, results.get(1).rxBytesDelta());

            assertEquals(t1, results.get(2).recordedAt());
            assertEquals(100L, results.get(2).rxBytesDelta());
        });
    }

    // -------------------------------------------------------------------------
    // 29. findRecent resolves equal timestamps deterministically by descending ID
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("29. findRecent resolves equal timestamps deterministically by descending ID")
    void findRecentResolvesEqualTimestampsByDescendingId() {
        Path db = tempDir.resolve("recent_tiebreak.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            long id1 = repo.insert(new NetworkRateResult("wlp3s0", 100L, 10L, 100.0, 10.0, 1.0), FIXED_INSTANT);
            long id2 = repo.insert(new NetworkRateResult("wlp3s0", 200L, 20L, 200.0, 20.0, 1.0), FIXED_INSTANT);

            List<NetworkIntervalUsage> results = repo.findRecent(10);
            assertEquals(2, results.size());

            // Newer inserted row (id2) must appear before older row (id1)
            assertTrue(id2 > id1);
            assertEquals(id2, results.get(0).id());
            assertEquals(200L, results.get(0).rxBytesDelta());

            assertEquals(id1, results.get(1).id());
            assertEquals(100L, results.get(1).rxBytesDelta());
        });
    }

    // -------------------------------------------------------------------------
    // 30. findRecent enforces limit smaller than row count
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("30. findRecent enforces limit smaller than row count and returns newest records")
    void findRecentEnforcesLimitSmallerThanRowCount() {
        Path db = tempDir.resolve("recent_limit.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            Instant base = FIXED_INSTANT;
            for (int i = 1; i <= 5; i++) {
                repo.insert(new NetworkRateResult("wlp3s0", i * 100L, 10L, 10.0, 10.0, 1.0),
                        base.plusSeconds(i));
            }

            // Request top 2
            List<NetworkIntervalUsage> results = repo.findRecent(2);
            assertEquals(2, results.size());

            // Must be rows 5 and 4 (newest)
            assertEquals(base.plusSeconds(5), results.get(0).recordedAt());
            assertEquals(500L, results.get(0).rxBytesDelta());

            assertEquals(base.plusSeconds(4), results.get(1).recordedAt());
            assertEquals(400L, results.get(1).rxBytesDelta());
        });
    }

    // -------------------------------------------------------------------------
    // 31. findRecent with limit larger than row count returns all rows
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("31. findRecent with limit larger than row count returns all available rows")
    void findRecentWithLimitLargerThanRowCountReturnsAllRows() {
        Path db = tempDir.resolve("recent_limit_large.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            repo.insert(new NetworkRateResult("wlp3s0", 100L, 10L, 10.0, 10.0, 1.0), FIXED_INSTANT.plusSeconds(1));
            repo.insert(new NetworkRateResult("wlp3s0", 200L, 20L, 20.0, 20.0, 1.0), FIXED_INSTANT.plusSeconds(2));
            repo.insert(new NetworkRateResult("wlp3s0", 300L, 30L, 30.0, 30.0, 1.0), FIXED_INSTANT.plusSeconds(3));

            List<NetworkIntervalUsage> results = repo.findRecent(100);
            assertEquals(3, results.size());
        });
    }

    // -------------------------------------------------------------------------
    // 32. findRecent rejects zero and negative limits
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("32. findRecent rejects zero and negative limits with IllegalArgumentException")
    void findRecentRejectsZeroAndNegativeLimits() {
        Path db = tempDir.resolve("recent_invalid_limit.db");
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            assertThrows(IllegalArgumentException.class, () -> repo.findRecent(0));
            assertThrows(IllegalArgumentException.class, () -> repo.findRecent(-1));
            assertThrows(IllegalArgumentException.class, () -> repo.findRecent(-100));
            assertThrows(IllegalArgumentException.class, () -> repo.findRecent(Integer.MIN_VALUE));
        });
    }

    // -------------------------------------------------------------------------
    // 33. sumUsageBetween aggregates all records in half-open period and survives restart
    // -------------------------------------------------------------------------

    @Test
    @DisplayName("33. sumUsageBetween returns zeros when empty")
    void sumUsageBetweenReturnsZerosWhenEmpty() {
        Path db = tempDir.resolve("summary_empty.db");
        Instant start = Instant.parse("2026-11-29T00:00:00Z");
        Instant end = Instant.parse("2026-11-30T00:00:00Z");

        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            PeriodUsageTotals totals = repo.sumUsageBetween(start, end);
            assertEquals(0L, totals.rxBytes());
            assertEquals(0L, totals.txBytes());
            assertEquals(0L, totals.totalBytes());
            assertEquals(0L, totals.intervalCount());
            assertEquals(start, totals.periodStart());
            assertEquals(end, totals.periodEnd());
        });
    }

    @Test
    @DisplayName("34. sumUsageBetween aggregates all rows in [start, end) independent of recent limit and survives restart")
    void sumUsageBetweenAggregatesAndSurvivesRestart() {
        Path db = tempDir.resolve("summary_restart.db");
        Instant start = Instant.parse("2026-11-29T00:00:00Z");
        Instant end = Instant.parse("2026-11-30T00:00:00Z");

        // First context (simulating initial run)
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            // Before start (excluded)
            repo.insert(new NetworkRateResult("wlp3s0", 999L, 999L, 99.9, 99.9, 10.0), start.minusMillis(1));
            // Exactly at start (included)
            repo.insert(new NetworkRateResult("wlp3s0", 1000L, 250L, 100.0, 25.0, 10.0), start);
            // Inside period
            repo.insert(new NetworkRateResult("wlp3s0", 2000L, 500L, 200.0, 50.0, 10.0), start.plusSeconds(3600));
            // Exactly at end (excluded)
            repo.insert(new NetworkRateResult("wlp3s0", 888L, 888L, 88.8, 88.8, 10.0), end);
        });

        // Second context (simulating restart against same SQLite file)
        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            PeriodUsageTotals totals = repo.sumUsageBetween(start, end);
            assertEquals(3000L, totals.rxBytes());
            assertEquals(750L, totals.txBytes());
            assertEquals(3750L, totals.totalBytes());
            assertEquals(2L, totals.intervalCount());

            // Also verify recent history survived restart
            assertEquals(4, repo.findRecent(10).size());
        });
    }

    @Test
    @DisplayName("35. sumUsageBetween validates period bounds")
    void sumUsageBetweenValidatesBounds() {
        Path db = tempDir.resolve("summary_invalid.db");
        Instant t1 = Instant.parse("2026-11-29T00:00:00Z");

        contextRunner(db).run(ctx -> {
            assertThat(ctx).hasNotFailed();
            var repo = ctx.getBean(NetworkIntervalUsageRepository.class);

            assertThrows(IllegalArgumentException.class, () -> repo.sumUsageBetween(null, t1));
            assertThrows(IllegalArgumentException.class, () -> repo.sumUsageBetween(t1, null));
            assertThrows(IllegalArgumentException.class, () -> repo.sumUsageBetween(t1, t1));
            assertThrows(IllegalArgumentException.class, () -> repo.sumUsageBetween(t1.plusSeconds(1), t1));
        });
    }

    // -------------------------------------------------------------------------
    // Helper
    // -------------------------------------------------------------------------

    private void assertRowCount(org.springframework.jdbc.core.JdbcTemplate jdbc, int expected) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM network_interval_usage", Integer.class);
        assertEquals(expected, count, "Unexpected row count in network_interval_usage");
    }
}
