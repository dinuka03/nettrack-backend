package com.nettrack.backend.config;

import com.nettrack.backend.service.NetworkCounterReader;
import com.nettrack.backend.service.OshiNetworkCounterReader;
import com.nettrack.backend.service.ProcNetDevReaderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Selects the appropriate {@link NetworkCounterReader} implementation at runtime
 * based on the host operating system:
 * <ul>
 *   <li><b>Windows</b> — {@link OshiNetworkCounterReader} (uses OSHI / JNA)</li>
 *   <li><b>Linux / other</b> — {@link ProcNetDevReaderService} (reads /proc/net/dev)</li>
 * </ul>
 *
 * <p>Set {@code nettrack.monitoring.interface} in {@code application.properties} to
 * select a specific adapter when multiple active physical adapters are present.
 */
@Configuration
public class NetworkCounterReaderConfig {

    private static final Logger log = LoggerFactory.getLogger(NetworkCounterReaderConfig.class);

    @Value("${nettrack.monitoring.interface:}")
    private String configuredInterface;

    @Bean
    @Primary
    public NetworkCounterReader networkCounterReader() {
        String osName = System.getProperty("os.name", "").toLowerCase();
        boolean isWindows = osName.contains("windows");

        if (isWindows) {
            log.info("Detected Windows host — using OSHI network counter reader. " +
                     "Configured interface: '{}'", configuredInterface.isBlank() ? "(auto-detect)" : configuredInterface);
            return new OshiNetworkCounterReader(configuredInterface);
        } else {
            log.info("Detected non-Windows host ({}) — using /proc/net/dev counter reader. " +
                     "Configured interface: '{}'", osName, configuredInterface.isBlank() ? "wlp3s0 (default)" : configuredInterface);
            return new ProcNetDevReaderService(configuredInterface);
        }
    }
}
