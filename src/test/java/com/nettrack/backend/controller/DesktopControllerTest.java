package com.nettrack.backend.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DesktopController.class)
@TestPropertySource(properties = "nettrack.monitoring.enabled=false")
class DesktopControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /api/desktop/mini-bar returns visibility status")
    void testGetMiniBarStatus() throws Exception {
        mockMvc.perform(get("/api/desktop/mini-bar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visible").isBoolean());
    }

    @Test
    @DisplayName("GET /api/desktop/startup returns startup status, minibar only flag, and desktop visibility")
    void testGetStartupStatus() throws Exception {
        mockMvc.perform(get("/api/desktop/startup"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startWithWindows").isBoolean())
                .andExpect(jsonPath("$.miniBarOnlyMode").isBoolean())
                .andExpect(jsonPath("$.desktopVisible").isBoolean());
    }

    @Test
    @DisplayName("POST /api/desktop/focus succeeds without error")
    void testFocusWindow() throws Exception {
        mockMvc.perform(post("/api/desktop/focus"))
                .andExpect(status().isOk());
    }
}
