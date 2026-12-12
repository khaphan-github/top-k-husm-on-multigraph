package topk.husm.mg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import topk.husm.mg.graph.MgGraphLoader;
import topk.husm.mg.graph.VertexLabelMode;
import topk.husm.mg.graph.MultiGraph;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Parallel edges that share a type collapse into one edge per (pair, type):
 * {@code a b c,c} is a single edge of type {@code c}, not two.
 */
class MgParallelTypeCollapseTest {

    @TempDir
    Path tmp;

    @Test
    void sameTypeParallelEdgesCollapseToOneEdge() throws Exception {
        Path file = tmp.resolve("dup.txt");
        Files.writeString(file, "0 1 3,3\n");
        MultiGraph graph = MgGraphLoader.build(file, 2, 42L, "gaussian", VertexLabelMode.DEGREE);

        List<String> seeds = graph.seedTypes().stream()
                .map(Object::toString).sorted().collect(Collectors.toList());
        assertEquals(1, seeds.size(), "one pair with one type must give one seed type: " + seeds);
        assertEquals(1, graph.seedTypes().iterator().next().edgeLabel().components().get(0).multiplicity(),
                "c,c must not be kept as multiplicity 2");
    }

    @Test
    void distinctTypesStayDistinctEdges() throws Exception {
        Path file = tmp.resolve("two.txt");
        Files.writeString(file, "0 1 3,5\n");
        MultiGraph graph = MgGraphLoader.build(file, 2, 42L, "gaussian", VertexLabelMode.DEGREE);
        // {3}, {5}, {3,5}
        assertEquals(3, graph.seedTypes().size());
    }
}
