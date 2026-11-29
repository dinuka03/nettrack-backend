package com.nettrack.backend.desktop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Desktop launcher helper activated when {@code nettrack.desktop.enabled=true}.
 * Handles single-instance browser reuse, per-user SQLite storage, auto-opening
 * the dashboard when ready, and providing a Quit action via SystemTray (with a
 * minimal Swing fallback if the desktop environment lacks tray support).
 */
public final class DesktopLauncherSupport {

    private static final Logger log = LoggerFactory.getLogger(DesktopLauncherSupport.class);
    private static final int DEFAULT_PORT = 8080;

    private DesktopLauncherSupport() {
    }

    public static boolean isDesktopMode(String[] args) {
        if (Boolean.parseBoolean(System.getProperty("nettrack.desktop.enabled", "false"))) {
            return true;
        }
        if (args != null) {
            for (String arg : args) {
                if ("--nettrack.desktop.enabled=true".equalsIgnoreCase(arg)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static int resolveRequestedPort(String[] args) {
        String propPort = System.getProperty("server.port");
        if (propPort != null && !propPort.isBlank()) {
            try {
                return Integer.parseInt(propPort.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--server.port=")) {
                    try {
                        return Integer.parseInt(arg.substring("--server.port=".length()).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return DEFAULT_PORT;
    }

    public static boolean isInstanceRunning(int port) {
        try {
            HttpURLConnection conn = (HttpURLConnection) URI.create("http://127.0.0.1:" + port + "/api/network/current")
                    .toURL()
                    .openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(600);
            conn.setReadTimeout(600);
            int code = conn.getResponseCode();
            conn.disconnect();
            return code >= 200 && code < 500;
        } catch (IOException e) {
            return false;
        }
    }

    public static void configurePerUserDatabaseIfUnset(String[] args) {
        if (System.getProperty("spring.datasource.url") != null) {
            return;
        }
        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--spring.datasource.url=")) {
                    return;
                }
            }
        }
        Path dbPath = resolvePerUserDbPath();
        try {
            Files.createDirectories(dbPath.getParent());
            System.setProperty("spring.datasource.url", "jdbc:sqlite:" + dbPath.toAbsolutePath());
            log.info("Configured per-user SQLite database at {}", dbPath.toAbsolutePath());
        } catch (IOException e) {
            log.warn("Could not create per-user data directory for {}: {}", dbPath, e.getMessage());
        }
    }

    public static Path resolvePerUserDbPath() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("windows")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            Path base = (localAppData != null && !localAppData.isBlank())
                    ? Path.of(localAppData)
                    : Path.of(System.getProperty("user.home"), "AppData", "Local");
            return base.resolve("NetTrack").resolve("nettrack.db");
        }
        String xdgData = System.getenv("XDG_DATA_HOME");
        Path base = (xdgData != null && !xdgData.isBlank())
                ? Path.of(xdgData)
                : Path.of(System.getProperty("user.home"), ".local", "share");
        return base.resolve("NetTrack").resolve("nettrack.db");
    }

    public static void onApplicationReady(ApplicationReadyEvent event) {
        ConfigurableApplicationContext ctx = event.getApplicationContext();
        int port = ctx.getEnvironment().getProperty("local.server.port", Integer.class, DEFAULT_PORT);
        String url = "http://localhost:" + port;

        openBrowser(url);
        setupQuitControl(ctx, url);
    }

    public static void openBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
                return;
            }
        } catch (Exception e) {
            log.warn("Desktop.browse failed for {}: {}", url, e.getMessage());
        }

        String os = System.getProperty("os.name", "").toLowerCase();
        try {
            if (os.contains("windows")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            } else {
                new ProcessBuilder("xdg-open", url).start();
            }
        } catch (IOException e) {
            log.warn("Fallback browser launch failed for {}: {}", url, e.getMessage());
        }
    }

    private static void setupQuitControl(ConfigurableApplicationContext ctx, String url) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setupQuitControl(ctx, url));
            return;
        }

        if (SystemTray.isSupported()) {
            try {
                SystemTray tray = SystemTray.getSystemTray();
                PopupMenu menu = new PopupMenu();

                MenuItem openItem = new MenuItem("Open NetTrack Dashboard");
                openItem.addActionListener(e -> openBrowser(url));

                MenuItem quitItem = new MenuItem("Quit NetTrack");
                quitItem.addActionListener(e -> shutdown(ctx));

                menu.add(openItem);
                menu.addSeparator();
                menu.add(quitItem);

                TrayIcon icon = new TrayIcon(createIconImage(16), "NetTrack", menu);
                icon.setImageAutoSize(true);
                icon.addActionListener(e -> openBrowser(url));
                tray.add(icon);
                return;
            } catch (Exception e) {
                log.warn("Failed to register system tray icon: {}", e.getMessage());
            }
        }

        // Fallback tiny control window when SystemTray is unavailable (e.g. some Linux desktops)
        JFrame frame = new JFrame("NetTrack");
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.setIconImage(createIconImage(32));
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(javax.swing.BorderFactory.createEmptyBorder(10, 14, 10, 14));
        panel.add(new JLabel("NetTrack is running at " + url), BorderLayout.NORTH);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton openBtn = new JButton("Open Dashboard");
        openBtn.addActionListener(e -> openBrowser(url));
        JButton quitBtn = new JButton("Quit");
        quitBtn.addActionListener(e -> {
            frame.dispose();
            shutdown(ctx);
        });
        buttons.add(openBtn);
        buttons.add(quitBtn);
        panel.add(buttons, BorderLayout.SOUTH);

        frame.setContentPane(panel);
        frame.pack();
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
    }

    private static void shutdown(ConfigurableApplicationContext ctx) {
        Thread shutdownThread = new Thread(() -> {
            int code = SpringApplication.exit(ctx, () -> 0);
            System.exit(code);
        }, "nettrack-shutdown");
        shutdownThread.setDaemon(false);
        shutdownThread.start();
    }

    private static Image createIconImage(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(15, 118, 110));
        g.fillRoundRect(0, 0, size, size, size / 3, size / 3);
        g.setColor(Color.WHITE);
        int pad = Math.max(3, size / 4);
        int mid = size / 2;
        g.drawLine(pad, mid + 2, mid - 1, pad);
        g.drawLine(mid - 1, pad, size - pad, mid + 2);
        g.drawLine(mid, pad + 1, mid, size - pad);
        g.dispose();
        return img;
    }
}
