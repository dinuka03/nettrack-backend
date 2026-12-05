package com.nettrack.backend.service;

import com.nettrack.backend.model.AppUsage;
import com.nettrack.backend.repository.NetworkAppUsageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NetworkAppUsageServiceTest {

    private WindowsAppAttributionReader reader;
    private NetworkAppUsageRepository repository;
    private NetworkAppUsageService service;

    @BeforeEach
    void setUp() {
        reader = Mockito.mock(WindowsAppAttributionReader.class);
        repository = Mockito.mock(NetworkAppUsageRepository.class);
        service = new NetworkAppUsageService(reader, repository);
    }

    @Test
    void returnsEmptyForNullOrBlankConnection() {
        var res1 = service.getAppBreakdownForConnection(null, "TODAY", "2026-11-29", Instant.now(), Instant.now(), 100, 50, 50);
        var res2 = service.getAppBreakdownForConnection("  ", "TODAY", "2026-11-29", Instant.now(), Instant.now(), 100, 50, 50);

        assertTrue(res1.isEmpty());
        assertTrue(res2.isEmpty());
    }

    @Test
    void savesAndCalculatesUnattributedRemainderWhenLiveReaderReturnsData() {
        when(reader.isWindows()).thenReturn(true);
        when(reader.readAppUsages(eq("Redmi13C"), any(), any())).thenReturn(List.of(
                new AppUsage("Brave Browser", "Browsers", 300, 200, 500),
                new AppUsage("Microsoft Edge", "Browsers", 200, 100, 300)
        ));

        // Aggregate total is 2000 bytes (rx 1200, tx 800), apps total is 800 bytes
        var result = service.getAppBreakdownForConnection(
                "Redmi13C", "TODAY", "2026-11-29",
                Instant.now().minusSeconds(3600), Instant.now(),
                2000, 1200, 800
        );

        assertFalse(result.isEmpty());
        assertEquals(3, result.size());
        assertEquals("Unattributed Traffic", result.get(0).appName());
        assertEquals(1200, result.get(0).totalBytes());
        assertEquals("Brave Browser", result.get(1).appName());
        assertEquals(500, result.get(1).totalBytes());
        assertEquals("Microsoft Edge", result.get(2).appName());
        assertEquals(300, result.get(2).totalBytes());

        verify(repository).saveAll(eq("Redmi13C"), eq("TODAY"), eq("2026-11-29"), any(), any(Long.class));
    }

    @Test
    void fallsBackToRepositoryWhenReaderReturnsEmpty() {
        when(reader.isWindows()).thenReturn(false);
        when(repository.findByConnectionAndPeriod("Redmi13C", "TODAY", "2026-11-29")).thenReturn(List.of(
                new AppUsage("Brave Browser", "Browsers", 500, 500, 1000)
        ));

        var result = service.getAppBreakdownForConnection(
                "Redmi13C", "TODAY", "2026-11-29",
                Instant.now().minusSeconds(3600), Instant.now(),
                1000, 500, 500
        );

        assertEquals(1, result.size());
        assertEquals("Brave Browser", result.get(0).appName());
        assertEquals(1000, result.get(0).totalBytes());
    }
}
