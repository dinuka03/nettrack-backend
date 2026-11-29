package com.nettrack.backend.service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utility for resolving the active network connection identity (Wi-Fi SSID or Ethernet name).
 */
public final class NetworkConnectionResolver {

    private static final Pattern NETSH_SSID_PATTERN = Pattern.compile("^\\s*SSID\\s*:\\s*(.+)$", Pattern.MULTILINE);

    private NetworkConnectionResolver() {
    }

    /**
     * Resolves the current connection name.
     * Returns the Wi-Fi SSID if connected, or the Ethernet network name, or "Wi-Fi" / "Ethernet" / fallback.
     */
    public static String resolveCurrentConnectionName(String interfaceName) {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("windows")) {
            return resolveWindowsConnection(interfaceName);
        } else {
            return resolveLinuxConnection(interfaceName);
        }
    }

    private static String resolveWindowsConnection(String interfaceName) {
        // 1. Try netsh wlan show interfaces to get Wi-Fi SSID
        try {
            ProcessBuilder pb = new ProcessBuilder("netsh", "wlan", "show", "interfaces");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Matcher m = NETSH_SSID_PATTERN.matcher(line);
                    if (m.find()) {
                        String ssid = m.group(1).trim();
                        if (!ssid.isEmpty() && !ssid.equalsIgnoreCase("(null)")) {
                            p.destroy();
                            return ssid;
                        }
                    }
                }
            }
            p.waitFor();
        } catch (Exception ignored) {
        }

        // 2. Try PowerShell Get-NetConnectionProfile
        try {
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command",
                    "Get-NetConnectionProfile | Select-Object -ExpandProperty Name");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty()) {
                        p.destroy();
                        return line;
                    }
                }
            }
            p.waitFor();
        } catch (Exception ignored) {
        }

        // 3. Fallback based on interface name
        if (interfaceName != null && !interfaceName.isBlank()) {
            String lower = interfaceName.toLowerCase();
            if (lower.contains("wireless") || lower.contains("wi-fi") || lower.contains("wifi") || lower.contains("wlan")) {
                return "Wi-Fi";
            }
            if (lower.contains("ethernet") || lower.contains("eth")) {
                return "Ethernet";
            }
            return interfaceName;
        }

        return "Unknown Network";
    }

    private static String resolveLinuxConnection(String interfaceName) {
        // 1. Try nmcli to get active SSID
        try {
            ProcessBuilder pb = new ProcessBuilder("nmcli", "-t", "-f", "active,ssid", "dev", "wifi");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("yes:")) {
                        String ssid = line.substring(4).trim();
                        if (!ssid.isEmpty()) {
                            p.destroy();
                            return ssid;
                        }
                    }
                }
            }
            p.waitFor();
        } catch (Exception ignored) {
        }

        // 2. Try iwgetid -r
        try {
            ProcessBuilder pb = new ProcessBuilder("iwgetid", "-r");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = reader.readLine();
                if (line != null && !line.trim().isEmpty()) {
                    p.destroy();
                    return line.trim();
                }
            }
            p.waitFor();
        } catch (Exception ignored) {
        }

        if (interfaceName != null && !interfaceName.isBlank()) {
            if (interfaceName.startsWith("wl")) {
                return "Wi-Fi";
            }
            if (interfaceName.startsWith("en") || interfaceName.startsWith("eth")) {
                return "Ethernet";
            }
            return interfaceName;
        }

        return "Unknown Network";
    }
}
