package topk.husm.mg.bound;

/**
 * CEU(P) = EU restricted to edges whose BOTH endpoint labels are {@code >= label(v0)}.
 * Sound because in a minimum DFS code {@code v0} carries the minimum pattern label.
 */
public final class CeuBound implements PruningBound {
    public static final CeuBound INSTANCE = new CeuBound();

    private CeuBound() {
    }

    @Override
    public double compute(BallMaxima maxima, int support) {
        return TopKSum.of(maxima.ge(), maxima.geCount(), support);
    }
}
