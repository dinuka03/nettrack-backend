package com.nettrack.backend.service;

import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Resolves raw Windows process attribution IDs (executable paths, package family names,
 * or system identifiers) into friendly, grouped application names and standard categories.
 *
 * Categories: Browsers, Messaging, Games, System, Other.
 */
@Component
public class AppCategorizer {

    public record AppInfo(String appName, String category) {}

    public AppInfo categorize(String attributionId) {
        if (attributionId == null || attributionId.isBlank()) {
            return new AppInfo("Unattributed Traffic", "Other");
        }

        String lower = attributionId.toLowerCase(Locale.ROOT);

        // Browsers
        if (lower.contains("brave.exe") || lower.contains("braveupdate.exe") || lower.contains("bravesoftware")) {
            return new AppInfo("Brave Browser", "Browsers");
        }
        if (lower.contains("msedge.exe") || lower.contains("msedgewebview2.exe") || lower.contains("edgecore") || lower.contains("microsoft\\edge")) {
            return new AppInfo("Microsoft Edge", "Browsers");
        }
        if (lower.contains("chrome.exe") || lower.contains("googleupdate.exe") || lower.contains("google\\chrome")) {
            return new AppInfo("Google Chrome", "Browsers");
        }
        if (lower.contains("firefox.exe") || lower.contains("mozilla firefox")) {
            return new AppInfo("Mozilla Firefox", "Browsers");
        }
        if (lower.contains("opera.exe")) {
            return new AppInfo("Opera", "Browsers");
        }
        if (lower.contains("vivaldi.exe")) {
            return new AppInfo("Vivaldi", "Browsers");
        }

        // Messaging & Collaboration
        if (lower.contains("telegram.exe") || lower.contains("telegram desktop")) {
            return new AppInfo("Telegram", "Messaging");
        }
        if (lower.contains("discord.exe")) {
            return new AppInfo("Discord", "Messaging");
        }
        if (lower.contains("slack.exe")) {
            return new AppInfo("Slack", "Messaging");
        }
        if (lower.contains("whatsapp.exe") || lower.contains("whatsapp")) {
            return new AppInfo("WhatsApp", "Messaging");
        }
        if (lower.contains("teams.exe") || lower.contains("msteams")) {
            return new AppInfo("Microsoft Teams", "Messaging");
        }
        if (lower.contains("zoom.exe")) {
            return new AppInfo("Zoom", "Messaging");
        }
        if (lower.contains("skype.exe")) {
            return new AppInfo("Skype", "Messaging");
        }
        if (lower.contains("signal.exe")) {
            return new AppInfo("Signal", "Messaging");
        }

        // Games
        if (lower.contains("steam.exe") || lower.contains("steamwebhelper.exe")) {
            return new AppInfo("Steam", "Games");
        }
        if (lower.contains("epicgameslauncher.exe") || lower.contains("epicgames")) {
            return new AppInfo("Epic Games", "Games");
        }
        if (lower.contains("riotclient.exe") || lower.contains("valorant.exe")) {
            return new AppInfo("Riot Games", "Games");
        }
        if (lower.contains("minecraft.exe")) {
            return new AppInfo("Minecraft", "Games");
        }
        if (lower.contains("robloxplayer.exe") || lower.contains("roblox.exe")) {
            return new AppInfo("Roblox", "Games");
        }
        if (lower.contains("battle.net.exe")) {
            return new AppInfo("Battle.net", "Games");
        }

        // System
        if (lower.equals("system") || lower.startsWith("system\\") || lower.contains("ntoskrnl.exe")
                || lower.contains("svchost.exe") || lower.contains("lsass.exe") || lower.contains("services.exe")
                || lower.contains("explorer.exe") || lower.contains("taskhostw.exe") || lower.contains("deliveryoptimization")
                || lower.contains("spoolsv.exe") || lower.contains("ctfmon.exe") || lower.contains("searchhost.exe")
                || lower.contains("startmenuexperiencehost") || lower.contains("client.cbs") || lower.contains("brokerplugin")) {
            return new AppInfo("Windows System", "System");
        }
        if (lower.contains("windowsstore")) {
            return new AppInfo("Microsoft Store", "System");
        }

        // Developer Tools & Other Common Apps
        if (lower.contains("code.exe") || lower.contains("copilot-runtime.exe") || lower.contains("visual studio code")) {
            return new AppInfo("Visual Studio Code", "Other");
        }
        if (lower.contains("onedrive.exe") || lower.contains("onedrive.sync") || lower.contains("filecoauth.exe")
                || lower.contains("filesynchelper.exe") || lower.contains("onedrivestandaloneupdater.exe")) {
            return new AppInfo("Microsoft OneDrive", "Other");
        }
        if (lower.contains("git.exe") || lower.contains("git-remote-https.exe")) {
            return new AppInfo("Git", "Other");
        }
        if (lower.contains("nettrack.exe") || lower.contains("antigravity")) {
            return new AppInfo("NetTrack", "Other");
        }
        if (lower.contains("curl.exe")) {
            return new AppInfo("cURL", "Other");
        }
        if (lower.contains("officec2rclient.exe") || lower.contains("sdxhelper.exe")) {
            return new AppInfo("Microsoft Office", "Other");
        }

        // Fallback: extract executable name or package name
        String extracted = extractExecutableName(attributionId);
        return new AppInfo(extracted, "Other");
    }

    private String extractExecutableName(String pathOrPackage) {
        String s = pathOrPackage.replace('/', '\\');
        int lastSlash = s.lastIndexOf('\\');
        if (lastSlash >= 0 && lastSlash < s.length() - 1) {
            s = s.substring(lastSlash + 1);
        }

        if (s.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            s = s.substring(0, s.length() - 4);
        }

        // If it's a UWP package name like Microsoft.DesktopAppInstaller_8wekyb3d8bbwe
        int underscore = s.indexOf('_');
        if (underscore > 0) {
            s = s.substring(0, underscore);
            if (s.startsWith("Microsoft.")) {
                s = s.substring("Microsoft.".length());
            }
        }

        // Clean up separators and format
        s = s.replace('.', ' ').replace('-', ' ').replace('_', ' ').trim();
        if (s.isEmpty()) {
            return "Other Process";
        }

        // Capitalize words
        String[] words = s.split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (!w.isEmpty()) {
                if (!sb.isEmpty()) {
                    sb.append(" ");
                }
                sb.append(Character.toUpperCase(w.charAt(0)));
                if (w.length() > 1) {
                    sb.append(w.substring(1));
                }
            }
        }
        return sb.toString();
    }
}
