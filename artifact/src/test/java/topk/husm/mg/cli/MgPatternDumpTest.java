package topk.husm.mg.cli;

import org.junit.jupiter.api.Test;
import topk.husm.mg.MgTestGraphs;
import topk.husm.mg.bound.MgBoundType;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.mining.MgHUSM;
import topk.husm.mg.mining.MgTopK;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MgPatternDumpTest {

    @Test
    void rankedIsTheTopKSetInDescendingUtility() {
        MultiGraph graph = MgTestGraphs.randomData(1, 8, 2, 2, 4, 2, 2);
        MgHUSM.Result result = MgHUSM.mine(graph, new MgHUSM.Config(5, 1, true, false,
                4, Integer.MAX_VALUE, MgBoundType.CEU, true, true, 0));

        List<MgTopK.Entry> ranked = MgPatternDump.ranked(result);

        assertFalse(ranked.isEmpty());
        Map<String, Double> actual = new LinkedHashMap<>();
        for (MgTopK.Entry e : ranked) actual.put(e.dfsCode().key(), e.utility());
        assertEquals(MgHUSM.topkSet(result), actual);
        for (int i = 1; i < ranked.size(); i++) {
            assertTrue(ranked.get(i - 1).utility() >= ranked.get(i).utility());
        }
    }
}
