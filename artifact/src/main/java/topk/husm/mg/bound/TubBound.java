package topk.husm.mg.bound;

import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.graph.MultiGraph.SeedType;

import java.util.Collection;
import java.util.function.Supplier;

/** TUB, computed from the type-reach counts of {@link TypeReach}; also bounds children. */
public final class TubBound implements PruningBound {
    private final TypeReach typeReach;

    TubBound(MultiGraph graph, Collection<SeedType> seedTypes, int mer) {
        this.typeReach = new TypeReach(graph, seedTypes, mer);
    }

    @Override
    public double compute(BoundInput pattern) {
        return typeReach.bound(pattern.utility(), pattern.support(), pattern.rootImages(),
                pattern.rootLabel());
    }

    @Override
    public ChildBound childBound(Supplier<BoundInput> parent, int parentMultiplicity) {
        BoundInput node = parent.get();
        int[] reach = typeReach.counts(node.rootImages());
        // Capture scalars only, so the node's image set can be freed while children run.
        double utility = node.utility();
        int support = node.support();
        int rootLabel = node.rootLabel();
        return added -> typeReach.childBound(added.fromLabel(), added.toLabel(), added.edgeLabel(),
                utility, support, parentMultiplicity, reach, rootLabel);
    }
}
