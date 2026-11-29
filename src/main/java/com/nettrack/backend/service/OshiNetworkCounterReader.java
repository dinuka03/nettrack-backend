package com.nettrack.backend.service;

import com.nettrack.backend.model.NetworkInterfaceStats;
import oshi.SystemInfo;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Windows/OSHI implementation of {@link NetworkCounterReader}.
 *
 * <p>Auto-selects the single active physical adapter (operational, non-loopback,
 * non-virtual). When multiple active adapters exist, the adapter whose display
 * name or name matches {@code preferredName} (case-insensitive) is selected.
 * Callers should configure {@code preferredName} from
 * {@code nettrack.monitoring.interface} when multiple adapters are present.
 */
public class OshiNetworkCounterReader implements NetworkCounterReader {

    private final String preferredName;

    /**
     * @param preferredName adapter name to prefer when multiple active adapters exist;
     *                      {@code null} or blank means auto-select the single active adapter.
     */
    public OshiNetworkCounterReader(String preferredName) {
        this.preferredName = (preferredName == null) ? "" : preferredName.trim();
    }

    @Override
    public NetworkInterfaceStats readStats() throws IOException {
        SystemInfo si = new SystemInfo();
        HardwareAbstractionLayer hal = si.getHardware();
        List<NetworkIF> all = hal.getNetworkIFs(false);

        List<NetworkIF> active = new ArrayList<>();
        for (NetworkIF nif : all) {
            if (isPhysicalAndActive(nif)) {
                active.add(nif);
            }
        }

        if (active.isEmpty()) {
            throw new IllegalStateException(
                    "No active physical network adapter found. " +
                    "Set nettrack.monitoring.interface to an adapter name visible in ipconfig.");
        }

        NetworkIF chosen;
        if (active.size() == 1) {
            chosen = active.get(0);
        } else if (!preferredName.isEmpty()) {
            chosen = active.stream()
                    .filter(nif -> preferredName.equalsIgnoreCase(nif.getName())
                            || preferredName.equalsIgnoreCase(nif.getDisplayName()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "Configured adapter '" + preferredName + "' not found among active physical adapters: "
                                    + describeAdapters(active) + ". "
                                    + "Update nettrack.monitoring.interface in application.properties."));
        } else {
            // Multiple adapters, no preference configured — pick the one with the most traffic
            chosen = active.stream()
                    .max((a, b) -> Long.compare(a.getBytesRecv() + a.getBytesSent(),
                                                b.getBytesRecv() + b.getBytesSent()))
                    .orElse(active.get(0));
        }

        // Refresh stats to get current counters
        chosen.updateAttributes();

        long rxBytes = chosen.getBytesRecv();
        long txBytes = chosen.getBytesSent();
        String adapterName = chosen.getName();

        return new NetworkInterfaceStats(adapterName, rxBytes, txBytes);
    }

    private static boolean isPhysicalAndActive(NetworkIF nif) {
        // Skip loopback
        if (nif.getName().startsWith("lo") || nif.getDisplayName().toLowerCase().contains("loopback")) {
            return false;
        }
        // Skip common virtual/tunnel adapters
        String displayLower = nif.getDisplayName().toLowerCase();
        if (displayLower.contains("virtual") || displayLower.contains("vmware")
                || displayLower.contains("virtualbox") || displayLower.contains("hyper-v")
                || displayLower.contains("tunnel") || displayLower.contains("teredo")
                || displayLower.contains("isatap") || displayLower.contains("6to4")) {
            return false;
        }
        // Must have at least one IPv4 or IPv6 address
        return nif.getIPv4addr().length > 0 || nif.getIPv6addr().length > 0;
    }

    private static String describeAdapters(List<NetworkIF> adapters) {
        StringBuilder sb = new StringBuilder();
        for (NetworkIF nif : adapters) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(nif.getName()).append(" (").append(nif.getDisplayName()).append(")");
        }
        return sb.toString();
    }
}
