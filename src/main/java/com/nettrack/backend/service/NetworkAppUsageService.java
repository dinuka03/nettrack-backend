package com.nettrack.backend.service;

import com.nettrack.backend.model.AppUsage;
import com.nettrack.backend.repository.NetworkAppUsageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Service to orchestrate real Windows app byte attribution measurements, local SQLite persistence,
 * and calculation of unattributed traffic remainder for each connection.
 */
@Service
public class NetworkAppUsageService {

    private static final Logger log = LoggerFactory.getLogger(NetworkAppUsageService.class);

    private final WindowsAppAttributionReader attributionReader;
    private final NetworkAppUsageRepository appUsageRepository;
    private final java.util.concurrent.ConcurrentHashMap<String, Long> lastRefreshTimes = new java.util.concurrent.ConcurrentHashMap<>();
    private final Object queryLock = new Object();

    public NetworkAppUsageService(
            WindowsAppAttributionReader attributionReader,
            NetworkAppUsageRepository appUsageRepository) {
        this.attributionReader = Objects.requireNonNull(attributionReader, "attributionReader must not be null");
        this.appUsageRepository = Objects.requireNonNull(appUsageRepository, "appUsageRepository must not be null");
    }

    /**
     * Retrieves the per-app breakdown for a specific connection and time period.
     * Uses real Windows connection-profile attribution when available, persists results locally in SQLite,
     * and accounts for any unattributed remainder against the aggregate connection total.
     *
     * @param connectionName       connection profile name
     * @param periodType           "TODAY" or "THIS_MONTH"
     * @param periodKey            formatted date key (e.g. "2026-11-29" or "2026-11")
     * @param startInclusive       start of period
     * @param endExclusive         end of period
     * @param totalConnectionBytes aggregate measured total for this connection
     * @param rxConnectionBytes    aggregate received bytes
     * @param txConnectionBytes    aggregate transmitted bytes
     * @return sorted list of {@link AppUsage} records
     */
    public List<AppUsage> getAppBreakdownForConnection(
            String connectionName,
            String periodType,
            String periodKey,
            Instant startInclusive,
            Instant endExclusive,
            long totalConnectionBytes,
            long rxConnectionBytes,
            long txConnectionBytes) {

        if (connectionName == null || connectionName.isBlank()) {
            return List.of();
        }

        List<AppUsage> apps = null;

        // Fetch existing from SQLite first for fast response
        List<AppUsage> cached = appUsageRepository.findByConnectionAndPeriod(connectionName, periodType, periodKey);

        String refreshKey = connectionName + "#" + periodType;
        long now = System.currentTimeMillis();
        long lastRefresh = lastRefreshTimes.getOrDefault(refreshKey, 0L);
        boolean shouldRefresh = (now - lastRefresh) >= 15_000L;

        if (attributionReader.isWindows() && shouldRefresh) {
            lastRefreshTimes.put(refreshKey, now);
            try {
                synchronized (queryLock) {
                    apps = attributionReader.readAppUsages(connectionName, startInclusive, endExclusive);
                    if (apps != null && !apps.isEmpty()) {
                        appUsageRepository.saveAll(connectionName, periodType, periodKey, apps, now);
                    }
                }
            } catch (Exception e) {
                log.warn("Error reading live Windows attribution for {}: {}", connectionName, e.getMessage());
            }
        }

        // If live reading didn't produce or wasn't due, use cached
        if (apps == null || apps.isEmpty()) {
            apps = cached != null && !cached.isEmpty() ? cached : appUsageRepository.findByConnectionAndPeriod(connectionName, periodType, periodKey);
        }

        if (apps == null || apps.isEmpty()) {
            return List.of();
        }

        List<AppUsage> result = new ArrayList<>(apps);

        // Calculate sum of attributed traffic
        long attributedRx = 0;
        long attributedTx = 0;
        for (AppUsage a : result) {
            attributedRx += a.rxBytes();
            attributedTx += a.txBytes();
        }
        long attributedTotal = attributedRx + attributedTx;

        // If total connection usage exceeds attributed sum, clearly display unattributed remainder
        if (totalConnectionBytes > attributedTotal && (totalConnectionBytes - attributedTotal > 1024)) {
            long unattrTotal = totalConnectionBytes - attributedTotal;
            long unattrRx = Math.max(0, rxConnectionBytes - attributedRx);
            long unattrTx = Math.max(0, txConnectionBytes - attributedTx);

            result.add(new AppUsage(
                    "Unattributed Traffic",
                    "Other",
                    unattrRx,
                    unattrTx,
                    unattrTotal
            ));
        }

        result.sort(Comparator.comparingLong(AppUsage::totalBytes).reversed());
        return result;
    }
}
