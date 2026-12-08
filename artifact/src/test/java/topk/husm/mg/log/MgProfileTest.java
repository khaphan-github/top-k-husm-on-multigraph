package topk.husm.mg.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MgProfileTest {

    @BeforeEach
    void start() {
        MgProfile.setMode(MgProfile.Mode.FULL);
        MgProfile.reset();
    }

    @AfterEach
    void stop() {
        MgProfile.setMode(MgProfile.Mode.OFF);
        MgProfile.reset();
    }

    private static void span(String phase, int work) {
        MgProfile.begin();
        long sink = 0;
        for (int i = 0; i < work; i++) sink += i * (long) i;
        assertTrue(sink >= 0);
        MgProfile.end(phase);
    }

    /** Phases of a realistic run: {@code mine} encloses {@code expand}, which encloses {@code eval/*}. */
    private static void simulateRun() {
        MgProfile.begin();
        span("mine/roots", 200_000);
        for (int i = 0; i < 3; i++) {
            MgProfile.begin();
            span("expand/extensions", 100_000);
            span("expand/evaluate", 100_000);
            MgProfile.end("expand");
        }
        span("eval/occurrences", 50_000);
        MgProfile.end("mine");
    }

    private static String totalLine(String report) {
        String[] lines = report.split("\\R");
        return lines[lines.length - 1];
    }

    @Test
    void totalComesFromMinePhaseAndIsNotDoubleCounted() {
        simulateRun();
        List<MgProfile.Phase> phases = MgProfile.phases();
        MgProfile.Phase mine = phases.stream().filter(p -> p.phase().equals("mine")).findFirst().orElseThrow();
        double sumOfTopLevel = phases.stream()
                .filter(p -> !p.phase().contains("/") || p.phase().equals("expand"))
                .mapToDouble(MgProfile.Phase::wallMs).sum();

        String[] tokens = totalLine(MgProfile.report()).trim().split("\\s+");
        // TOTAL (outermost) <wall> 100.0% <cpu>
        assertEquals("TOTAL", tokens[0]);
        assertEquals(String.format(Locale.ROOT, "%.2f", mine.wallMs()), tokens[2]);
        assertEquals(String.format(Locale.ROOT, "%.2f", mine.cpuMs()), tokens[4]);
        assertTrue(sumOfTopLevel > mine.wallMs(), "summing top-level rows would overcount mine");
    }

    @Test
    void totalFallsBackToLongestTopLevelPhaseWithoutMine() {
        span("expand", 300_000);
        span("occ", 10_000);
        MgProfile.Phase expand = MgProfile.phases().stream()
                .filter(p -> p.phase().equals("expand")).findFirst().orElseThrow();
        String[] tokens = totalLine(MgProfile.report()).trim().split("\\s+");
        assertEquals(String.format(Locale.ROOT, "%.2f", expand.wallMs()), tokens[2]);
    }

    @Test
    void reportHasNoAllocationColumns() {
        simulateRun();
        String header = MgProfile.report().split("\\R")[0];
        assertFalse(header.contains("alloc"), header);
        assertTrue(header.contains("cpu_ms"), header);
    }

    @Test
    void allocModeIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> MgProfile.parse("alloc"));
        assertThrows(IllegalArgumentException.class, () -> MgProfile.parse("mem"));
    }

    @Test
    void parseAcceptsKnownModesAndBlankMeansUnset() {
        assertEquals(MgProfile.Mode.OFF, MgProfile.parse("off"));
        assertEquals(MgProfile.Mode.WALL, MgProfile.parse("wall"));
        assertEquals(MgProfile.Mode.FULL, MgProfile.parse("FULL"));
        assertNull(MgProfile.parse(" "));
    }
}
