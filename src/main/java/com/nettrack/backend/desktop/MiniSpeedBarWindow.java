package com.nettrack.backend.desktop;

import javax.swing.BorderFactory;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.ItemEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;
import java.util.prefs.Preferences;

/**
 * Compact, borderless, always-on-top mini speed bar.
 * <p>
 * Features:
 * <ul>
 *   <li>Displays live ↓ / ↑ transfer rates in Consolas (cyan / violet).</li>
 *   <li>Left-click (without dragging) brings the main NetTrack window to front.</li>
 *   <li>Left-drag moves the bar when Position Lock is off.</li>
 *   <li>Right-click opens a context menu with Position Lock toggle, Open NetTrack,
 *       and Hide Mini Bar items.</li>
 *   <li>Position and lock state are persisted via {@link Preferences} and restored
 *       on next launch. If the saved position is off-screen the bar falls back to
 *       the default bottom-left-above-taskbar location.</li>
 * </ul>
 */
public class MiniSpeedBarWindow extends JWindow {

    // ── Preferences ────────────────────────────────────────────────────────────
    private static final Preferences PREFS =
            Preferences.userRoot().node("nettrack/minibar");
    private static final String PREF_X      = "bar.x";
    private static final String PREF_Y      = "bar.y";
    private static final String PREF_LOCKED = "locked";

    // ── Drag state ─────────────────────────────────────────────────────────────
    /** Pixel threshold below which a press-release is treated as a click. */
    private static final int DRAG_THRESHOLD = 5;
    private Point dragOffset      = null;   // cursor offset inside the window at press
    private Point dragStartScreen = null;   // cursor screen position at press

    // ── UI components ──────────────────────────────────────────────────────────
    private final JPanel content;
    private final JLabel downLabel;
    private final JLabel upLabel;
    private final JLabel statusDot;

    // ── State ──────────────────────────────────────────────────────────────────
    private boolean isVisiblePreference = true;
    private boolean positionLocked      = false;

