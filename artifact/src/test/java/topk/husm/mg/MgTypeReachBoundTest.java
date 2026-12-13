package topk.husm.mg;

import org.junit.jupiter.api.Test;
import topk.husm.mg.bound.MgBoundType;
import topk.husm.mg.dfs.MgDFSCode;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.mining.MgHUSM;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TUB against exhaustive (unpruned) mining on random small multigraphs. */
class MgTypeReachBoundTest {

    private static final double EPS = 1e-9;
    private static final int SEEDS = 150;
    private static final int MAX_M = 5;
    private static final int MAX_V = 5;

    private static MultiGraph graph(int seed) {
        return MgTestGraphs.randomData(seed, 5 + seed % 5, 1 + seed % 3, 2 + seed % 2,
                seed % 4, 2, 2);
    }

    private static MgHUSM.Result mine(MultiGraph g, int k, int mer, boolean prune,
                                      boolean keepRows, MgBoundType bound) {
        return MgHUSM.mine(g,
                TestConfig.of(k, mer, prune, keepRows, MAX_M, MAX_V, bound, incremental(k)));
    }

    /** Alternates incremental domains on and off across K values. */
    private static boolean incremental(int k) {
        return k % 2 == 1;
    }

    @Test
    void boundsEveryExtensionAndNeverExceedsCeu() {
        long pairs = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            MultiGraph g = graph(seed);
            for (int mer : new int[] {1, 2}) {
                MgHUSM.Result tub = mine(g, 1, mer, false, true, MgBoundType.TUB);
                Map<String, Double> tubByCode = new HashMap<>();
                for (MgHUSM.Row row : tub.rows) tubByCode.put(row.dfsCode().key(), row.bound());
                Map<String, Double> ceuByCode = new HashMap<>();
                for (MgHUSM.Row row : mine(g, 1, mer, false, true, MgBoundType.CEU).rows) {
                    ceuByCode.put(row.dfsCode().key(), row.bound());
                }
                for (MgHUSM.Row row : tub.rows) {
                    assertTrue(row.bound() <= ceuByCode.get(row.dfsCode().key()) + EPS,
                            "TUB>CEU seed=" + seed + " mer=" + mer + " " + row.dfsCode());
                    var edges = row.dfsCode().edges();
                    for (int length = 1; length <= edges.size(); length++) {
                        String prefix = MgDFSCode.of(edges.subList(0, length)).key();
                        assertTrue(row.utility() <= tubByCode.get(prefix) + EPS,
                                "u>TUB of ancestor seed=" + seed + " mer=" + mer + " "
                                        + row.dfsCode());
                        pairs++;
                    }
                }
            }
        }
        assertTrue(pairs > 1000, "too few ancestor checks: " + pairs);
    }

    @Test
    void prunedTopKEqualsExhaustive() {
        long prefiltered = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            MultiGraph g = graph(seed);
            for (int mer : new int[] {1, 2}) {
                for (int k : new int[] {1, 3, 10, 30}) {
                    MgHUSM.Result full = mine(g, k, mer, false, false, MgBoundType.TUB);
                    MgHUSM.Result pruned = mine(g, k, mer, true, false, MgBoundType.TUB);
                    assertEquals(MgHUSM.topkSet(full), MgHUSM.topkSet(pruned),
                            "seed=" + seed + " mer=" + mer + " K=" + k);
                    prefiltered += pruned.stats.prefiltered;
                }
            }
        }
        assertTrue(prefiltered > 0, "the child bound never fired");
    }
}
