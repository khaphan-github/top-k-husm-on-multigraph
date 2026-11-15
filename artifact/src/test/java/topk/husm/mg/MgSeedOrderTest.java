package topk.husm.mg;

import org.junit.jupiter.api.Test;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.mining.MgAlphabet;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HUSM Algorithms 1-2 visit the 1-edge types (roots) and the forward extensions in
 * ascending {@code (labelLow, edgeLabel, labelHigh)} order, the multigraph analogue of
 * the baseline {@code TreeSet<EdgeType>} over {@code (la, le, lb)}. Root enumeration must
 * not depend on hash order.
 */
class MgSeedOrderTest {

    @Test
    void seedTypesAreSortedLikeTheBaselineOneEdgeTypes() {
        MultiGraph graph = MgTestGraphs.randomData(7L, 12, 4, 3, 6, 2, 2);
        List<MultiGraph.SeedType> seeds = new ArrayList<>(graph.seedTypes());
        assertFalse(seeds.isEmpty());
        for (int index = 1; index < seeds.size(); index++) {
            assertTrue(seeds.get(index - 1).compareTo(seeds.get(index)) < 0,
                    "seed types must be strictly ascending: " + seeds.get(index - 1)
                            + " then " + seeds.get(index));
        }
    }

    @Test
    void alphabetKeepsSeedOrderForRootsAndForwardExtensions() {
        MultiGraph graph = MgTestGraphs.randomData(11L, 14, 4, 3, 8, 2, 2);
        List<MultiGraph.SeedType> seeds = new ArrayList<>(graph.seedTypes());
        MgAlphabet alphabet = new MgAlphabet(graph.seedTypes());
        assertEquals(seeds, alphabet.forwardTypes());
    }
}
