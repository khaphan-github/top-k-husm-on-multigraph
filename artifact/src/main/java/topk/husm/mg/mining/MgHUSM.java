package topk.husm.mg.mining;

import topk.husm.mg.csp.CMNITable;
import topk.husm.mg.csp.MgOccurrences;
import topk.husm.mg.dfs.MgDFSCode;
import topk.husm.mg.dfs.MgEdgeTuple;
import topk.husm.mg.dfs.MgMinCode;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.graph.MultiGraph.SeedType;
import topk.husm.mg.log.MemoryLogger;
import topk.husm.mg.log.MgLog;
import topk.husm.mg.log.MgProfile;
import topk.husm.mg.mining.MgValueCompute.MgEval;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Static Top-K HUSM on an undirected multigraph (external-edge-utility model).
 * u(P) ranks the answer; IEU(P) prunes. Pattern size is uncapped by default,
 * and lowering maxM/maxV changes the result set.
 */
public final class MgHUSM {

    /** Slack for double rounding in bound-vs-theta comparisons. */
    private static final double BOUND_EPS = 1e-9;

    /** Emit a DEBUG progress line every this many evaluated patterns (verbose runs only). */
    private static final long PROGRESS_EVERY = 100_000L;

    /** {@code result.top} is compacted once it exceeds {@code 4*k + 64} entries. */
    private static final int TOP_COMPACT_FACTOR = 4;
    private static final int TOP_COMPACT_SLACK = 64;

    /** @param k Top-K size (unused when {@code enableTopK} is false); @param mer maximum edge
     *  radius of an occurrence; @param keepRows log all evaluated patterns (tests);
     *  @param maxMultiplicity max total edge multiplicity m(P); @param maxVertices max pattern
     *  vertices; @param boundType pruning bound; @param incrementalDomains reuse parent image
     *  tables; @param enableTopK keep only the K best patterns and prune against the dynamic
     *  threshold; when false, every pattern with {@code u >= minUtil} is kept; @param minUtil
     *  minimum utility (0 = none); with Top-K enabled it is an extra floor. */
    public record Config(int k, int mer, boolean prune, boolean keepRows,
                         int maxMultiplicity, int maxVertices,
                         MgBoundType boundType, boolean incrementalDomains, boolean enableTopK,
                         double minUtil) {
    }

    /** One evaluated pattern. {@code bound} is the selected IEU(P). */
    public record Row(double utility, MgDFSCode dfsCode, int multiplicity, int support,
                      double bound) {
    }

    /** One retained Top-K entry. */
    public record TopEntry(double utility, MgDFSCode dfsCode) {
    }

    /** Search counters; the first four are the original benchmark numbers, the rest are
     *  diagnostic (also reported by verbose logging). */
    public static final class Stats {
        public long evaluated;
        public long expanded;
        public long pruned;
        public double finalThreshold;
        /** Candidate extensions generated before min-code / cap filtering. */
        public long candidates;
        /** Candidates dropped because they are not a minimum DFS code. */
        public long rejectedNonMin;
        /** Candidates dropped by {@code maxM}/{@code maxV}. */
        public long rejectedCap;
        /** Evaluated patterns with CMNI = 0. */
        public long zeroSupport;
        /** Root patterns with s &gt; 0 that were expanded. */
        public long roots;
        /** Deepest DFS-code length reached. */
        public int maxDepth;
        /** Wall time of {@link MgHUSM#mine} in nanoseconds. */
        public long elapsedNanos;
    }

    public static final class Result {
        public final List<Row> rows = new ArrayList<>();
        public final List<TopEntry> top = new ArrayList<>();
        public final Stats stats = new Stats();
    }

    /** A candidate child: its DFS code plus the evaluation that decides whether to descend. */
    private record Candidate(MgDFSCode dfsCode, MgEval evaluation) {
    }

    private final MultiGraph graph;
    private final Config config;
    private final MgAlphabet alphabet;
    /** Min-heap of the K largest utilities seen so far. */
    private final PriorityQueue<Double> topKHeap = new PriorityQueue<>();
    private final Result result = new Result();
    private long nextProgressAt = PROGRESS_EVERY;

