package com.nettrack.backend.service;

import com.nettrack.backend.model.NetworkInterfaceStats;

import java.io.IOException;

/**
 * Abstraction for reading cumulative received/transmitted byte counters
 * from the active host network adapter.
 */
public interface NetworkCounterReader {

    /**
     * Reads current byte counters for the monitored network interface.
     *
     * @return immutable snapshot with adapter name and cumulative rx/tx bytes
     * @throws IOException              if underlying OS counter source cannot be read
     * @throws IllegalStateException    if no suitable active interface is available
     * @throws IllegalArgumentException if counter data is malformed or invalid
     */
    NetworkInterfaceStats readStats() throws IOException;
}
