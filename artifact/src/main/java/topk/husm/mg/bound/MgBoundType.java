package topk.husm.mg.bound;

import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.graph.MultiGraph.SeedType;

import java.util.Collection;
import java.util.Locale;

/**
 * Pruning-bound choice, mirroring the baseline's {@code HUSM.Bound} so the two
 * implementations expose the same ablation set:
 *
 * <pre>
 *   IVU - sum over ESVs of the max external utility inside each ball
 *   EU  - sum of the top-CMNI of those maxima
 *   CEU - same, over edges whose both endpoint labels are &gt;= label(v0)
 *   TUB - type-reach bound, at most CEU (see {@link TubBound})
 * </pre>
 *
 * <p>Only the selected bound is created, and so computed, in a mining run.
 */
public enum MgBoundType {
    IVU((graph, seedTypes, mer) -> new IvuBound(graph, mer)),
    EU((graph, seedTypes, mer) -> new EuBound(graph, mer)),
    CEU((graph, seedTypes, mer) -> new CeuBound(graph, mer)),
    TUB(TubBound::new);

    private interface Factory {
        PruningBound create(MultiGraph graph, Collection<SeedType> seedTypes, int mer);
    }

    private final Factory factory;

    MgBoundType(Factory factory) {
        this.factory = factory;
    }

    /**
     * A bound for one mining run.
     *
     * @param seedTypes all 1-edge types of {@code graph}
     */
    public PruningBound create(MultiGraph graph, Collection<SeedType> seedTypes, int mer) {
        return factory.create(graph, seedTypes, mer);
    }

    public static MgBoundType from(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "ivu" -> IVU;
            case "eu" -> EU;
            case "ceu" -> CEU;
            case "tub" -> TUB;
            default -> throw new IllegalArgumentException(
                    "unknown bound: " + value + " (expected ivu|eu|ceu|tub)");
        };
    }
}
