package com.nettrack.backend.desktop;

import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javafx.scene.Scene;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;

import javax.imageio.ImageIO;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.CheckboxMenuItem;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.ItemEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

/**
 * Desktop launcher helper activated when {@code nettrack.desktop.enabled=true}.
 * Handles single-instance window reuse, per-user SQLite storage, hosting the
 * embedded JavaFX WebView desktop window with NetTrack branding, and providing
 * a Quit action via SystemTray and window controls.
 */
public final class DesktopLauncherSupport {

    private static final Logger log = LoggerFactory.getLogger(DesktopLauncherSupport.class);
    private static final int DEFAULT_PORT = 8080;

    private static JFrame desktopFrame;
    private static MiniSpeedBarWindow miniSpeedBar;
    private static TrayIcon trayIcon;
    private static ConfigurableApplicationContext appContext;
    private static String appUrl;

    // ── Mini-bar-only / startup preferences ────────────────────────────────────
    private static final Preferences STARTUP_PREFS =
            Preferences.userRoot().node("nettrack/startup");
    private static final String PREF_MINIBAR_ONLY   = "minibar.only";
    private static final String STARTUP_LNK_NAME    = "NetTrack.lnk";

    /** Set to {@code true} when launched in mini-bar-only mode (no dashboard window). */
    public static boolean miniBarOnlyMode = false;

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

