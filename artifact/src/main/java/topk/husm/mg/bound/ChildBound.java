package topk.husm.mg.bound;

import topk.husm.mg.dfs.MgEdgeTuple;

/** Bound of "parent plus one pattern edge" and its whole subtree, known before evaluation. */
@FunctionalInterface
public interface ChildBound {
    double of(MgEdgeTuple added);
}
