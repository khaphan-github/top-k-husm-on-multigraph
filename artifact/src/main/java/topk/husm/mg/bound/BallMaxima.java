package topk.husm.mg.bound;

/**
 * Per-image ball maxima of external utility, collected in one traversal of each ball and
 * shared by every {@link PruningBound}.
 *
 * <p>{@code all} holds the max over every edge in the ball; {@code ge} holds the max over
 * edges whose both endpoint labels are {@code >= label(v0)} (used by CEU). Balls with no
 * qualifying edge contribute nothing.
 */
public final class BallMaxima {
    private final double[] all;
    private final double[] ge;
    private int allCount;
    private int geCount;

    public BallMaxima(int capacity) {
        this.all = new double[capacity];
        this.ge = new double[capacity];
    }

    /** Add one ball's maxima; {@code -infinity} means "no qualifying edge". */
    public void add(double maxAll, double maxGe) {
        if (maxAll != Double.NEGATIVE_INFINITY) all[allCount++] = maxAll;
        if (maxGe != Double.NEGATIVE_INFINITY) ge[geCount++] = maxGe;
    }

    /** Backing array of all-label maxima; valid in {@code [0, allCount())}. May be sorted by a bound. */
    double[] all() { return all; }

    int allCount() { return allCount; }

    /** Backing array of filtered maxima; valid in {@code [0, geCount())}. May be sorted by a bound. */
    double[] ge() { return ge; }

    int geCount() { return geCount; }
}
