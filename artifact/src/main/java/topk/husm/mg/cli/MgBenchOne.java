package topk.husm.mg.cli;

import topk.husm.mg.graph.MgGraphLoader;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.graph.VertexLabelMode;
import topk.husm.mg.log.MgLog;
import topk.husm.mg.log.MgProfile;
import topk.husm.mg.bound.MgBoundType;
import topk.husm.mg.mining.MgHUSM;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Path;
import java.util.Locale;

/**
 * One config per JVM, one JSON result line. Measures CPU time, wall time and the SPMF-style
 * sampled peak heap ({@link MemLoggerSampler}) and the bytes allocated by the mining thread
 * around {@link MgHUSM#mine} (graph loading excluded); warmup/repeats report medians.
 * Allocation is a running total (freed objects included), not a footprint. Use
 * {@code --warmup 0 --repeats 1} for expensive configs.
 */
public final class MgBenchOne {

    /** Sampling interval used when {@code --mem-logger-ms} is absent. */
    static final long DEFAULT_MEM_LOGGER_MS = 10;

    public static void main(String[] args) throws Exception {
        CliOptions opt = CliOptions.parse(args);
        opt.rejectRemoved();
        CliLogging.apply(opt.values());
        MgRunConfig rc = MgRunConfig.of(opt);
        String dataset = rc.dataset();
        Path edgesFile = rc.edgesFile();
        // K is recorded as requested, even when the search runs without Top-K.
        int k = opt.intValue("--K", 10);
        int mer = rc.mer();
        int nlabels = rc.nlabels();
        VertexLabelMode labelMode = rc.labelMode();
        long seed = rc.seed();
        int warmup = opt.intValue("--warmup", 3);
        int repeats = opt.intValue("--repeats", 5);
        int maxMultiplicity = rc.maxMultiplicity();
        int maxVertices = rc.maxVertices();
        boolean prune = rc.prune();
        long memLoggerMs = memLoggerMs(opt);
        String wdist = rc.weight();
        MgBoundType boundType = rc.boundType();
        boolean incrementalDomains = rc.incrementalDomains();
        boolean enableTopK = rc.enableTopK();
        double minUtil = rc.minUtil();
        Path reportFile = MgReport.requested(opt.values())
                ? MgReport.resolve(opt.values(), "mg-bench", dataset) : null;

        MultiGraph g = MgGraphLoader.build(edgesFile, nlabels, seed, wdist, labelMode);
        MgLog.debug("bench: dataset=%s edgesFile=%s K=%d enableTopK=%s minUtil=%.4f mer=%d"
                        + " nlabels=%d labelMode=%s seed=%d wdist=%s useBound=%s"
                        + " incrementalDomains=%s prune=%s maxM=%d maxV=%d warmup=%d repeats=%d"
                        + " memLoggerMs=%d",
                dataset, edgesFile, k, enableTopK, minUtil, mer, nlabels, labelMode, seed,
                wdist, boundType, incrementalDomains, prune, maxMultiplicity, maxVertices, warmup,
                repeats, memLoggerMs);
        // no pattern-size cap by default
        MgHUSM.Config cfg = new MgHUSM.Config(k, mer, prune, false,
                maxMultiplicity, maxVertices, boundType, incrementalDomains, enableTopK, minUtil);

        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        // HotSpot extension; mining is single-threaded, so one thread's count is the total.
        com.sun.management.ThreadMXBean allocationBean =
                (com.sun.management.ThreadMXBean) bean;

        MgHUSM.Result last = null;
        double[] cpuMsAll = new double[repeats];
        double[] wallMsAll = new double[repeats];
        long[] memLoggerPeakAll = new long[repeats];
        long[] memLoggerSamplesAll = new long[repeats];
        long[] memLiveAll = new long[repeats];
        long[] allocatedAll = new long[repeats];
        for (int i = 0; i < warmup + repeats; i++) {
            long cpuBefore = bean.getCurrentThreadCpuTime(); // ns
            long wallBefore = System.nanoTime();
            MemLoggerSampler memLogger = memLoggerMs > 0 ? new MemLoggerSampler(memLoggerMs) : null;
            if (memLogger != null) memLogger.start();
            // Per-run table: without this the --profile counters would accumulate over
            // warmup + repeats and report sums instead of one mining run.
            if (MgProfile.isEnabled()) MgProfile.reset();
            long allocatedBefore = allocationBean.getCurrentThreadAllocatedBytes();
            MgHUSM.Result res = MgHUSM.mine(g, cfg);
            long allocated = allocationBean.getCurrentThreadAllocatedBytes() - allocatedBefore;
            long memLoggerPeak = 0;
            long memLoggerSamples = 0;
            if (memLogger != null) {
                memLoggerPeak = memLogger.stop();
                memLoggerSamples = memLogger.samples();
            }
            long cpuAfter = bean.getCurrentThreadCpuTime();
            long wallAfter = System.nanoTime();
            last = res;
            if (i >= warmup) {
                int r = i - warmup;
                cpuMsAll[r] = (cpuAfter - cpuBefore) / 1e6;
                wallMsAll[r] = (wallAfter - wallBefore) / 1e6;
                memLoggerPeakAll[r] = memLoggerPeak;
                memLoggerSamplesAll[r] = memLoggerSamples;
                allocatedAll[r] = allocated;
                // Live set after a full GC, taken AFTER the timed section (cpu/wall already
                // captured). Unlike the sampled peak it does not depend on where the GC
                // happened to run, and the GC also clears the heap before the next repeat.
                memLiveAll[r] = liveHeapBytesAfterGc();
                MgLog.debug("iteration %d/%d: cpu=%.1fms wall=%.1fms memLoggerPeak=%d"
                                + " memLoggerSamples=%d"
                                + " evaluated=%d expanded=%d pruned=%d theta=%.4f",
                        r + 1, repeats, cpuMsAll[r], wallMsAll[r], memLoggerPeakAll[r],
                        memLoggerSamplesAll[r], res.stats.evaluated, res.stats.expanded,
                        res.stats.pruned, res.stats.finalThreshold);
            }
        }

        double cpuMs = median(cpuMsAll);
        double wallMs = median(wallMsAll);
        // Same aggregation as every other metric: median over the measured repeats.
        // (Taking the max here made mem_logger_mb an extreme-order statistic that only
        // grows with the number of samples, which is why it drifted between runs.)
        long memLoggerPeak = medianLong(memLoggerPeakAll);
        long memLoggerSamples = medianLong(memLoggerSamplesAll);
        long memLive = medianLong(memLiveAll);
        long allocated = medianLong(allocatedAll);

        String json = String.format(Locale.ROOT,
                "{\"dataset\":\"%s\",\"K\":%d,\"enable_top_k\":%s,\"min_util\":%.4f,\"mer\":%d,\"nlabels\":%d,\"wdist\":\"%s\",\"label_mode\":\"%s\",\"ieu_bound\":\"%s\",\"incremental_domains\":%s,\"max_m\":%d,\"max_v\":%d,\"evaluated\":%d,"
                        + "\"expanded\":%d,\"pruned\":%d,\"theta\":%.4f,\"cpu_ms\":%.2f,\"wall_ms\":%.2f,"
                        + "\"mem_logger_peak_bytes\":%d,\"mem_logger_interval_ms\":%d,\"mem_logger_samples\":%d,"
                        + "\"mem_live_bytes\":%d,\"allocated_bytes\":%d,"
                        + "\"warmup\":%d,\"repeats\":%d}",
                dataset, k, enableTopK, minUtil, mer, nlabels, wdist, labelMode, boundType,
                incrementalDomains, maxMultiplicity, maxVertices,
                last.stats.evaluated, last.stats.expanded, last.stats.pruned,
                last.stats.finalThreshold,
                cpuMs, wallMs,
                memLoggerPeak, memLoggerMs, memLoggerSamples, memLive, allocated,
                warmup, repeats);
        System.out.println(json);
        if (reportFile != null) {
            MgReport.write(reportFile, json + System.lineSeparator());
            System.err.printf(Locale.ROOT, "report written: %s%n",
                    reportFile.toAbsolutePath().normalize());
        }
    }

    private static double median(double[] a) {
        double[] s = a.clone();
        java.util.Arrays.sort(s);
        return s[s.length / 2];
    }

    private static long medianLong(long[] a) {
        long[] s = a.clone();
        java.util.Arrays.sort(s);
        return s[s.length / 2];
    }

    /** Heap in use after a full GC: the live set, not the garbage-inclusive sampled peak. */
    private static long liveHeapBytesAfterGc() {
        Runtime rt = Runtime.getRuntime();
        System.gc();
        return rt.totalMemory() - rt.freeMemory();
    }

    /**
     * SPMF-style sampler interval. Default 10 ms so every run reports memory; {@code 0} turns
     * the sampler off; bare {@code --mem-logger} also means 10 ms.
     */
    private static long memLoggerMs(CliOptions opt) {
        String value = opt.value("--mem-logger-ms");
        if (value == null && opt.has("--mem-logger")) value = "10";
        if (value == null) return DEFAULT_MEM_LOGGER_MS;
        if (value.equals("true")) return DEFAULT_MEM_LOGGER_MS;
        return Math.max(0, Long.parseLong(value));
    }
}
