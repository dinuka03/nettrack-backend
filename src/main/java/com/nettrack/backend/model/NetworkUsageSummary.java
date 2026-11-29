package com.nettrack.backend.model;

/**
 * Aggregated network usage summary for the current day and current month in the reporting timezone.
 */
public record NetworkUsageSummary(
        String timezone,
        PeriodUsageTotals today,
        PeriodUsageTotals thisMonth
) {
}
