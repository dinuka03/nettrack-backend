package com.nettrack.backend.controller;

import com.nettrack.backend.desktop.DesktopLauncherSupport;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller to handle desktop management requests like window focus from subsequent process launches.
 */
@RestController
public class DesktopController {

    @PostMapping("/api/desktop/focus")
    public ResponseEntity<Void> focusWindow() {
        DesktopLauncherSupport.bringToFront();
        return ResponseEntity.ok().build();
    }
}
