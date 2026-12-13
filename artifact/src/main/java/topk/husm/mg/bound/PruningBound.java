package topk.husm.mg.bound;

import java.util.function.Supplier;

/**
 * An upper bound on the utility of a pattern and all its extensions; the miner prunes a
 * pattern when the selected bound falls below the threshold. One instance serves one mining
 * run ({@link MgBoundType#create}) and need not be thread-safe.
 *
 * <p>Soundness chain: {@code u <= TUB <= CEU <= EU <= IVU} (see
 * {@code .note/latex/mghusm-algorithm.tex} and {@code .note/AI/can-tren-tub.md}).
 */
public interface PruningBound {

    /** The bound of an evaluated pattern. */
    double compute(BoundInput pattern);

    /**
     * A filter for the children of a node that is about to be expanded, or {@code null} when
     * this bound needs a child to be evaluated first.
     *
     * @param parent             the node; only asked for when a filter is built
     * @param parentMultiplicity pattern edge multiplicity of the node
     */
    default ChildBound childBound(Supplier<BoundInput> parent, int parentMultiplicity) {
        return null;
    }
}
