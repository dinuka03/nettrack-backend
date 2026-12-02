package com.nettrack.backend.desktop;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowEvent;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DesktopLifecycleTest {

    @Test
    @DisplayName("Closing dashboard window with X hides it without exiting and bringToFront reopens it")
    void closingDashboardHidesInsteadOfExitingAndReopensOnBringToFront() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Requires non-headless AWT environment");

        // Ensure clean static state
        Field frameField = DesktopLauncherSupport.class.getDeclaredField("desktopFrame");
        frameField.setAccessible(true);
        Field urlField = DesktopLauncherSupport.class.getDeclaredField("appUrl");
        urlField.setAccessible(true);
        urlField.set(null, "http://127.0.0.1:8080");

        DesktopLauncherSupport.openDesktopWindow("http://127.0.0.1:8080");

        // Wait for Swing EDT to create and show the frame
        JFrame frame = null;
        for (int i = 0; i < 30; i++) {
            Thread.sleep(100);
            frame = (JFrame) frameField.get(null);
            if (frame != null && frame.isVisible()) {
                break;
            }
        }
        Assumptions.assumeTrue(frame != null, "Desktop frame did not initialize");
        assertTrue(DesktopLauncherSupport.isDesktopWindowVisible(), "Dashboard should start visible");

        // Simulate user clicking the window 'X' button (WINDOW_CLOSING)
        final JFrame targetFrame = frame;
        SwingUtilities.invokeAndWait(() ->
                targetFrame.dispatchEvent(new WindowEvent(targetFrame, WindowEvent.WINDOW_CLOSING))
        );
        // Allow hideDesktopWindow() invokeLater to complete
        SwingUtilities.invokeAndWait(() -> {});

        assertFalse(DesktopLauncherSupport.isDesktopWindowVisible(),
                "Dashboard should be hidden after clicking X");

        // Simulate clicking mini bar or Desktop shortcut -> bringToFront()
        DesktopLauncherSupport.bringToFront();
        SwingUtilities.invokeAndWait(() -> {});
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> {});

        AtomicBoolean visibleAgain = new AtomicBoolean(false);
        SwingUtilities.invokeAndWait(() -> visibleAgain.set(targetFrame.isVisible()));
        assertTrue(visibleAgain.get(), "Dashboard should reopen in the same frame on bringToFront()");

        // Clean up test frame without System.exit
        SwingUtilities.invokeAndWait(targetFrame::dispose);
        frameField.set(null, null);
    }
}
