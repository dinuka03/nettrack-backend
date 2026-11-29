package com.nettrack.backend.desktop;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiniSpeedBarSupportTest {

    @Test
    @DisplayName("Format rate formats correctly across magnitude ranges")
    void formatRateTest() {
        assertEquals("—", MiniSpeedBarWindow.formatRate(-1.0));
        assertEquals("—", MiniSpeedBarWindow.formatRate(Double.NaN));
        assertEquals("0 B/s", MiniSpeedBarWindow.formatRate(0.0));
        assertEquals("512 B/s", MiniSpeedBarWindow.formatRate(512.0));
        assertEquals("1.0 KB/s", MiniSpeedBarWindow.formatRate(1024.0));
        assertEquals("141.8 KB/s", MiniSpeedBarWindow.formatRate(141.8 * 1024.0));
        assertEquals("7.4 KB/s", MiniSpeedBarWindow.formatRate(7.4 * 1024.0));
        assertEquals("1.5 MB/s", MiniSpeedBarWindow.formatRate(1.5 * 1024.0 * 1024.0));
        assertEquals("2.50 GB/s", MiniSpeedBarWindow.formatRate(2.5 * 1024.0 * 1024.0 * 1024.0));
    }

    @Test
    @DisplayName("isMiniBarOnlyMode respects CLI args and system properties")
    void testIsMiniBarOnlyMode() {
        assertFalse(DesktopLauncherSupport.isMiniBarOnlyMode(null));
        assertFalse(DesktopLauncherSupport.isMiniBarOnlyMode(new String[]{}));
        assertFalse(DesktopLauncherSupport.isMiniBarOnlyMode(new String[]{"--server.port=8080"}));

        assertTrue(DesktopLauncherSupport.isMiniBarOnlyMode(new String[]{"--nettrack.minibar.only=true"}));
        assertTrue(DesktopLauncherSupport.isMiniBarOnlyMode(new String[]{"--minibar-only"}));

        System.setProperty("nettrack.minibar.only", "true");
        try {
            assertTrue(DesktopLauncherSupport.isMiniBarOnlyMode(new String[]{}));
        } finally {
            System.clearProperty("nettrack.minibar.only");
        }
    }
}
