package com.nettrack.backend.controller;

import com.nettrack.backend.model.NetworkIntervalUsage;
import com.nettrack.backend.model.NetworkMonitoringState;
import com.nettrack.backend.model.NetworkUsageSummary;
import com.nettrack.backend.model.PeriodUsageTotals;
import com.nettrack.backend.repository.NetworkIntervalUsageRepository;
import com.nettrack.backend.service.NetworkMonitoringStateHolder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * Read-only HTTP REST controller exposing the latest in-memory network monitoring state snapshot
 * and persisted usage history.
 */
@RestController
@RequestMapping("/api/network")
public class NetworkMonitoringController {

    public static final int DEFAULT_HISTORY_LIMIT = 100;
    public static final int MIN_HISTORY_LIMIT = 1;
    public static final int MAX_HISTORY_LIMIT = 1000;

    private final NetworkMonitoringStateHolder stateHolder;
    private final NetworkIntervalUsageRepository repository;
    private final Clock clock;
    private final ZoneId reportingZone;

    @Autowired
    public NetworkMonitoringController(
            NetworkMonitoringStateHolder stateHolder,
            NetworkIntervalUsageRepository repository,
            @Value("${nettrack.reporting.timezone:}") String reportingTimezone) {
        this(stateHolder, repository, Clock.systemUTC(), resolveZoneId(reportingTimezone));
    }

    public NetworkMonitoringController(NetworkMonitoringStateHolder stateHolder,
                                       NetworkIntervalUsageRepository repository) {
        this(stateHolder, repository, Clock.systemUTC(), ZoneId.systemDefault());
    }

    NetworkMonitoringController(NetworkMonitoringStateHolder stateHolder,
                                NetworkIntervalUsageRepository repository,
                                Clock clock,
                                ZoneId reportingZone) {
        this.stateHolder = Objects.requireNonNull(stateHolder, "NetworkMonitoringStateHolder must not be null");
        this.repository = Objects.requireNonNull(repository, "NetworkIntervalUsageRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");
        this.reportingZone = Objects.requireNonNull(reportingZone, "ZoneId must not be null");
    }

    private static ZoneId resolveZoneId(String rawZone) {
        if (rawZone == null || rawZone.trim().isEmpty()) {
            return ZoneId.systemDefault();
        }
        return ZoneId.of(rawZone.trim());
    }

    /**
     * Returns the latest stored network monitoring state snapshot.
     *
     * @return HTTP 200 with Cache-Control: no-store and the immutable NetworkMonitoringState
     */
    @GetMapping(path = "/current", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<NetworkMonitoringState> getCurrentState() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(stateHolder.getCurrentState());
    }

    /**
     * Returns recent network interval usage records ordered newest first.
     *
     * @param limit maximum number of records to return (1 to 1000, default 100)
     * @return HTTP 200 with Cache-Control: no-store and list of records, or HTTP 400 if limit is out of bounds
     */
    @GetMapping(path = "/history", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<NetworkIntervalUsage>> getHistory(
            @RequestParam(name = "limit", defaultValue = "100") int limit) {
        if (limit < MIN_HISTORY_LIMIT || limit > MAX_HISTORY_LIMIT) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(repository.findRecent(limit));
    }

    /**
     * Returns aggregated Today and This Month network usage totals in the configured reporting timezone,
     * computed across all persisted SQLite records in each reporting period.
     *
     * @return HTTP 200 with Cache-Control: no-store and NetworkUsageSummary
     */
    @GetMapping(path = "/summary", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<NetworkUsageSummary> getUsageSummary() {
        LocalDate currentDate = LocalDate.now(clock.withZone(reportingZone));

        Instant todayStart = currentDate.atStartOfDay(reportingZone).toInstant();
        Instant todayEnd = currentDate.plusDays(1).atStartOfDay(reportingZone).toInstant();

        LocalDate firstOfMonth = currentDate.withDayOfMonth(1);
        Instant monthStart = firstOfMonth.atStartOfDay(reportingZone).toInstant();
        Instant monthEnd = firstOfMonth.plusMonths(1).atStartOfDay(reportingZone).toInstant();

        PeriodUsageTotals todayTotals = repository.sumUsageBetween(todayStart, todayEnd);
        PeriodUsageTotals monthTotals = repository.sumUsageBetween(monthStart, monthEnd);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new NetworkUsageSummary(reportingZone.getId(), todayTotals, monthTotals));
    }
}
