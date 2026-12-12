package topk.husm.mg.bound;

import java.util.Locale;

/**
 * Pruning-bound choice, mirroring the baseline's {@code HUSM.Bound} so the two
 * implementations expose the same ablation set:
 *
 * <pre>
 *   IVU - sum over ESVs of the max external utility inside each ball
 *   EU  - sum of the top-CMNI of those maxima
 *   CEU - same, over edges whose both endpoint labels are &gt;= label(v0)
 * </pre>
 *
 * <p>Only the selected bound is computed per evaluation (see {@code MgValueCompute}).
 */
public enum MgBoundType {
    IVU(IvuBound.INSTANCE),
    EU(EuBound.INSTANCE),
    CEU(CeuBound.INSTANCE);

    private final PruningBound bound;

    MgBoundType(PruningBound bound) {
        this.bound = bound;
    }

    /** The implementation of this bound. */
    public PruningBound bound() {
        return bound;
    }

    public static MgBoundType from(String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "ivu" -> IVU;
            case "eu" -> EU;
            case "ceu" -> CEU;
            default -> throw new IllegalArgumentException(
                    "unknown bound: " + value + " (expected ivu|eu|ceu)");
        };
    }
}
