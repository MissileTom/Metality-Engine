package dev.metality.mc263.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CheckReportTest {
    @Test
    void countsSlowFramesInsteadOfHidingThemInAnAverage() {
        CheckReport.Phase phase = new CheckReport.Phase("still");
        for (int i = 0; i < 99; i++) phase.add(10_000_000L);
        phase.add(1_010_000_000L);
        assertEquals("still: frames=100 seconds=2.0 averageFps=50.0 p50ms=10.00 p95ms=10.00 p99ms=10.00 slowestMs=1010.00 over33ms=1 over50ms=1",
                phase.summary());
    }

    @Test
    void anEmptyPhaseSaysSo() {
        assertEquals("moving: no frames measured", new CheckReport.Phase("moving").summary());
    }

    @Test
    void keepsPathsNamesAndAddressesOut() {
        String home = System.getProperty("user.home");
        CheckReport report = new CheckReport();
        report.put("gpu", "Apple A18 Pro");
        report.put("shaderPack", home + "/Games/My Pack");
        report.put("option", "server 100.64.1.2:25565");
        report.put("note", "line\nbreak " + System.getProperty("user.name"));
        String text = report.text(List.of());
        assertTrue(text.contains("gpu=Apple A18 Pro"), text);
        assertFalse(text.contains(home), text);
        assertFalse(text.contains("My Pack"), text);
        assertFalse(text.contains("100.64.1.2"), text);
        assertFalse(text.contains(System.getProperty("user.name")), text);
        assertEquals(4, text.lines().filter(l -> l.contains("=")).count(), text);
    }
}