    // ───────────────────────────────────────────────────────────────────────────
    public MiniSpeedBarWindow() {
        setAlwaysOnTop(true);
        setFocusableWindowState(false);
        setType(Type.UTILITY);

        content = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                // Dark slate background with high opacity
                g2.setColor(new Color(15, 23, 42, 245));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                // Subtle card border
                g2.setColor(new Color(51, 65, 85));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
                g2.dispose();
            }
        };
        content.setOpaque(false);
        content.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));

        statusDot = new JLabel("●");
        statusDot.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 10));
        statusDot.setForeground(new Color(52, 211, 153)); // green

        downLabel = new JLabel("↓ 0 B/s");
        downLabel.setFont(new Font("Consolas", Font.BOLD, 12));
        downLabel.setForeground(new Color(56, 189, 248)); // cyan

        upLabel = new JLabel("↑ 0 B/s");
        upLabel.setFont(new Font("Consolas", Font.BOLD, 12));
        upLabel.setForeground(new Color(129, 140, 248)); // violet

        content.add(statusDot);
        content.add(downLabel);
        content.add(upLabel);

        setContentPane(content);
        setBackground(new Color(0, 0, 0, 0));
        pack();

        // Set default position first; loadPositionFromPrefs() may override it.
        positionAboveTaskbar();
        loadPositionFromPrefs();

        // Combined drag + click + right-click handler attached to all child components.
        MouseAdapter handler = buildMouseHandler();
        content.addMouseListener(handler);
        content.addMouseMotionListener(handler);
        downLabel.addMouseListener(handler);
        downLabel.addMouseMotionListener(handler);
        upLabel.addMouseListener(handler);
        upLabel.addMouseMotionListener(handler);
        statusDot.addMouseListener(handler);
        statusDot.addMouseMotionListener(handler);
    }

    // ── Mouse handler ──────────────────────────────────────────────────────────

    private MouseAdapter buildMouseHandler() {
        return new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) {
                    dragOffset      = e.getPoint();             // position inside the window
                    dragStartScreen = e.getLocationOnScreen();  // absolute screen position
                }
                if (SwingUtilities.isRightMouseButton(e)) {
                    showPopupMenu(e);
                }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (positionLocked || dragOffset == null || dragStartScreen == null) return;

                Point now = e.getLocationOnScreen();
                int dx = Math.abs(now.x - dragStartScreen.x);
                int dy = Math.abs(now.y - dragStartScreen.y);
                if (dx > DRAG_THRESHOLD || dy > DRAG_THRESHOLD) {
                    setLocation(now.x - dragOffset.x, now.y - dragOffset.y);
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (dragOffset == null || dragStartScreen == null) return;

                Point now = e.getLocationOnScreen();
                int dx = Math.abs(now.x - dragStartScreen.x);
                int dy = Math.abs(now.y - dragStartScreen.y);

                if (dx <= DRAG_THRESHOLD && dy <= DRAG_THRESHOLD) {
                    // Treated as a click — bring the main window to front.
                    DesktopLauncherSupport.bringToFront();
                } else if (!positionLocked) {
                    // Drag ended — save new position.
                    savePositionToPrefs();
                }

                dragOffset      = null;
                dragStartScreen = null;
            }
        };
    }

    // ── Context menu ───────────────────────────────────────────────────────────

    private void showPopupMenu(MouseEvent e) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem openItem = new JMenuItem("Open NetTrack");
        openItem.addActionListener(ev -> DesktopLauncherSupport.bringToFront());

        JCheckBoxMenuItem lockItem = new JCheckBoxMenuItem("Position Lock", positionLocked);
        lockItem.addItemListener(ev -> {
            positionLocked = (ev.getStateChange() == ItemEvent.SELECTED);
            PREFS.putBoolean(PREF_LOCKED, positionLocked);
        });

        JMenuItem hideItem = new JMenuItem("Hide Mini Bar");
        hideItem.addActionListener(ev -> setMiniBarVisible(false));

        menu.add(openItem);
        menu.add(lockItem);
        menu.add(new JSeparator());
        menu.add(hideItem);
        menu.show(e.getComponent(), e.getX(), e.getY());
    }

    // ── Position helpers ───────────────────────────────────────────────────────

    /**
     * Positions the bar 16 px from the left and 8 px above the Windows taskbar
     * (default / fallback location).
     */
    public void positionAboveTaskbar() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsConfiguration gc = ge.getDefaultScreenDevice().getDefaultConfiguration();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            Rectangle bounds = gc.getBounds();

            int width  = Math.max(220, getPreferredSize().width);
            int height = Math.max(30,  getPreferredSize().height);
            setSize(width, height);

            int x = insets.left + 16;
            int y = bounds.height - insets.bottom - height - 8;
            setLocation(x, y);
        } catch (Exception ignored) {
            setLocation(20, 600);
        }
    }

    /**
     * Loads the saved position and lock state from {@link Preferences}.
     * Falls back to the current (default) position when no saved position exists
     * or the saved position is entirely off-screen on every connected display.
     */
    private void loadPositionFromPrefs() {
        positionLocked = PREFS.getBoolean(PREF_LOCKED, false);

        int savedX = PREFS.getInt(PREF_X, Integer.MIN_VALUE);
        int savedY = PREFS.getInt(PREF_Y, Integer.MIN_VALUE);
        if (savedX == Integer.MIN_VALUE || savedY == Integer.MIN_VALUE) {
            return; // no saved position — keep default
        }

        // Validate: ensure at least a 20×20 portion of the bar is visible on some screen.
        int w = getWidth();
        int h = getHeight();
        boolean onScreen = false;
        for (GraphicsDevice gd : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            Rectangle sb = gd.getDefaultConfiguration().getBounds();
            Rectangle barRect = new Rectangle(savedX, savedY, Math.max(w, 20), Math.max(h, 20));
            Rectangle overlap = sb.intersection(barRect);
            if (overlap.width >= 20 && overlap.height >= 20) {
                onScreen = true;
                break;
            }
        }

        if (onScreen) {
            setLocation(savedX, savedY);
        }
        // else: keep the positionAboveTaskbar() location already set in the constructor
    }

    private void savePositionToPrefs() {
        Point loc = getLocation();
        PREFS.putInt(PREF_X, loc.x);
        PREFS.putInt(PREF_Y, loc.y);
    }

    // ── Public API ─────────────────────────────────────────────────────────────

    public void setMiniBarVisible(boolean visible) {
        this.isVisiblePreference = visible;
        SwingUtilities.invokeLater(() -> setVisible(visible));
    }

    public boolean isMiniBarVisible() {
        return isVisiblePreference && isVisible();
    }

    public boolean toggleMiniBar() {
        boolean newState = !isMiniBarVisible();
        setMiniBarVisible(newState);
        return newState;
    }

    public boolean isPositionLocked() {
        return positionLocked;
    }

    public void updateRates(double rxBytesPerSec, double txBytesPerSec, boolean isReady) {
        SwingUtilities.invokeLater(() -> {
            downLabel.setText("↓ " + formatRate(rxBytesPerSec));
            upLabel.setText("↑ " + formatRate(txBytesPerSec));
            statusDot.setForeground(isReady ? new Color(52, 211, 153) : new Color(251, 191, 36));
            pack();
            // Only reposition automatically when the window hasn't been moved by the user.
            // We detect this by checking if a saved position exists in prefs.
            int savedX = PREFS.getInt(PREF_X, Integer.MIN_VALUE);
            if (savedX == Integer.MIN_VALUE) {
                positionAboveTaskbar();
            }
        });
    }

    // ── Static helpers ─────────────────────────────────────────────────────────

    public static String formatRate(double bytesPerSecond) {
        if (Double.isNaN(bytesPerSecond) || bytesPerSecond < 0) {
            return "—";
        }
        if (bytesPerSecond < 1024.0) {
            return String.format(Locale.US, "%.0f B/s", bytesPerSecond);
        } else if (bytesPerSecond < 1024.0 * 1024.0) {
            return String.format(Locale.US, "%.1f KB/s", bytesPerSecond / 1024.0);
        } else if (bytesPerSecond < 1024.0 * 1024.0 * 1024.0) {
            return String.format(Locale.US, "%.1f MB/s", bytesPerSecond / (1024.0 * 1024.0));
        } else {
            return String.format(Locale.US, "%.2f GB/s", bytesPerSecond / (1024.0 * 1024.0 * 1024.0));
        }
    }
}
