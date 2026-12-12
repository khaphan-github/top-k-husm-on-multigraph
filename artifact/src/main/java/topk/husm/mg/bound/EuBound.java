package topk.husm.mg.bound;

/** EU(P) = sum of the top-CMNI(P) of the per-ball maxima (all edges). */
public final class EuBound implements PruningBound {
    public static final EuBound INSTANCE = new EuBound();

    private EuBound() {
    }

    @Override
    public double compute(BallMaxima maxima, int support) {
        return TopKSum.of(maxima.all(), maxima.allCount(), support);
    }
}
