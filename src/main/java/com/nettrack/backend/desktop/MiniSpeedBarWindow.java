package com.nettrack.backend.desktop;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Locale;

/**
 * Compact, borderless, always-on-top mini speed bar positioned directly above
 * the Windows taskbar near the weather widget area.
 * Displays real-time download and upload transfer rates in a single row:
 * {@code ↓ 141.8 KB/s   ↑ 7.4 KB/s}.
 */
public class MiniSpeedBarWindow extends JWindow {

    private final JLabel downLabel;
    private final JLabel upLabel;
    private final JLabel statusDot;
    private boolean isVisiblePreference = true;

    public MiniSpeedBarWindow() {
        setAlwaysOnTop(true);
        setFocusableWindowState(false);
        setType(Type.UTILITY);

        JPanel content = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4)) {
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
        positionAboveTaskbar();

        // Left-click brings main window to front; right-click opens contextual menu
        MouseAdapter mouseHandler = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    showPopupMenu(e);
                } else if (SwingUtilities.isLeftMouseButton(e)) {
                    DesktopLauncherSupport.bringToFront();
                }
            }
        };
        content.addMouseListener(mouseHandler);
        downLabel.addMouseListener(mouseHandler);
        upLabel.addMouseListener(mouseHandler);
        statusDot.addMouseListener(mouseHandler);
    }

    public void positionAboveTaskbar() {
        try {
            GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
            GraphicsConfiguration gc = ge.getDefaultScreenDevice().getDefaultConfiguration();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            Rectangle bounds = gc.getBounds();

            int width = Math.max(220, getPreferredSize().width);
            int height = Math.max(30, getPreferredSize().height);
            setSize(width, height);

            // Position 16px from left screen edge and 8px above taskbar
            int x = insets.left + 16;
            int y = bounds.height - insets.bottom - height - 8;
            setLocation(x, y);
        } catch (Exception ignored) {
            setLocation(20, 600);
        }
    }

    private void showPopupMenu(MouseEvent e) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem openItem = new JMenuItem("Open NetTrack");
        openItem.addActionListener(ev -> DesktopLauncherSupport.bringToFront());

        JMenuItem hideItem = new JMenuItem("Hide Mini Bar");
        hideItem.addActionListener(ev -> setMiniBarVisible(false));

        menu.add(openItem);
        menu.addSeparator();
        menu.add(hideItem);
        menu.show(e.getComponent(), e.getX(), e.getY());
    }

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

    public void updateRates(double rxBytesPerSec, double txBytesPerSec, boolean isReady) {
        SwingUtilities.invokeLater(() -> {
            downLabel.setText("↓ " + formatRate(rxBytesPerSec));
            upLabel.setText("↑ " + formatRate(txBytesPerSec));
            statusDot.setForeground(isReady ? new Color(52, 211, 153) : new Color(251, 191, 36));
            pack();
            positionAboveTaskbar();
        });
    }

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