    /**
     * Returns {@code true} when launched in mini-bar-only mode — either via
     * the {@code nettrack.minibar.only} system property or the matching CLI arg.
     */
    public static boolean isMiniBarOnlyMode(String[] args) {
        if (Boolean.parseBoolean(System.getProperty("nettrack.minibar.only", "false"))) {
            return true;
        }
        if (args != null) {
            for (String a : args) {
                if ("--nettrack.minibar.only=true".equalsIgnoreCase(a)
                        || "--minibar-only".equalsIgnoreCase(a)) {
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

    public static void notifyRunningInstance(int port) {
        try {
            HttpURLConnection conn = (HttpURLConnection) URI.create("http://127.0.0.1:" + port + "/api/desktop/focus")
                    .toURL()
                    .openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(1000);
            conn.setReadTimeout(1000);
            conn.getResponseCode();
            conn.disconnect();
            log.info("Notified running instance to bring window to front.");
        } catch (Exception e) {
            log.debug("Could not notify running instance: {}", e.getMessage());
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
            // The per-user installer owns the sibling NetTrack directory.
            return base.resolve("NetTrackData").resolve("nettrack.db");
        }
        String xdgData = System.getenv("XDG_DATA_HOME");
        Path base = (xdgData != null && !xdgData.isBlank())
                ? Path.of(xdgData)
                : Path.of(System.getProperty("user.home"), ".local", "share");
        return base.resolve("NetTrack").resolve("nettrack.db");
    }

    public static void onApplicationReady(ApplicationReadyEvent event) {
        ConfigurableApplicationContext ctx = event.getApplicationContext();
        appContext = ctx;
        int port = ctx.getEnvironment().getProperty("local.server.port", Integer.class, DEFAULT_PORT);
        appUrl = "http://localhost:" + port;

        if (!miniBarOnlyMode) {
            openDesktopWindow(appUrl);
        }
        openMiniSpeedBar(ctx);
        setupQuitControl(ctx, appUrl);
    }

    public static void openMiniSpeedBar(ConfigurableApplicationContext ctx) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }

        SwingUtilities.invokeLater(() -> {
            if (miniSpeedBar == null) {
                miniSpeedBar = new MiniSpeedBarWindow();
                miniSpeedBar.setMiniBarVisible(true);
            }
        });

        Thread updater = new Thread(() -> {
            com.nettrack.backend.service.NetworkMonitoringStateHolder stateHolder = null;
            try {
                stateHolder = ctx.getBean(com.nettrack.backend.service.NetworkMonitoringStateHolder.class);
            } catch (Exception ignored) {
            }
            while (appContext != null && !Thread.currentThread().isInterrupted()) {
                try {
                    if (stateHolder != null && miniSpeedBar != null) {
                        var state = stateHolder.getCurrentState();
                        if (state != null && state.rateResult() != null && state.status() == com.nettrack.backend.model.MonitoringStatus.READY) {
                            miniSpeedBar.updateRates(
                                    state.rateResult().rxBytesPerSecond(),
                                    state.rateResult().txBytesPerSecond(),
                                    true
                            );
                        } else {
                            miniSpeedBar.updateRates(0.0, 0.0, false);
                        }
                    }
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception ignored) {
                }
            }
        }, "nettrack-minibar-updater");
        updater.setDaemon(true);
        updater.start();
    }

    public static boolean toggleMiniBar() {
        if (miniSpeedBar != null) {
            return miniSpeedBar.toggleMiniBar();
        }
        return false;
    }

    public static boolean isMiniBarVisible() {
        return miniSpeedBar != null && miniSpeedBar.isMiniBarVisible();
    }

    /**
     * Opens NetTrack in a dedicated desktop window embedded with the React dashboard via JavaFX WebView.
     */
    public static void openDesktopWindow(String url) {
        if (GraphicsEnvironment.isHeadless()) {
            log.info("Graphics environment is headless. Desktop window omitted.");
            return;
        }

        SwingUtilities.invokeLater(() -> {
            if (desktopFrame != null) {
                bringToFront();
                return;
            }

            try {
                JFrame frame = new JFrame("NetTrack");
                desktopFrame = frame;
                frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
                frame.addWindowListener(new WindowAdapter() {
                    @Override
                    public void windowClosing(WindowEvent e) {
                        // Closing the dashboard window hides it only; background monitoring,
                        // tray icon, and mini speed bar continue running until explicit Quit.
                        hideDesktopWindow();
                    }
                });

                frame.setSize(1100, 780);
                frame.setMinimumSize(new Dimension(850, 600));
                frame.setIconImages(loadAppIcons());

                JFXPanel jfxPanel = new JFXPanel();
                frame.setContentPane(jfxPanel);
                frame.setLocationRelativeTo(null);
                frame.setVisible(true);

                Platform.setImplicitExit(false);
                Platform.runLater(() -> {
                    try {
                        WebView webView = new WebView();
                        WebEngine engine = webView.getEngine();
                        engine.setUserAgent(engine.getUserAgent() + " NetTrack-Desktop/1.0");
                        engine.load(url);
                        Scene scene = new Scene(webView);
                        jfxPanel.setScene(scene);
                        log.info("Loaded dashboard in NetTrack desktop window: {}", url);
                    } catch (Throwable t) {
                        log.error("Failed to load WebView in desktop window: {}", t.getMessage(), t);
                        fallbackToSwing(frame, url);
                    }
                });
            } catch (Throwable t) {
                log.error("Failed to create desktop window: {}", t.getMessage(), t);
            }
        });
    }

    public static void hideDesktopWindow() {
        SwingUtilities.invokeLater(() -> {
            if (desktopFrame != null) {
                desktopFrame.setVisible(false);
            }
        });
    }

    public static boolean isDesktopWindowVisible() {
        return desktopFrame != null && desktopFrame.isVisible();
    }

    public static void bringToFront() {
        SwingUtilities.invokeLater(() -> {
            if (desktopFrame == null && appUrl != null) {
                // Mini-bar-only mode: open the dashboard window on demand.
                openDesktopWindow(appUrl);
                return;
            }
            if (desktopFrame != null) {
                int state = desktopFrame.getExtendedState();
                if ((state & JFrame.ICONIFIED) != 0) {
                    desktopFrame.setExtendedState(state & ~JFrame.ICONIFIED);
                }
                desktopFrame.setVisible(true);
                desktopFrame.toFront();
                desktopFrame.requestFocus();
            }
        });
    }

    private static void fallbackToSwing(JFrame frame, String url) {
        SwingUtilities.invokeLater(() -> {
            JPanel panel = new JPanel(new BorderLayout(12, 12));
            panel.setBackground(new Color(15, 23, 42)); // dark slate
            panel.setBorder(javax.swing.BorderFactory.createEmptyBorder(24, 24, 24, 24));

            JLabel title = new JLabel("NetTrack Network Monitor");
            title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
            title.setForeground(new Color(56, 189, 248)); // cyan
            panel.add(title, BorderLayout.NORTH);

            JLabel msg = new JLabel("<html><body style='color:#94a3b8;font-size:13px;'>"
                    + "Active network monitoring backend is running at:<br><b style='color:#f8fafc;'>" + url + "</b>"
                    + "</body></html>");
            panel.add(msg, BorderLayout.CENTER);

            JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
            actions.setOpaque(false);
            JButton openBrowserBtn = new JButton("Open in Browser");
            openBrowserBtn.addActionListener(e -> {
                try {
                    java.awt.Desktop.getDesktop().browse(URI.create(url));
                } catch (Exception ex) {
                    log.warn("Desktop.browse failed: {}", ex.getMessage());
                }
            });
            actions.add(openBrowserBtn);
            panel.add(actions, BorderLayout.SOUTH);

            frame.setContentPane(panel);
            frame.revalidate();
            frame.repaint();
        });
    }

    private static void setupQuitControl(ConfigurableApplicationContext ctx, String url) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> setupQuitControl(ctx, url));
            return;
        }

