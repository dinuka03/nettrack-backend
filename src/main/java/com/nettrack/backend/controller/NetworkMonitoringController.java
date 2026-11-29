package com.nettrack.backend.controller;

import com.nettrack.backend.model.AppUsage;
import com.nettrack.backend.model.ConnectionUsage;
import com.nettrack.backend.model.ConnectionUsageSummary;
import com.nettrack.backend.model.NetworkIntervalUsage;
import com.nettrack.backend.model.NetworkMonitoringState;
import com.nettrack.backend.model.NetworkUsageSummary;
import com.nettrack.backend.model.PeriodUsageTotals;
import com.nettrack.backend.repository.NetworkIntervalUsageRepository;
import com.nettrack.backend.service.NetworkAppUsageService;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Read-only HTTP REST controller exposing the latest in-memory network monitoring state snapshot,
 * persisted interval usage history, and per-connection usage with per-app breakdowns.
 */
@RestController
@RequestMapping("/api/network")
public class NetworkMonitoringController {

    public static final int DEFAULT_HISTORY_LIMIT = 100;
    public static final int MIN_HISTORY_LIMIT = 1;
    public static final int MAX_HISTORY_LIMIT = 1000;

    private final NetworkMonitoringStateHolder stateHolder;
    private final NetworkIntervalUsageRepository repository;
    private final NetworkAppUsageService appUsageService;
    private final Clock clock;
    private final ZoneId reportingZone;

    @Autowired
    public NetworkMonitoringController(
            NetworkMonitoringStateHolder stateHolder,
            NetworkIntervalUsageRepository repository,
            @Autowired(required = false) NetworkAppUsageService appUsageService,
            @Value("${nettrack.reporting.timezone:}") String reportingTimezone) {
        this(stateHolder, repository, appUsageService, Clock.systemUTC(), resolveZoneId(reportingTimezone));
    }

    public NetworkMonitoringController(NetworkMonitoringStateHolder stateHolder,
                                       NetworkIntervalUsageRepository repository) {
        this(stateHolder, repository, null, Clock.systemUTC(), ZoneId.systemDefault());
    }

    public NetworkMonitoringController(NetworkMonitoringStateHolder stateHolder,
                                       NetworkIntervalUsageRepository repository,
                                       Clock clock,
                                       ZoneId reportingZone) {
        this(stateHolder, repository, null, clock, reportingZone);
    }

    public NetworkMonitoringController(NetworkMonitoringStateHolder stateHolder,
                                       NetworkIntervalUsageRepository repository,
                                       NetworkAppUsageService appUsageService,
                                       Clock clock,
                                       ZoneId reportingZone) {
        this.stateHolder = Objects.requireNonNull(stateHolder, "NetworkMonitoringStateHolder must not be null");
        this.repository = Objects.requireNonNull(repository, "NetworkIntervalUsageRepository must not be null");
        this.appUsageService = appUsageService;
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
     */
    @GetMapping(path = "/current", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<NetworkMonitoringState> getCurrentState() {
        NetworkMonitoringState state = stateHolder.getCurrentState();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(state);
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

    /**
     * Returns aggregated usage grouped by connection (Wi-Fi SSID, Ethernet) for Today and This Month,
     * including per-app breakdown for each connection.
     */
    @GetMapping(path = "/connections", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ConnectionUsageSummary> getConnectionUsage() {
        LocalDate currentDate = LocalDate.now(clock.withZone(reportingZone));

        Instant todayStart = currentDate.atStartOfDay(reportingZone).toInstant();
        Instant todayEnd = currentDate.plusDays(1).atStartOfDay(reportingZone).toInstant();

        LocalDate firstOfMonth = currentDate.withDayOfMonth(1);
        Instant monthStart = firstOfMonth.atStartOfDay(reportingZone).toInstant();
        Instant monthEnd = firstOfMonth.plusMonths(1).atStartOfDay(reportingZone).toInstant();

        // Resolve current connection from stateHolder or system
        String activeConnection = null;
        var currentState = stateHolder.getCurrentState();
        if (currentState != null && currentState.rateResult() != null && currentState.rateResult().connectionName() != null) {
            activeConnection = currentState.rateResult().connectionName();
        } else {
            String iface = (currentState != null && currentState.rateResult() != null)
                    ? currentState.rateResult().interfaceName() : null;
            activeConnection = com.nettrack.backend.service.NetworkConnectionResolver.resolveCurrentConnectionName(iface);
        }

        List<ConnectionUsage> todayList =
                repository.sumUsageByConnectionBetween(todayStart, todayEnd, activeConnection);
        List<ConnectionUsage> monthList =
                repository.sumUsageByConnectionBetween(monthStart, monthEnd, activeConnection);

        String todayKey = currentDate.toString();
        String monthKey = currentDate.getYear() + "-" + String.format("%02d", currentDate.getMonthValue());

        List<ConnectionUsage> todayWithApps = populateApps(todayList, "TODAY", todayKey, todayStart, todayEnd);
        List<ConnectionUsage> monthWithApps = populateApps(monthList, "THIS_MONTH", monthKey, monthStart, monthEnd);

        // Ensure active connection is at the top of the list if present, or added with 0s if brand new
        todayWithApps = sortWithActiveFirst(todayWithApps, activeConnection);
        monthWithApps = sortWithActiveFirst(monthWithApps, activeConnection);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new ConnectionUsageSummary(activeConnection, todayWithApps, monthWithApps));
    }

    private List<ConnectionUsage> populateApps(
            List<ConnectionUsage> list,
            String periodType,
            String periodKey,
            Instant start,
            Instant end) {
        List<ConnectionUsage> result = new ArrayList<>(list.size());
        for (var item : list) {
            List<AppUsage> apps = List.of();
            if (appUsageService != null && item.connectionName() != null) {
                apps = appUsageService.getAppBreakdownForConnection(
                        item.connectionName(),
                        periodType,
                        periodKey,
                        start,
                        end,
                        item.totalBytes(),
                        item.rxBytes(),
                        item.txBytes()
                );
            }
            result.add(new ConnectionUsage(
                    item.connectionName(),
                    item.rxBytes(),
                    item.txBytes(),
                    item.totalBytes(),
                    item.intervalCount(),
                    item.isConnected(),
                    apps
            ));
        }
        return result;
    }

    private List<ConnectionUsage> sortWithActiveFirst(
            List<ConnectionUsage> list, String activeConnection) {
        if (activeConnection == null || activeConnection.isBlank()) {
            return list;
        }

        List<ConnectionUsage> result = new ArrayList<>();
        ConnectionUsage activeItem = null;

        for (var item : list) {
            if (activeConnection.equalsIgnoreCase(item.connectionName())) {
                activeItem = new ConnectionUsage(
                        item.connectionName(), item.rxBytes(), item.txBytes(), item.totalBytes(), item.intervalCount(), true, item.apps()
                );
            } else {
                result.add(item);
            }
        }

        if (activeItem == null) {
            activeItem = new ConnectionUsage(activeConnection, 0, 0, 0, 0, true, List.of());
        }

        result.add(0, activeItem);
        return result;
    }
}
