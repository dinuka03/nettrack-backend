package com.nettrack.backend.model;

import java.time.Instant;

/**
 * Aggregated network usage totals for a half-open reporting period [periodStart, periodEnd).
 */
public record PeriodUsageTotals(
        long rxBytes,
        long txBytes,
        long totalBytes,
        long intervalCount,
        Instant periodStart,
        Instant periodEnd
) {
}
