package com.nettrack.backend.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class AppCategorizerTest {

    private AppCategorizer categorizer;

    @BeforeEach
    void setUp() {
        categorizer = new AppCategorizer();
    }

    @Test
    void groupsBraveBrowserProcesses() {
        var app1 = categorizer.categorize("\\device\\harddiskvolume7\\program files\\bravesoftware\\brave-browser\\application\\brave.exe");
        var app2 = categorizer.categorize("\\device\\harddiskvolume7\\program files (x86)\\bravesoftware\\update\\braveupdate.exe");

        assertEquals("Brave Browser", app1.appName());
        assertEquals("Browsers", app1.category());
        assertEquals("Brave Browser", app2.appName());
        assertEquals("Browsers", app2.category());
    }

    @Test
    void groupsMicrosoftEdgeProcesses() {
        var app1 = categorizer.categorize("\\device\\harddiskvolume7\\program files (x86)\\microsoft\\edge\\application\\msedge.exe");
        var app2 = categorizer.categorize("C:\\Program Files (x86)\\Microsoft\\EdgeWebView\\Application\\msedgewebview2.exe");

        assertEquals("Microsoft Edge", app1.appName());
        assertEquals("Browsers", app1.category());
        assertEquals("Microsoft Edge", app2.appName());
        assertEquals("Browsers", app2.category());
    }

    @Test
    void categorizesMessagingApps() {
        var telegram = categorizer.categorize("C:\\Users\\user\\AppData\\Roaming\\Telegram Desktop\\telegram.exe");
        var discord = categorizer.categorize("C:\\Users\\user\\AppData\\Local\\Discord\\app-1.0.9000\\discord.exe");
        var whatsapp = categorizer.categorize("C:\\Program Files\\WhatsApp\\whatsapp.exe");

        assertEquals("Telegram", telegram.appName());
        assertEquals("Messaging", telegram.category());
        assertEquals("Discord", discord.appName());
        assertEquals("Messaging", discord.category());
        assertEquals("WhatsApp", whatsapp.appName());
        assertEquals("Messaging", whatsapp.category());
    }

    @Test
    void categorizesGames() {
        var steam = categorizer.categorize("C:\\Program Files (x86)\\Steam\\steam.exe");
        var epic = categorizer.categorize("C:\\Program Files (x86)\\Epic Games\\Launcher\\Portal\\Binaries\\Win64\\EpicGamesLauncher.exe");

        assertEquals("Steam", steam.appName());
        assertEquals("Games", steam.category());
        assertEquals("Epic Games", epic.appName());
        assertEquals("Games", epic.category());
    }

    @Test
    void categorizesSystemProcesses() {
        var sys = categorizer.categorize("System");
        var lsass = categorizer.categorize("C:\\Windows\\System32\\lsass.exe");
        var svchost = categorizer.categorize("C:\\Windows\\System32\\svchost.exe");

        assertEquals("Windows System", sys.appName());
        assertEquals("System", sys.category());
        assertEquals("Windows System", lsass.appName());
        assertEquals("System", lsass.category());
        assertEquals("Windows System", svchost.appName());
        assertEquals("System", svchost.category());
    }

    @Test
    void handlesNullOrEmptyAttributionAsUnattributed() {
        var nullApp = categorizer.categorize(null);
        var emptyApp = categorizer.categorize("   ");

        assertEquals("Unattributed Traffic", nullApp.appName());
        assertEquals("Other", nullApp.category());
        assertEquals("Unattributed Traffic", emptyApp.appName());
        assertEquals("Other", emptyApp.category());
    }
}
