package topk.husm.mg.mining;

import topk.husm.mg.csp.CMNITable;
import topk.husm.mg.csp.MgOccurrences;
import topk.husm.mg.dfs.MgDFSCode;
import topk.husm.mg.dfs.MgEdge;
import topk.husm.mg.dfs.VecLabel;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.log.MgLog;
import topk.husm.mg.log.MgProfile;

import java.util.Arrays;
import java.util.List;

/**
 * Utility {@code u(P) = CMNI(P) * mean external utility} plus the three pruning
 * bounds of the baseline HUSM ({@code IVU}, {@code EU}, {@code CEU}):
 *
 * <pre>
 *   IVU(P) = sum over ESVs of the max external utility inside each ball
 *   EU(P)  = sum of the top-CMNI(P) of those maxima
 *   CEU(P) = same, over edges whose BOTH endpoint labels are &gt;= label(v0)
 * </pre>
 *
 * <p>This is a direct port of the baseline {@code ValueCompute}: every call produces a
 * per-image segment (both ESV maxima from one ball traversal) and then folds it with
 * the same {@code combine} formulas (IVU = plain sum, EU/CEU = top-{@code CMNI} sum).
 * All three bounds are therefore computed for every pattern; {@link MgBoundType} only
 * selects which one the miner compares against the threshold, never a different code
 * path. CEU consequently costs the same per evaluated pattern as EU and can only be
 * faster by pruning more candidates.
 *
 * <p>When the ball-maxima multiset holds no more than CMNI entries, "top-CMNI"
 * degenerates into "sum of everything", i.e. EU(P) == IVU(P) exactly. The
 * reference implementation short-circuits that case before sorting
 * ({@code ValueCompute.topKSum}, {@code if (k >= len)}); this class does the same.
 *
 * <p>In the multigraph model external utility lives on EDGE TYPES
 * ({@link MultiGraph#extOf(int)}) rather than on vertex labels. IVU and EU are
 * exact analogues. CEU filters by the endpoint vertex labels, i.e. only edges
 * whose BOTH endpoints have label &gt;= label(v0) contribute.
 *
 * <p>CEU is a sound bound here: in a minimum DFS code {@code v0} carries the
 * minimum pattern label ({@code MgMinCode.compareFirstEdge} orders by
 * {@code fromLabel} first), so every pattern edge has both endpoint labels
 * &gt;= label(v0) and no utility-carrying edge is filtered out. Hence
 * {@code u <= CEU <= EU <= IVU} and CEU is monotone along a branch (v0 and its
 * label never change). The same argument is spelled out in
 * {@code .note/latex/mghusm-algorithm.tex}.
 */
public final class MgValueCompute {

    /**
     * Reusable ball-maxima arrays for the EU / CEU bounds, so a supported pattern does not
     * allocate one array per bound on every evaluation. Sizing mirrors the baseline, which
     * allocates {@code maxAll}/{@code maxGe} of {@code |images(0)|} per segment; here the
     * arrays are simply reused. One pair is enough: {@link MgHUSM} mines on a single thread,
     * so {@link #evaluate} is never entered concurrently.
     */
    private static double[] euBallMaximaBuffer = new double[0];
    private static double[] ceuBallMaximaBuffer = new double[0];
    /** Scratch pair for one ball traversal: {@code [all-label max, filtered max]}. */
    private static final double[] ballMaximaPair = new double[2];

    private MgValueCompute() {
    }

    /** Grows {@code buffer} to hold at least {@code requiredCapacity} doubles. */
    private static double[] ensureCapacity(double[] buffer, int requiredCapacity) {
        return buffer.length >= requiredCapacity
                ? buffer
                : new double[Math.max(requiredCapacity, 64)];
    }

    /**
     * Evaluation of one pattern.
     *
     * @param support      CMNI support s(P)
     * @param multiplicity pattern edge multiplicity m(P)
     * @param utility      exact utility u(P)
     * @param ivuBound     IVU pruning bound
     * @param euBound      EU pruning bound
     * @param ceuBound     CEU pruning bound
     * @param imageTable   exact image sets, or {@code null} when they are not retained
     */
    public record MgEval(int support, int multiplicity, double utility,
                         double ivuBound, double euBound, double ceuBound,
                         CMNITable imageTable) {
        public MgEval(int support, int multiplicity, double utility,
                      double ivuBound, double euBound, double ceuBound) {
            this(support, multiplicity, utility, ivuBound, euBound, ceuBound, null);
        }

        /** Evaluation of a pattern with no MER-valid occurrence. */
        public static MgEval unsupported(int multiplicity) {
            return new MgEval(0, multiplicity, 0, 0, 0, 0, null);
        }

        /** Selected pruning bound (baseline {@code Evaluation#bound}). */
        public double bound(MgBoundType type) {
            return switch (type) {
                case IVU -> ivuBound;
                case EU -> euBound;
                case CEU -> ceuBound;
            };
        }

        /** Same evaluation without the image table (the miner drops it for leaf patterns). */
        public MgEval withoutImages() {
            return imageTable == null
                    ? this
                    : new MgEval(support, multiplicity, utility, ivuBound, euBound, ceuBound, null);
        }
    }

