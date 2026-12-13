package topk.husm.mg.bound;

import java.util.Set;

/**
 * What a {@link PruningBound} may read about one evaluated pattern with CMNI &gt; 0.
 *
 * @param support    CMNI support s(P)
 * @param utility    exact utility u(P)
 * @param rootImages images of the pattern vertex {@code v0} (read-only)
 * @param rootLabel  label of {@code v0}
 */
public record BoundInput(int support, double utility, Set<Integer> rootImages, int rootLabel) {
}
