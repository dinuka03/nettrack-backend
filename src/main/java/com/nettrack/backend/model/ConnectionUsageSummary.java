package com.nettrack.backend.model;

import java.util.List;

/**
 * Data usage breakdown by connection for Today and This Month.
 *
 * @param currentConnection the active network connection name (e.g. SSID or Ethernet)
 * @param today             connection usage breakdown for Today
 * @param thisMonth         connection usage breakdown for This Month
 */
public record ConnectionUsageSummary(
        String currentConnection,
        List<ConnectionUsage> today,
        List<ConnectionUsage> thisMonth
) {
}