    public static MgEval evaluate(MultiGraph g, MgDFSCode code, int mer) {
        return evaluate(g, code, mer, (CMNITable) null);
    }

    /**
     * Full HUSM Algorithm 3 on one pattern: build the image table, take the per-image
     * segment, fold it into u/IVU/EU/CEU. All three bounds are always produced, exactly as
     * in the baseline {@code ValueCompute.evaluate}; the miner picks the one it prunes with.
     *
     * @param parentImages optional image table of the code without its last edge; when
     *  present, child domains are seeded from it.
     */
    public static MgEval evaluate(MultiGraph g, MgDFSCode code, int mer,
                                  CMNITable parentImages) {
        int[] vertexLabels = code.labels();
        List<MgEdge> patternEdges = code.patternEdges();
        int multiplicity = code.multiplicity();

        MgProfile.begin();
        CMNITable imageTable = MgOccurrences.images(g, vertexLabels, patternEdges, mer,
                parentImages);
        MgProfile.end("eval/occurrences");
        int support = imageTable.cmni();
        if (support == 0) {
            if (MgLog.isTrace()) {
                MgLog.trace("eval %s: no support (m=%d, columns=%s)",
                        code.key(), multiplicity, imageTable.columnSizes());
            }
            return new MgEval(0, multiplicity, 0, 0, 0, 0, imageTable);
        }

        // u(P) = CMNI(P) * mean external utility of one unit of pattern multiplicity.
        double totalExternalUtility = 0;
        for (MgEdge edge : patternEdges) {
            VecLabel edgeLabel = edge.edgeLabel();
            for (int index = 0, componentCount = edgeLabel.componentCount();
                    index < componentCount; index++) {
                VecLabel.Comp component = edgeLabel.component(index);
                totalExternalUtility +=
                        (double) component.multiplicity() * g.externalUtilityOf(component.type());
            }
        }
        double utility = (double) support * (totalExternalUtility / multiplicity);

        // HUSM Algorithm 3 (baseline ValueCompute.segment + combine), ported as-is:
        //   * one traversal of each image ball yields both ESV maxima (maxAll, maxGe);
        //   * IVU is the plain sum of maxAll; EU/CEU are top-CMNI sums of maxAll/maxGe.
        // Every bound is produced on every call, so EU and CEU do exactly the same work
        // per pattern and CEU can only win by pruning more candidates -- not by a fast path.
        int firstVertexLabel = vertexLabels[0];
        int ballCount = imageTable.images(0).size();
        double[] maxAll = euBallMaximaBuffer = ensureCapacity(euBallMaximaBuffer, ballCount);
        double[] maxGe = ceuBallMaximaBuffer = ensureCapacity(ceuBallMaximaBuffer, ballCount);
        int maxAllCount = 0;
        int maxGeCount = 0;
        MgProfile.begin();
        for (int ballCenter : imageTable.images(0)) {
            g.ballMaxima(ballCenter, mer, firstVertexLabel, ballMaximaPair);
            if (ballMaximaPair[0] != Double.NEGATIVE_INFINITY) {
                maxAll[maxAllCount++] = ballMaximaPair[0];
            }
            // By the minimum-label-root lemma every image of v0 is witnessed by an
            // occurrence whose pattern edges have both endpoints in this ball and both
            // labels >= label(v0), so b_ge is finite; the guard is only defensive.
            if (ballMaximaPair[1] != Double.NEGATIVE_INFINITY) {
                maxGe[maxGeCount++] = ballMaximaPair[1];
            }
        }
        MgProfile.end("eval/bounds");

        double ivuBound = 0;
        for (int index = 0; index < maxAllCount; index++) ivuBound += maxAll[index];
        double euBound = topKSum(maxAll, maxAllCount, support);
        double ceuBound = topKSum(maxGe, maxGeCount, support);

        if (MgLog.isTrace()) {
            MgLog.trace("eval %s: s=%d m=%d u=%.4f ivu=%.4f eu=%.4f ceu=%.4f columns=%s balls=%d",
                    code.key(), support, multiplicity, utility, ivuBound, euBound, ceuBound,
                    imageTable.columnSizes(), maxAllCount);
        }
        return new MgEval(support, multiplicity, utility, ivuBound, euBound, ceuBound, imageTable);
    }

    /**
     * Sum of the {@code topCount} largest entries of {@code values[0..len)}, the exact
     * quantity of the baseline {@code ValueCompute.topKSum}: when {@code topCount >= len}
     * the selection takes every element, so the result is the plain sum and no sort runs.
     * The only deviation is that the caller's reusable buffer is sorted in place instead
     * of a fresh copy, which is bound-neutral and saves one allocation per bound.
     */
    private static double topKSum(double[] values, int len, int topCount) {
        if (topCount <= 0 || len <= 0) return 0;
        double total = 0;
        if (topCount >= len) {
            for (int index = 0; index < len; index++) total += values[index];
            return total;
        }
        Arrays.sort(values, 0, len);
        for (int index = len - 1; index >= len - topCount; index--) total += values[index];
        return total;
    }
}