    private MgHUSM(MultiGraph graph, Config config) {
        this.graph = graph;
        this.config = config;
        this.alphabet = new MgAlphabet(graph.seedTypes());
    }

    public static Result mine(MultiGraph graph, Config config) {
        return new MgHUSM(graph, config).run();
    }

    /** Current threshold: max of the Top-K threshold and {@code minUtil}; 0 when neither is set. */
    private double currentThreshold() {
        double minUtilFloor = config.minUtil();
        return config.enableTopK() && topKHeap.size() >= config.k()
                ? Math.max(minUtilFloor, topKHeap.peek())
                : minUtilFloor;
    }

    /** True when a pattern utility reaches the configured minimum. */
    private boolean meetsMinUtil(double utility) {
        return utility + BOUND_EPS >= config.minUtil();
    }

    /** Stores one evaluated pattern in the rows and/or the Top-K structures. */
    private void recordPattern(MgDFSCode dfsCode, MgEval evaluation) {
        double utility = evaluation.utility();
        if (config.keepRows()) {
            result.rows.add(new Row(utility, dfsCode, evaluation.multiplicity(),
                    evaluation.support(), evaluation.bound(config.boundType())));
        }
        if (evaluation.support() > 0 && meetsMinUtil(utility)) {
            if (config.enableTopK()) {
                topKHeap.add(utility);
                if (topKHeap.size() > config.k()) topKHeap.poll();
            }
            if (!config.keepRows() && utility > 0 && utility >= currentThreshold()) {
                result.top.add(new TopEntry(utility, dfsCode));
                if (result.top.size() > TOP_COMPACT_FACTOR * config.k() + TOP_COMPACT_SLACK) {
                    dropEntriesBelowThreshold();
                }
            }
        }
    }

    /** Drops retained entries the Top-K threshold has since overtaken (no-op without Top-K). */
    private void dropEntriesBelowThreshold() {
        if (!config.enableTopK()) return;
        double threshold = currentThreshold();
        result.top.removeIf(entry -> entry.utility() < threshold);
    }

    /** True (and counted) when the code exceeds the maxM / maxV caps. */
    private boolean exceedsCap(MgDFSCode code) {
        if (code.multiplicity() <= config.maxMultiplicity()
                && code.nVertices() <= config.maxVertices()) {
            return false;
        }
        result.stats.rejectedCap++;
        if (MgLog.isTrace()) {
            MgLog.trace("  skip (cap): %s m=%d v=%d", code.key(), code.multiplicity(),
                    code.nVertices());
        }
        return true;
    }

    /** Evaluates one pattern, updates the counters and records it in the result. */
    private MgEval evaluateAndRecord(MgDFSCode code, CMNITable parentImages) {
        MgProfile.begin();
        MgEval evaluation = MgValueCompute.evaluate(graph, code, config.mer(), parentImages);
        MgProfile.end("expand/evaluate");
        result.stats.evaluated++;
        if (evaluation.support() == 0) result.stats.zeroSupport++;
        recordPattern(code, evaluation);
        if (MgLog.isTrace()) {
            MgLog.trace("  eval %s m=%d s=%d u=%.4f %s=%.4f theta=%.4f", code.key(),
                    evaluation.multiplicity(), evaluation.support(), evaluation.utility(),
                    config.boundType(), evaluation.bound(config.boundType()),
                    currentThreshold());
        }
        return evaluation;
    }

    /** True (and counted) when the pattern's bound is below the current threshold. */
    private boolean prunedByBound(Candidate candidate) {
        if (!config.prune()) return false;
        double bound = candidate.evaluation().bound(config.boundType());
        double threshold = currentThreshold();
        if (bound >= threshold - BOUND_EPS) return false;
        result.stats.pruned++;
        if (MgLog.isTrace()) {
            MgLog.trace("  prune %s: %s=%.4f < theta=%.4f", candidate.dfsCode().key(),
                    config.boundType(), bound, threshold);
        }
        return true;
    }

