package com.nettrack.backend.model;

/**
 * Aggregated network data usage for a single application on a specific network connection.
 *
 * @param appName    friendly application name (e.g. "Brave Browser", "Microsoft Edge")
 * @param category   application category ("Browsers", "Messaging", "Games", "System", "Other")
 * @param rxBytes    total received bytes
 * @param txBytes    total transmitted bytes
 * @param totalBytes combined received and transmitted bytes
 */
public record AppUsage(
        String appName,
        String category,
        long rxBytes,
        long txBytes,
        long totalBytes
) {
}
