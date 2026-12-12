package topk.husm.mg.mining;

import topk.husm.mg.csp.CMNITable;
import topk.husm.mg.csp.MgOccurrences;
import topk.husm.mg.dfs.MgDFSCode;
import topk.husm.mg.dfs.MgEdge;
import topk.husm.mg.dfs.VecLabel;
import topk.husm.mg.graph.MultiGraph;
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
 * <p>Each call builds a per-image segment (both ESV maxima from one ball traversal) and
 * folds it with the baseline {@code combine} formulas (IVU = plain sum, EU/CEU = top-CMNI
 * sum). All three bounds are computed for every pattern; {@link MgBoundType} only selects
 * which one the miner compares against the threshold. When the ball-maxima multiset has at
 * most CMNI entries, EU == IVU and no sort runs.
 *
 * <p>In the multigraph model external utility lives on EDGE TYPES
 * ({@link MultiGraph#extOf(int)}) rather than on vertex labels. IVU and EU are
 * exact analogues. CEU filters by the endpoint vertex labels, i.e. only edges
 * whose BOTH endpoints have label &gt;= label(v0) contribute.
 *
 * <p>CEU is sound because in a minimum DFS code {@code v0} carries the minimum pattern
 * label, so {@code u <= CEU <= EU <= IVU} (proof: {@code .note/latex/mghusm-algorithm.tex}).
 */
public final class MgValueCompute {

    private MgValueCompute() {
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

    /**
     * Full HUSM Algorithm 3 on one pattern: build the image table, take the per-image
     * segment, fold it into u/IVU/EU/CEU.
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

        // One traversal of each image ball yields both ESV maxima (maxAll, maxGe).
        int firstVertexLabel = vertexLabels[0];
        int ballCount = imageTable.images(0).size();
        double[] maxAll = new double[ballCount];
        double[] maxGe = new double[ballCount];
        double[] ballMaxima = new double[2]; // [all-label max, filtered max] of one ball
        int maxAllCount = 0;
        int maxGeCount = 0;
        double ivuBound = 0;
        MgProfile.begin();
        for (int ballCenter : imageTable.images(0)) {
            g.accelerator.ballMaxima(ballCenter, mer, firstVertexLabel, ballMaxima);
            if (ballMaxima[0] != Double.NEGATIVE_INFINITY) {
                maxAll[maxAllCount++] = ballMaxima[0];
                ivuBound += ballMaxima[0];
            }
            if (ballMaxima[1] != Double.NEGATIVE_INFINITY) maxGe[maxGeCount++] = ballMaxima[1];
        }
        MgProfile.end("eval/bounds");

        double euBound = topKSum(maxAll, maxAllCount, support);
        double ceuBound = topKSum(maxGe, maxGeCount, support);

        return new MgEval(support, multiplicity, utility, ivuBound, euBound, ceuBound, imageTable);
    }

    /** Sum of the {@code topCount} largest of {@code values[0..len)}; sorts the buffer in place. */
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
