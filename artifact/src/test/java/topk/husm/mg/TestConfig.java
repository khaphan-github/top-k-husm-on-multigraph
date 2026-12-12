package topk.husm.mg;

import topk.husm.mg.mining.MgBoundType;
import topk.husm.mg.mining.MgHUSM;

/** Short {@link MgHUSM.Config} factories for tests; unspecified fields take test defaults. */
final class TestConfig {

    private TestConfig() {
    }

    static MgHUSM.Config of(int k, int mer, boolean prune) {
        return of(k, mer, prune, true);
    }

    static MgHUSM.Config of(int k, int mer, boolean prune, boolean keepRows) {
        return of(k, mer, prune, keepRows, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    static MgHUSM.Config of(int k, int mer, boolean prune, boolean keepRows,
                            int maxM, int maxV) {
        return of(k, mer, prune, keepRows, maxM, maxV, MgBoundType.IVU);
    }

    static MgHUSM.Config of(int k, int mer, boolean prune, boolean keepRows,
                            int maxM, int maxV, MgBoundType bound) {
        return of(k, mer, prune, keepRows, maxM, maxV, bound, true);
    }

    static MgHUSM.Config of(int k, int mer, boolean prune, boolean keepRows,
                            int maxM, int maxV, MgBoundType bound, boolean incremental) {
        return of(k, mer, prune, keepRows, maxM, maxV, bound, incremental, true);
    }

    static MgHUSM.Config of(int k, int mer, boolean prune, boolean keepRows,
                            int maxM, int maxV, MgBoundType bound, boolean incremental,
                            boolean enableTopK) {
        return of(k, mer, prune, keepRows, maxM, maxV, bound, incremental, enableTopK, 0);
    }

    static MgHUSM.Config of(int k, int mer, boolean prune, boolean keepRows,
                            int maxM, int maxV, MgBoundType bound, boolean incremental,
                            boolean enableTopK, double minUtil) {
        return new MgHUSM.Config(k, mer, prune, keepRows, maxM, maxV, bound, incremental,
                enableTopK, minUtil);
    }
}
