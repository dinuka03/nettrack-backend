package com.nettrack.backend.model;

import java.util.List;

/**
 * Aggregated usage totals for a single connection name over a period, including per-app breakdown.
 *
 * @param connectionName name of the connection (e.g. Wi-Fi SSID, Ethernet) or null for unattributed legacy records
 * @param rxBytes        total received bytes
 * @param txBytes        total transmitted bytes
 * @param totalBytes     combined received and transmitted bytes
 * @param intervalCount  number of intervals recorded for this connection
 * @param isConnected    true if this connection is currently active
 * @param apps           list of apps that used data on this connection, sorted descending by total usage
 */
public record ConnectionUsage(
        String connectionName,
        long rxBytes,
        long txBytes,
        long totalBytes,
        long intervalCount,
        boolean isConnected,
        List<AppUsage> apps
) {
    public ConnectionUsage(String connectionName, long rxBytes, long txBytes, long totalBytes, long intervalCount, boolean isConnected) {
        this(connectionName, rxBytes, txBytes, totalBytes, intervalCount, isConnected, List.of());
    }
}
