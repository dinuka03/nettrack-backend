package com.nettrack.backend.controller;

import com.nettrack.backend.desktop.DesktopLauncherSupport;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Controller to handle desktop management requests like window focus and mini speed bar toggle.
 */
@RestController
public class DesktopController {

    @PostMapping("/api/desktop/focus")
    public ResponseEntity<Void> focusWindow() {
        DesktopLauncherSupport.bringToFront();
        return ResponseEntity.ok().build();
    }

    @PostMapping("/api/desktop/mini-bar/toggle")
    public ResponseEntity<Map<String, Boolean>> toggleMiniBar() {
        boolean visible = DesktopLauncherSupport.toggleMiniBar();
        return ResponseEntity.ok(Map.of("visible", visible));
    }

    @GetMapping("/api/desktop/mini-bar")
    public ResponseEntity<Map<String, Boolean>> getMiniBarStatus() {
        return ResponseEntity.ok(Map.of("visible", DesktopLauncherSupport.isMiniBarVisible()));
    }
}
