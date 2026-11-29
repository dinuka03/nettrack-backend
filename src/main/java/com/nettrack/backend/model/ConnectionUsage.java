package com.nettrack.backend.model;

/**
 * Aggregated usage totals for a single connection name over a period.
 *
 * @param connectionName name of the connection (e.g. Wi-Fi SSID, Ethernet) or null for unattributed legacy records
 * @param rxBytes        total received bytes
 * @param txBytes        total transmitted bytes
 * @param totalBytes     combined received and transmitted bytes
 * @param intervalCount  number of intervals recorded for this connection
 * @param isConnected    true if this connection is currently active
 */
public record ConnectionUsage(
        String connectionName,
        long rxBytes,
        long txBytes,
        long totalBytes,
        long intervalCount,
        boolean isConnected
) {
}
