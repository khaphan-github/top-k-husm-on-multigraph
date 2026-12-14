package topk.husm.mg.mining;

import topk.husm.mg.dfs.MgDFSCode;

import java.util.List;
import java.util.PriorityQueue;

/**
 * Top-K bookkeeping for {@link MgHUSM}: a min-heap of the K largest utilities (the dynamic
 * threshold) plus the retained candidate patterns. With Top-K disabled the threshold is just
 * {@code minUtil}.
 */
public final class MgTopK {

    /** Retained entries are compacted once they exceed {@code 4*k + 64}. */
    private static final int COMPACT_FACTOR = 4;
    private static final int COMPACT_SLACK = 64;

    /** One retained Top-K entry. */
    public record Entry(double utility, MgDFSCode dfsCode) {
    }

    private final int k;
    private final boolean enabled;
    private final double minUtil;
    private final PriorityQueue<Double> heap = new PriorityQueue<>();
    private final List<Entry> entries;

    MgTopK(int k, boolean enabled, double minUtil, List<Entry> entries) {
        this.k = k;
        this.enabled = enabled;
        this.minUtil = minUtil;
        this.entries = entries;
    }

    /** max(Top-K threshold, minUtil); just minUtil until K utilities have been seen. */
    double threshold() {
        return enabled && heap.size() >= k ? Math.max(minUtil, heap.peek()) : minUtil;
    }

    int heapSize() {
        return heap.size();
    }

    /** Registers a supported pattern that meets minUtil; retains it when it reaches theta. */
    void offer(double utility, MgDFSCode dfsCode, boolean retain) {
        if (enabled) {
            heap.add(utility);
            if (heap.size() > k) heap.poll();
        }
        if (retain && utility > 0 && utility >= threshold()) {
            entries.add(new Entry(utility, dfsCode));
            if (entries.size() > COMPACT_FACTOR * k + COMPACT_SLACK) dropBelowThreshold();
        }
    }

    /** Drops retained entries the threshold has since overtaken (no-op without Top-K). */
    void dropBelowThreshold() {
        if (!enabled) return;
        double theta = threshold();
        entries.removeIf(entry -> entry.utility() < theta);
    }
}
