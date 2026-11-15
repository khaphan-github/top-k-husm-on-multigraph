package topk.husm.mg.mining;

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
 * <p>All three are computed on every evaluation (see {@link MgValueCompute}); the enum
 * only chooses which one the miner compares with the threshold.
 */
public enum MgBoundType {
    IVU,
    EU,
    CEU;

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