        Image trayImg = loadAppIconOfSize(16);
        if (SystemTray.isSupported()) {
            try {
                SystemTray tray = SystemTray.getSystemTray();
                PopupMenu menu = new PopupMenu();

                MenuItem openItem = new MenuItem("Open NetTrack Window");
                openItem.addActionListener(e -> bringToFront());

                MenuItem toggleMiniItem = new MenuItem("Toggle Mini Speed Bar");
                toggleMiniItem.addActionListener(e -> toggleMiniBar());

                CheckboxMenuItem startupItem = new CheckboxMenuItem(
                        "Start with Windows", isStartWithWindowsEnabled());
                startupItem.addItemListener(ev -> {
                    boolean enable = ev.getStateChange() == ItemEvent.SELECTED;
                    if (enable) {
                        createStartupLink();
                        STARTUP_PREFS.putBoolean(PREF_MINIBAR_ONLY, true);
                    } else {
                        removeStartupLink();
                        STARTUP_PREFS.putBoolean(PREF_MINIBAR_ONLY, false);
                    }
                    startupItem.setState(isStartWithWindowsEnabled());
                });

                MenuItem quitItem = new MenuItem("Quit NetTrack");
                quitItem.addActionListener(e -> shutdown(ctx));

                menu.add(openItem);
                menu.add(toggleMiniItem);
                menu.add(startupItem);
                menu.addSeparator();
                menu.add(quitItem);

                TrayIcon icon = new TrayIcon(trayImg, "NetTrack", menu);
                icon.setImageAutoSize(true);
                icon.addActionListener(e -> bringToFront());
                tray.add(icon);
                trayIcon = icon;
            } catch (Exception e) {
                log.warn("Failed to register system tray icon: {}", e.getMessage());
            }
        }
    }

    // ── Start-with-Windows ─────────────────────────────────────────────────────

    private static Path getStartupLinkPath() {
        String appData = System.getenv("APPDATA");
        if (appData == null || appData.isBlank()) return null;
        return Path.of(appData,
                "Microsoft", "Windows", "Start Menu", "Programs", "Startup", STARTUP_LNK_NAME);
    }

    public static boolean isStartWithWindowsEnabled() {
        Path lnk = getStartupLinkPath();
        return lnk != null && Files.exists(lnk);
    }

    private static void createStartupLink() {
        try {
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData == null || localAppData.isBlank()) {
                log.warn("LOCALAPPDATA not set; cannot create startup shortcut");
                return;
            }
            String targetExe = localAppData + "\\NetTrack\\NetTrack.exe";
            String workDir   = localAppData + "\\NetTrack";
            Path   lnkPath   = getStartupLinkPath();
            if (lnkPath == null) {
                log.warn("Cannot resolve startup link path");
                return;
            }
            String psScript = String.format(
                    "$ws = New-Object -ComObject WScript.Shell; " +
                    "$s = $ws.CreateShortcut('%s'); " +
                    "$s.TargetPath = '%s'; " +
                    "$s.Arguments = '--nettrack.minibar.only=true'; " +
                    "$s.WorkingDirectory = '%s'; " +
                    "$s.Save()",
                    lnkPath.toString().replace("'", "''"),
                    targetExe.replace("'", "''"),
                    workDir.replace("'", "''"));
            ProcessBuilder pb = new ProcessBuilder("powershell.exe",
                    "-NoProfile", "-NonInteractive", "-Command", psScript);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            boolean done = p.waitFor(10, TimeUnit.SECONDS);
            log.info("Created startup shortcut at {} (ps1 exit ok={})", lnkPath, done);
        } catch (Exception e) {
            log.warn("Failed to create startup link: {}", e.getMessage());
        }
    }

    private static void removeStartupLink() {
        try {
            Path lnk = getStartupLinkPath();
            if (lnk != null) Files.deleteIfExists(lnk);
            log.info("Removed startup shortcut");
        } catch (Exception e) {
            log.warn("Failed to remove startup link: {}", e.getMessage());
        }
    }

    public static boolean toggleStartWithWindows() {
        if (isStartWithWindowsEnabled()) {
            removeStartupLink();
            STARTUP_PREFS.putBoolean(PREF_MINIBAR_ONLY, false);
            return false;
        } else {
            createStartupLink();
            STARTUP_PREFS.putBoolean(PREF_MINIBAR_ONLY, true);
            return true;
        }
    }

    // ── Shutdown ───────────────────────────────────────────────────────────────

    public static void shutdown(ConfigurableApplicationContext ctx) {
        if (trayIcon != null && SystemTray.isSupported()) {
            try {
                SystemTray.getSystemTray().remove(trayIcon);
            } catch (Exception ignored) {
            }
            trayIcon = null;
        }
        if (miniSpeedBar != null) {
            miniSpeedBar.dispose();
            miniSpeedBar = null;
        }
        if (desktopFrame != null) {
            desktopFrame.dispose();
            desktopFrame = null;
        }
        Thread shutdownThread = new Thread(() -> {
            int code = SpringApplication.exit(ctx, () -> 0);
            System.exit(code);
        }, "nettrack-shutdown");
        shutdownThread.setDaemon(false);
        shutdownThread.start();
    }

    public static List<Image> loadAppIcons() {
        List<Image> list = new ArrayList<>();
        int[] sizes = new int[]{16, 24, 32, 48, 64, 128, 256};
        for (int s : sizes) {
            list.add(loadAppIconOfSize(s));
        }
        return list;
    }

    public static Image loadAppIconOfSize(int size) {
        try (InputStream in = DesktopLauncherSupport.class.getResourceAsStream("/NetTrack.png")) {
            if (in != null) {
                BufferedImage src = ImageIO.read(in);
                if (src != null) {
                    if (src.getWidth() == size && src.getHeight() == size) {
                        return src;
                    }
                    Image scaled = src.getScaledInstance(size, size, Image.SCALE_SMOOTH);
                    BufferedImage target = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
                    Graphics2D g = target.createGraphics();
                    g.drawImage(scaled, 0, 0, null);
                    g.dispose();
                    return target;
                }
            }
        } catch (Exception ignored) {
        }
        return createFallbackIcon(size);
    }

    private static Image createFallbackIcon(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(15, 23, 42)); // dark slate
        g.fill(new RoundRectangle2D.Float(0, 0, size, size, size * 0.22f, size * 0.22f));
        // Cyan arrow
        g.setColor(new Color(6, 182, 212));
        g.drawLine(size / 3, size / 4, size / 3, (3 * size) / 4);
        // Violet arrow
        g.setColor(new Color(139, 92, 246));
        g.drawLine((2 * size) / 3, (3 * size) / 4, (2 * size) / 3, size / 4);
        g.dispose();
        return img;
    }
}
