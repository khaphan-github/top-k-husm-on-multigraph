package topk.husm.mg.cli;

import topk.husm.mg.log.MemoryLogger;
import topk.husm.mg.log.MgLog;

/**
 * SPMF-style peak heap sampler backed by {@link MemoryLogger}.
 *
 * <p>Same measurement convention as Philippe Fournier-Viger's SPMF
 * {@code ca.pfv.spmf.tools.MemoryLogger}:
 * {@code Runtime.totalMemory() - Runtime.freeMemory()} sampled periodically while the
 * algorithm runs, keeping the maximum. The sampling itself is delegated to the project's
 * {@link MemoryLogger}, so benchmark values, mining progress lines and the formatted memory
 * trace all share one definition.
 *
 * <p>This metric is <em>sampled</em> used heap (garbage included), not live set and not
 * allocation volume. It complements {@code MgBenchOne}'s JVM-maintained
 * {@code peak_heap_bytes} and exact {@code alloc_bytes}; do not mix the definitions in
 * a paper.
 *
 * <p>Sampling runs on a daemon thread and never calls {@code System.gc()}, so it can stay
 * enabled while timing. At TRACE level every sample is logged with its human-readable peak;
 * the end-of-run summary is logged at DEBUG.
 */
final class MemLoggerSampler implements Runnable {

    private final long intervalMs;
    private final MemoryLogger memory = MemoryLogger.getInstance();
    private volatile boolean running;
    private volatile long samples;
    private Thread thread;

    MemLoggerSampler(long intervalMs) {
        this.intervalMs = Math.max(1, intervalMs);
    }

    long intervalMs() {
        return intervalMs;
    }

    long peakBytes() {
        return Math.round(memory.getMaxMemory() * MemoryLogger.BYTES_PER_MB);
    }

    long samples() {
        return samples;
    }

    void start() {
        memory.reset();
        memory.checkMemory();
        samples = 1;
        if (MgLog.isTrace()) {
            MgLog.trace("memory sampler start: interval=%dms used=%s",
                    intervalMs, MemoryLogger.formatCurrentMemory());
        }
        running = true;
        thread = new Thread(this, "mem-logger-sampler");
        thread.setDaemon(true);
        thread.start();
    }

    /** Stops sampling, takes one final sample and returns the peak in bytes. */
    long stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        memory.checkMemory();
        samples++;
        long peak = peakBytes();
        if (MgLog.isDebug()) {
            MgLog.debug("memory sampler: peak=%s peakHeap=%s samples=%d interval=%dms",
                    MemoryLogger.formatBytes(peak), MemoryLogger.formatPeakHeapUsage(),
                    samples, intervalMs);
        }
        return peak;
    }

    @Override
    public void run() {
        while (running) {
            try {
                Thread.sleep(intervalMs);
            } catch (InterruptedException e) {
                return;
            }
            if (!running) return;
            memory.checkMemory();
            samples++;
            if (MgLog.isTrace()) {
                MgLog.trace("memory sample #%d: used=%s peak=%s",
                        samples, MemoryLogger.formatCurrentMemory(),
                        MemoryLogger.formatMemory(memory.getMaxMemory(),
                                MemoryLogger.MemoryUnit.MB));
            }
        }
    }
}
