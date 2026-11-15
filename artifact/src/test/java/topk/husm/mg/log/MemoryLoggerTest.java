package topk.husm.mg.log;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryLoggerTest {

    @Test
    void convertsBytesToSupportedUnits() {
        long mib = MemoryLogger.BYTES_PER_MB;
        assertEquals(1024L, MemoryLogger.convertBytes(1024L, MemoryLogger.MemoryUnit.BYTES));
        assertEquals(1.0, MemoryLogger.convertBytes(1024L, MemoryLogger.MemoryUnit.KB));
        assertEquals(1.0, MemoryLogger.convertBytes(mib, MemoryLogger.MemoryUnit.MB));
        assertEquals(1.0, MemoryLogger.convertBytes(MemoryLogger.BYTES_PER_GB,
                MemoryLogger.MemoryUnit.GB));
        assertEquals(1.0, MemoryLogger.convertBytes(MemoryLogger.BYTES_PER_TB,
                MemoryLogger.MemoryUnit.TB));
    }

    @Test
    void formatsBytesWithAutomaticUnit() {
        assertEquals("512 B", MemoryLogger.formatBytes(512));
        assertEquals("1.50 KB", MemoryLogger.formatBytes(1536));
        assertEquals("1.50 MB", MemoryLogger.formatBytes(MemoryLogger.BYTES_PER_MB
                + MemoryLogger.BYTES_PER_MB / 2));
        assertEquals("2.00 GB", MemoryLogger.formatBytes(2 * MemoryLogger.BYTES_PER_GB));
    }

    @Test
    void formatsExplicitUnit() {
        assertEquals("1024 B", MemoryLogger.formatMemory(1024, MemoryLogger.MemoryUnit.BYTES));
        assertEquals("1.25 MB", MemoryLogger.formatMemory(1.25, MemoryLogger.MemoryUnit.MB));
    }

    @Test
    void checkMemoryNeverLowersRecordedPeakAndResetClearsIt() {
        MemoryLogger logger = MemoryLogger.getInstance();
        assertNotNull(logger);
        logger.reset();
        assertEquals(0, logger.getMaxMemory());
        logger.checkMemory();
        double first = logger.getMaxMemory();
        assertTrue(first >= 0);
        logger.checkMemory();
        assertTrue(logger.getMaxMemory() >= first);
        logger.reset();
        assertEquals(0, logger.getMaxMemory());
    }

    @Test
    void reportsCurrentAndPeakHeapAsNonNegativeValues() {
        assertTrue(MemoryLogger.getCurrentMemoryBytes() > 0);
        assertTrue(MemoryLogger.getCurrentMemory(MemoryLogger.MemoryUnit.MB) > 0);
        assertTrue(MemoryLogger.getPeakHeapUsage() >= 0);
        assertTrue(MemoryLogger.getPeakHeapUsage(MemoryLogger.MemoryUnit.BYTES) >= 0);
        assertNotNull(MemoryLogger.getMemoryStats());
        assertTrue(MemoryLogger.getMemoryStats().contains("Peak Heap"));
    }
}
