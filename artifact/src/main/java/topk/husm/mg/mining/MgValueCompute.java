package topk.husm.mg.mining;

import topk.husm.mg.bound.BoundInput;
import topk.husm.mg.bound.PruningBound;
import topk.husm.mg.csp.CMNITable;
import topk.husm.mg.csp.MgOccurrences;
import topk.husm.mg.dfs.MgDFSCode;
import topk.husm.mg.dfs.MgEdge;
import topk.husm.mg.dfs.VecLabel;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.log.MgProfile;

import java.util.List;

/**
 * Utility {@code u(P) = CMNI(P) * mean external utility} plus the selected
 * pruning bound. The three bounds of the baseline HUSM are:
 *
 * <pre>
 *   IVU(P) = sum over ESVs of the max external utility inside each ball
 *   EU(P)  = sum of the top-CMNI(P) of those maxima
 *   CEU(P) = same, over edges whose BOTH endpoint labels are &gt;= label(v0)
 * </pre>
 *
 * <p>Each evaluation computes only the {@link PruningBound} selected by the
 * {@code --use-bound} option; the artifact adds TUB to the baseline three.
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
     * @param bound        the pruning bound chosen by {@code --use-bound} (only that one is computed)
     * @param imageTable   exact image sets, or {@code null} when they are not retained
     */
    public record MgEval(int support, int multiplicity, double utility, double bound,
                         CMNITable imageTable) {
        /** Same evaluation without the image table (the miner drops it for leaf patterns). */
        public MgEval withoutImages() {
            return imageTable == null
                    ? this
                    : new MgEval(support, multiplicity, utility, bound, null);
        }
    }

    /**
     * Full HUSM Algorithm 3 on one pattern: build the image table, take the per-image
     * utility, then ask the selected bound.
     *
     * @param pruningBound the only pruning bound to compute
     * @param parentImages optional image table of the code without its last edge; when
     *  present, child domains are seeded from it.
     */
    public static MgEval evaluate(MultiGraph g, MgDFSCode code, int mer,
                                  PruningBound pruningBound, CMNITable parentImages) {
        int[] vertexLabels = code.labels();
        List<MgEdge> patternEdges = code.patternEdges();
        int multiplicity = code.multiplicity();

        MgProfile.begin();
        CMNITable imageTable = MgOccurrences.images(g, vertexLabels, patternEdges, mer,
                parentImages);
        MgProfile.end("eval/occurrences");
        int support = imageTable.cmni();
        if (support == 0) {
            return new MgEval(0, multiplicity, 0, 0, imageTable);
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

        MgProfile.begin();
        double bound = pruningBound.compute(
                new BoundInput(support, utility, imageTable.images(0), vertexLabels[0]));
        MgProfile.end("eval/bounds");

        return new MgEval(support, multiplicity, utility, bound, imageTable);
    }
}
