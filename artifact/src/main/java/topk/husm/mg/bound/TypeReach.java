package topk.husm.mg.bound;

import topk.husm.mg.dfs.VecLabel;
import topk.husm.mg.graph.GraphAccelerator;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.graph.MultiGraph.SeedType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Counting engine of TUB ({@link TubBound}), the type-reach upper bound. A pattern that adds a label triple t = (label, edge type,
 * label) needs t inside the MER-ball of EVERY image of its root, so with
 * {@code reach(t) = |{r in I(v0) : Ball(r) holds t}|}
 *
 * <pre>
 *   TUB(P) = max( u(P), max_t eu(t) * min(s(P), reach(t)) )    (t with both labels >= label(v0))
 * </pre>
 *
 * <p>Sound for P and every extension P': the mean utility of P' is at most
 * {@code max(mean(P), eu(t*))}, where t* is the best added type. In the first case
 * {@code u(P') <= u(P)}; in the second {@code s(P') <= min(s(P), reach(t*))}.
 * Also {@code TUB <= CEU}.
 *
 * <p>The same counts bound a child before its occurrence search ({@link #childBound}).
 *
 * <p>Keeps nothing per vertex or per pattern: balls are walked again on every call, which
 * trades time for a small footprint. Not thread-safe.
 */
final class TypeReach {

    private record Triple(int labelLow, int type, int labelHigh) {
        static Triple of(int labelA, int type, int labelB) {
            return new Triple(Math.min(labelA, labelB), type, Math.max(labelA, labelB));
        }
    }

    private final MultiGraph graph;
    private final int mer;
    private final Map<Triple, Integer> ids = new HashMap<>();
    private final int[] labelLow;
    private final double[] externalUtility;
    /** Reused by {@link #bound(double, int, Set, int)}, so evaluations allocate no counts. */
    private final int[] scratch;
    /** Per triple, the number of the last ball that counted it. */
    private final long[] countedAt;
    private long mark;

    /** @param seedTypes all 1-edge types of {@code graph}; the single-unit ones are the triples */
    TypeReach(MultiGraph graph, Collection<SeedType> seedTypes, int mer) {
        this.graph = graph;
        this.mer = mer;
        List<Triple> triples = new ArrayList<>();
        for (SeedType seed : seedTypes) {
            if (seed.edgeLabel().multiplicity() != 1) continue;
            Triple triple = Triple.of(seed.labelLow(),
                    seed.edgeLabel().component(0).type(), seed.labelHigh());
            if (ids.putIfAbsent(triple, triples.size()) == null) triples.add(triple);
        }
        labelLow = new int[triples.size()];
        externalUtility = new double[triples.size()];
        for (int id = 0; id < labelLow.length; id++) {
            labelLow[id] = triples.get(id).labelLow();
            externalUtility[id] = graph.externalUtilityOf(triples.get(id).type());
        }
        scratch = new int[labelLow.length];
        countedAt = new long[labelLow.length];
    }

    /** reach(t) over the given root images, indexed by triple id. */
    int[] counts(Set<Integer> roots) {
        int[] reach = new int[labelLow.length];
        for (int root : roots) countBall(root, reach);
        return reach;
    }

    /** Same as {@link #bound(double, int, int[], int)}, counting the root images itself. */
    double bound(double utility, int support, Set<Integer> roots, int rootLabel) {
        Arrays.fill(scratch, 0);
        for (int root : roots) countBall(root, scratch);
        return bound(utility, support, scratch, rootLabel);
    }

    /** TUB of a pattern with utility {@code utility}, support and root label as given. */
    double bound(double utility, int support, int[] reach, int rootLabel) {
        double best = utility;
        for (int id = 0; id < reach.length; id++) {
            if (labelLow[id] < rootLabel) continue;
            best = Math.max(best, externalUtility[id] * Math.min(support, reach[id]));
        }
        return best;
    }

    /**
     * Bound of the child "parent plus one pattern edge" and of its whole subtree, from the
     * parent's numbers only.
     *
     * @param labelA label of one endpoint of the appended edge
     * @param labelB label of the other endpoint
     */
    double childBound(int labelA, int labelB, VecLabel appended, double parentUtility,
                             int parentSupport, int parentMultiplicity, int[] parentReach,
                             int rootLabel) {
        int support = parentSupport;
        double sum = parentUtility / parentSupport * parentMultiplicity;
        for (int index = 0, count = appended.componentCount(); index < count; index++) {
            VecLabel.Comp component = appended.component(index);
            Integer id = ids.get(Triple.of(labelA, component.type(), labelB));
            if (id == null) return 0; // no such edge in the graph
            support = Math.min(support, parentReach[id]);
            sum += component.multiplicity() * externalUtility[id];
        }
        double utility = support * (sum / (parentMultiplicity + appended.multiplicity()));
        return bound(utility, support, parentReach, rootLabel);
    }

    /** Adds one to {@code reach} for every triple inside the ball of {@code center}. */
    private void countBall(int center, int[] reach) {
        mark++;
        int[] ball = graph.accelerator.ballVertexArray(center, mer);
        for (int vertex : ball) {
            int[] neighbors = graph.neighborIds(vertex);
            for (int index = 0; index < neighbors.length; index++) {
                int neighbor = neighbors[index];
                if (vertex >= neighbor || !GraphAccelerator.ballContains(ball, neighbor)) continue;
                for (int type : graph.edgeTypesAt(vertex, index)) {
                    int id = ids.get(Triple.of(graph.vertexLabel(vertex), type,
                            graph.vertexLabel(neighbor)));
                    if (countedAt[id] != mark) { // once per ball
                        countedAt[id] = mark;
                        reach[id]++;
                    }
                }
            }
        }
    }
}
