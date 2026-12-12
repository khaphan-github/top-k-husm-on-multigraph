package topk.husm.mg.bound;

/**
 * An upper bound on the utility of a pattern and all its extensions. Implementations are
 * stateless; the miner prunes a pattern when the selected bound falls below the threshold.
 *
 * <p>Soundness chain (see {@code .note/latex/mghusm-algorithm.tex}):
 * {@code u <= CEU <= EU <= IVU}.
 *
 * <p>Bounds may sort the arrays inside {@link BallMaxima}, so evaluate them in the order
 * {@link IvuBound}, {@link EuBound}, {@link CeuBound} (IVU's plain sum is order-sensitive in floating point).
 */
public interface PruningBound {

    /**
     * @param maxima  per-image ball maxima
     * @param support CMNI support of the pattern
     */
    double compute(BallMaxima maxima, int support);
}
