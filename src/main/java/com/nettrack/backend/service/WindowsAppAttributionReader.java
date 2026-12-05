package com.nettrack.backend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nettrack.backend.desktop.DesktopLauncherSupport;
import com.nettrack.backend.model.AppUsage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Reads real Windows per-app network byte attributions for a given connection profile and date range
 * via the documented Windows connection-profile attribution WinRT API
 * ({@code Windows.Networking.Connectivity.ConnectionProfile.GetAttributedNetworkUsageAsync}).
 */
@Service
public class WindowsAppAttributionReader {

    private static final Logger log = LoggerFactory.getLogger(WindowsAppAttributionReader.class);

    private final AppCategorizer appCategorizer;
    private final ObjectMapper objectMapper;
    private Path scriptPath;

    public WindowsAppAttributionReader(AppCategorizer appCategorizer) {
        this.appCategorizer = Objects.requireNonNull(appCategorizer, "AppCategorizer must not be null");
        this.objectMapper = new ObjectMapper();
        initScriptPath();
    }

    private void initScriptPath() {
        if (!isWindows()) {
            return;
        }
        try {
            Path baseDir = DesktopLauncherSupport.resolvePerUserDbPath().getParent();
            Files.createDirectories(baseDir);
            scriptPath = baseDir.resolve("get-app-attribution.ps1");

            try (InputStream in = getClass().getResourceAsStream("/scripts/get-app-attribution.ps1")) {
                if (in != null) {
                    Files.copy(in, scriptPath, StandardCopyOption.REPLACE_EXISTING);
                } else if (!Files.exists(scriptPath)) {
                    log.warn("get-app-attribution.ps1 script not found on classpath");
                }
            }
        } catch (Exception e) {
            log.warn("Could not extract get-app-attribution.ps1: {}", e.getMessage());
        }
    }

    public boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * Raw record returned from PowerShell WinRT script.
     */
    public record RawAttribution(
            String profileName,
            String attributionId,
            long rxBytes,
            long txBytes
    ) {}

    /**
     * Queries Windows connection-profile attribution API for the given connection profile and time window.
     * Groups multiple processes belonging to the same application into a single {@link AppUsage} row.
     *
     * @param profileName connection profile name (Wi-Fi SSID or adapter name)
     * @param start       start of interval (inclusive)
     * @param end         end of interval (exclusive)
     * @return grouped and categorized app usage list sorted by totalBytes descending
     */
    public List<AppUsage> readAppUsages(String profileName, Instant start, Instant end) {
        if (!isWindows() || scriptPath == null || !Files.exists(scriptPath)) {
            return List.of();
        }
        if (profileName == null || profileName.isBlank() || start == null || end == null) {
            return List.of();
        }

        Path tempOut = null;
        try {
            tempOut = Files.createTempFile("nettrack-attr-", ".json");
            ProcessBuilder pb = new ProcessBuilder(
                    "powershell.exe",
                    "-NoProfile",
                    "-ExecutionPolicy", "Bypass",
                    "-File", scriptPath.toAbsolutePath().toString(),
                    "-ProfileName", profileName,
                    "-StartTimeIso", start.toString(),
                    "-EndTimeIso", end.toString()
            );
            pb.redirectOutput(tempOut.toFile());
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);

            Process process = pb.start();
            boolean finished = process.waitFor(20, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                log.warn("PowerShell attribution query timed out for profile {}", profileName);
                return List.of();
            }

            String output = Files.exists(tempOut) ? Files.readString(tempOut).trim() : "";
            if (output.isBlank() || output.equals("[]")) {
                return List.of();
            }

            List<RawAttribution> rawList = objectMapper.readValue(
                    output, new TypeReference<List<RawAttribution>>() {}
            );

            // Group multiple processes belonging to the same application
            Map<String, AggregatedApp> groupMap = new HashMap<>();
            for (RawAttribution raw : rawList) {
                if (raw.rxBytes() <= 0 && raw.txBytes() <= 0) {
                    continue;
                }
                AppCategorizer.AppInfo info = appCategorizer.categorize(raw.attributionId());
                AggregatedApp agg = groupMap.computeIfAbsent(
                        info.appName(),
                        name -> new AggregatedApp(name, info.category())
                );
                agg.rxBytes += raw.rxBytes();
                agg.txBytes += raw.txBytes();
            }

            List<AppUsage> result = new ArrayList<>();
            for (AggregatedApp agg : groupMap.values()) {
                result.add(new AppUsage(
                        agg.appName,
                        agg.category,
                        agg.rxBytes,
                        agg.txBytes,
                        agg.rxBytes + agg.txBytes
                ));
            }

            result.sort(Comparator.comparingLong(AppUsage::totalBytes).reversed());
            return result;

        } catch (Exception e) {
            log.warn("Failed to read per-app attribution for {}: {}", profileName, e.getMessage());
            return List.of();
        } finally {
            if (tempOut != null) {
                try {
                    Files.deleteIfExists(tempOut);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static class AggregatedApp {
        final String appName;
        final String category;
        long rxBytes;
        long txBytes;

        AggregatedApp(String appName, String category) {
            this.appName = appName;
            this.category = category;
        }
    }
}
