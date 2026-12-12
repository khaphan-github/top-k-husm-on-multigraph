package topk.husm.mg.bound;

/** IVU(P) = sum over ESVs of the max external utility inside each ball. */
public final class IvuBound implements PruningBound {
    public static final IvuBound INSTANCE = new IvuBound();

    private IvuBound() {
    }

    @Override
    public double compute(BallMaxima maxima, int support) {
        double[] values = maxima.all();
        double total = 0;
        for (int index = 0, len = maxima.allCount(); index < len; index++) total += values[index];
        return total;
    }
}