    private void expand(MgDFSCode dfsCode, MgEval evaluation, CMNITable inheritedImages) {
        MgProfile.begin();
        result.stats.expanded++;
        result.stats.maxDepth = Math.max(result.stats.maxDepth, dfsCode.size());
        if (MgLog.isTrace()) {
            MgLog.trace("expand depth=%d code=%s m=%d s=%d u=%.4f theta=%.4f", dfsCode.size(),
                    dfsCode.key(), evaluation.multiplicity(), evaluation.support(),
                    evaluation.utility(), currentThreshold());
        }
        if (evaluation.multiplicity() < config.maxMultiplicity()) {
            List<Candidate> children = generateChildren(dfsCode, inheritedImages);
            maybeProgress();
            // HUSM Algorithm 2 (line 10): visit extensions in generation order.
            for (Candidate child : children) {
                if (prunedByBound(child)) continue;
                expand(child.dfsCode(), child.evaluation(), child.evaluation().imageTable());
            }
        }
        MgProfile.end("expand");
    }

    /** Evaluates every minimal, in-cap extension of {@code dfsCode}; returns the supported ones. */
    private List<Candidate> generateChildren(MgDFSCode dfsCode, CMNITable inheritedImages) {
        MgProfile.begin();
        LinkedHashSet<MgEdgeTuple> extensions = MgExtensions.rightmost(dfsCode, alphabet);
        MgProfile.end("expand/extensions");
        CMNITable parentImages = config.incrementalDomains() ? inheritedImages : null;
        List<Candidate> children = new ArrayList<>();
        for (MgEdgeTuple extension : extensions) {
            result.stats.candidates++;
            MgDFSCode childCode = dfsCode.extend(extension);
            MgProfile.begin();
            boolean isMinimal = MgMinCode.isMin(childCode);
            MgProfile.end("expand/minCode");
            if (!isMinimal) {
                result.stats.rejectedNonMin++;
                continue;
            }
            if (exceedsCap(childCode)) continue;
            MgEval childEvaluation = evaluateAndRecord(childCode, parentImages);
            if (childEvaluation.support() == 0) continue;
            // keep image tables only when the child will be expanded
            boolean keepImages = config.incrementalDomains()
                    && childCode.multiplicity() < config.maxMultiplicity();
            children.add(new Candidate(childCode,
                    keepImages ? childEvaluation : childEvaluation.withoutImages()));
        }
        if (MgLog.isDebug()) {
            MgLog.debug("expanded depth=%d code=%s: extensions=%d kept=%d theta=%.4f heap=%d",
                    dfsCode.size(), dfsCode.key(), extensions.size(), children.size(),
                    currentThreshold(), topKHeap.size());
        }
        return children;
    }

    /** Evaluates every 1-edge seed type; returns the supported ones in seed order. */
    private List<Candidate> generateRoots() {
        List<Candidate> roots = new ArrayList<>();
        for (SeedType seed : alphabet.forwardTypes()) {
            MgDFSCode rootCode = MgDFSCode.single(
                    new MgEdgeTuple(0, 1, seed.labelLow(), seed.edgeLabel(), seed.labelHigh()));
            if (exceedsCap(rootCode)) continue;
            MgEval rootEvaluation = evaluateAndRecord(rootCode, null);
            // avoid retaining root image tables; rebuild them on expansion
            if (rootEvaluation.support() > 0) {
                roots.add(new Candidate(rootCode, rootEvaluation.withoutImages()));
            }
        }
        return roots;
    }

    /** Periodic progress line so long runs can be watched without TRACE volume. */
    private void maybeProgress() {
        if (!MgLog.isDebug()) return;
        long evaluatedCount = result.stats.evaluated;
        if (evaluatedCount < nextProgressAt) return;
        nextProgressAt = evaluatedCount + PROGRESS_EVERY;
        MemoryLogger memory = MemoryLogger.getInstance();
        memory.checkMemory();
        MgLog.debug("progress evaluated=%d expanded=%d pruned=%d candidates=%d theta=%.4f"
                        + " heap=%d elapsed=%.1fms peakMem=%s",
                evaluatedCount, result.stats.expanded, result.stats.pruned,
                result.stats.candidates, currentThreshold(), topKHeap.size(),
                MgLog.elapsedMs(),
                MemoryLogger.formatMemory(memory.getMaxMemory(), MemoryLogger.MemoryUnit.MB));
    }

