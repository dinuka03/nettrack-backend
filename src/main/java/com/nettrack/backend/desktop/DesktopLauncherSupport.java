package com.nettrack.backend.desktop;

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
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Desktop launcher helper activated when {@code nettrack.desktop.enabled=true}.
 * Handles single-instance window reuse, per-user SQLite storage, opening the
 * standalone NetTrack window embedded with the React dashboard (via app-mode window),
 * and providing a Quit action via SystemTray / window controls.
 */
public final class DesktopLauncherSupport {

    private static final Logger log = LoggerFactory.getLogger(DesktopLauncherSupport.class);
    private static final int DEFAULT_PORT = 8080;

    private static Process appWindowProcess;
    private static JFrame fallbackFrame;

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

        openDesktopWindow(url);
        setupQuitControl(ctx, url);
    }

    /**
     * Opens NetTrack in a standalone, dedicated application window with the NetTrack icon and branding.
     * Starts Microsoft Edge or Chrome in app-window mode (--app=URL) without browser tabs or address bar.
     * Falls back to a resizable Swing frame if no app-capable browser is available.
     */
    public static void openDesktopWindow(String url) {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("windows")) {
            if (openWindowsAppWindow(url)) {
                return;
            }
        } else {
            if (openLinuxAppWindow(url)) {
                return;
            }
        }

        // Fallback Swing window
        openFallbackSwingWindow(url);
    }

    private static boolean openWindowsAppWindow(String url) {
        String[] candidates = new String[]{
                System.getenv("ProgramFiles(x86)") + "\\Microsoft\\Edge\\Application\\msedge.exe",
                System.getenv("ProgramFiles") + "\\Microsoft\\Edge\\Application\\msedge.exe",
                System.getenv("LOCALAPPDATA") + "\\Microsoft\\Edge\\Application\\msedge.exe",
                System.getenv("ProgramFiles") + "\\Google\\Chrome\\Application\\chrome.exe",
                System.getenv("ProgramFiles(x86)") + "\\Google\\Chrome\\Application\\chrome.exe",
                System.getenv("LOCALAPPDATA") + "\\Google\\Chrome\\Application\\chrome.exe"
        };

        String browserExe = null;
        for (String c : candidates) {
            if (c != null && new File(c).exists()) {
                browserExe = c;
                break;
            }
        }

        if (browserExe != null) {
            try {
                Path userDataDir = resolveUserDataDir();
                ProcessBuilder pb = new ProcessBuilder(
                        browserExe,
                        "--app=" + url,
                        "--user-data-dir=" + userDataDir.toAbsolutePath(),
                        "--window-size=1100,780",
                        "--name=NetTrack"
                );
                appWindowProcess = pb.start();
                log.info("Launched NetTrack standalone window using {}", browserExe);
                return true;
            } catch (Exception e) {
                log.warn("Failed to launch app window via {}: {}", browserExe, e.getMessage());
            }
        }
        return false;
    }

    private static boolean openLinuxAppWindow(String url) {
        String[] candidates = new String[]{"google-chrome", "chromium-browser", "chromium", "microsoft-edge"};
        for (String cmd : candidates) {
            try {
                Path userDataDir = resolveUserDataDir();
                ProcessBuilder pb = new ProcessBuilder(
                        cmd,
                        "--app=" + url,
                        "--user-data-dir=" + userDataDir.toAbsolutePath(),
                        "--window-size=1100,780",
                        "--class=NetTrack"
                );
                appWindowProcess = pb.start();
                log.info("Launched NetTrack standalone window using {}", cmd);
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private static Path resolveUserDataDir() {
        String os = System.getProperty("os.name", "").toLowerCase();
        Path base;
        if (os.contains("windows")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            base = (localAppData != null && !localAppData.isBlank())
                    ? Path.of(localAppData)
                    : Path.of(System.getProperty("user.home"), "AppData", "Local");
        } else {
            String xdgData = System.getenv("XDG_DATA_HOME");
            base = (xdgData != null && !xdgData.isBlank())
                    ? Path.of(xdgData)
                    : Path.of(System.getProperty("user.home"), ".local", "share");
        }
        Path dir = base.resolve("NetTrack").resolve("webview-profile");
        try {
            Files.createDirectories(dir);
        } catch (IOException ignored) {
        }
        return dir;
    }

    private static void openFallbackSwingWindow(String url) {
        SwingUtilities.invokeLater(() -> {
            if (fallbackFrame != null && fallbackFrame.isVisible()) {
                fallbackFrame.toFront();
                fallbackFrame.requestFocus();
                return;
            }

            fallbackFrame = new JFrame("NetTrack");
            fallbackFrame.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
            fallbackFrame.setSize(1024, 720);
            fallbackFrame.setIconImages(loadAppIcons());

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

            fallbackFrame.setContentPane(panel);
            fallbackFrame.setLocationRelativeTo(null);
            fallbackFrame.setVisible(true);
        });
    }

    private static void setupQuitControl(ConfigurableApplicationContext ctx, String url) {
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
                openItem.addActionListener(e -> openDesktopWindow(url));

                MenuItem quitItem = new MenuItem("Quit NetTrack");
                quitItem.addActionListener(e -> shutdown(ctx));

                menu.add(openItem);
                menu.addSeparator();
                menu.add(quitItem);

                TrayIcon icon = new TrayIcon(trayImg, "NetTrack", menu);
                icon.setImageAutoSize(true);
                icon.addActionListener(e -> openDesktopWindow(url));
                tray.add(icon);
                return;
            } catch (Exception e) {
                log.warn("Failed to register system tray icon: {}", e.getMessage());
            }
        }
    }

    private static void shutdown(ConfigurableApplicationContext ctx) {
        if (appWindowProcess != null && appWindowProcess.isAlive()) {
            try {
                appWindowProcess.destroy();
            } catch (Exception ignored) {
            }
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