    private Result run() {
        graph.clearBallCaches();
        long startNanos = System.nanoTime();
        MemoryLogger memory = MemoryLogger.getInstance();
        memory.reset();
        memory.checkMemory();
        MgProfile.begin();
        MgLog.info("mine start: k=%d topk=%s minUtil=%.4f mer=%d prune=%s bound=%s"
                        + " incrementalDomains=%s maxM=%d maxV=%d keepRows=%s vertices=%d"
                        + " seedTypes=%d",
                config.k(), config.enableTopK(), config.minUtil(), config.mer(), config.prune(),
                config.boundType(), config.incrementalDomains(), config.maxMultiplicity(),
                config.maxVertices(), config.keepRows(), graph.vertexCount(),
                alphabet.forwardTypes().size());

        MgProfile.begin();
        List<Candidate> roots = generateRoots();
        MgProfile.end("mine/roots");
        result.stats.roots = roots.size();
        maybeProgress();
        // HUSM Algorithm 1 (line 3): iterate 1-edges in seed-type order.
        for (Candidate root : roots) {
            if (prunedByBound(root)) continue;
            MgProfile.begin();
            CMNITable rootImages = !config.incrementalDomains()
                    || root.evaluation().multiplicity() >= config.maxMultiplicity()
                    ? null
                    : MgOccurrences.images(graph, root.dfsCode().labels(),
                            root.dfsCode().patternEdges(), config.mer());
            MgProfile.end("mine/rootImages");
            expand(root.dfsCode(), root.evaluation(), rootImages);
        }
        MgProfile.end("mine");
        result.stats.finalThreshold = currentThreshold();
        if (!config.keepRows()) dropEntriesBelowThreshold();
        result.stats.elapsedNanos = System.nanoTime() - startNanos;
        logSummary();
        MgProfile.logReport("profile (per step: calls / wall_ms / cpu_ms); mode="
                + MgProfile.mode());
        return result;
    }

    private void logSummary() {
        MemoryLogger memory = MemoryLogger.getInstance();
        memory.checkMemory();
        MgLog.info("mine done: evaluated=%d expanded=%d pruned=%d candidates=%d nonMin=%d cap=%d"
                        + " zeroSupport=%d roots=%d maxDepth=%d theta=%.4f heap=%d rows=%d"
                        + " peakMem=%s elapsed=%.1fms",
                result.stats.evaluated, result.stats.expanded, result.stats.pruned,
                result.stats.candidates, result.stats.rejectedNonMin, result.stats.rejectedCap,
                result.stats.zeroSupport, result.stats.roots, result.stats.maxDepth,
                result.stats.finalThreshold, topKHeap.size(), result.rows.size(),
                MemoryLogger.formatMemory(memory.getMaxMemory(), MemoryLogger.MemoryUnit.MB),
                result.stats.elapsedNanos / 1e6);
    }

    /** Top-K result set (ties kept): utility &gt;= finalThreshold and utility &gt; 0. */
    public static Map<String, Double> topkSet(Result mined) {
        double threshold = mined.stats.finalThreshold;
        Map<String, Double> patterns = new LinkedHashMap<>();
        if (!mined.top.isEmpty()) {
            for (TopEntry entry : mined.top) {
                if (entry.utility() >= threshold && entry.utility() > 0) {
                    patterns.put(entry.dfsCode().key(), entry.utility());
                }
            }
            return patterns;
        }
        for (Row row : mined.rows) {
            if (row.support() > 0 && row.utility() >= threshold && row.utility() > 0) {
                patterns.put(row.dfsCode().key(), row.utility());
            }
        }
        return patterns;
    }
}
