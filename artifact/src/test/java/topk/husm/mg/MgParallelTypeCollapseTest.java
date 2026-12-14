package topk.husm.mg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import topk.husm.mg.graph.MgGraphLoader;
import topk.husm.mg.graph.VertexLabelMode;
import topk.husm.mg.graph.MultiGraph;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
    void realWeightsComeFromTheFileAndKeepTheHeaviest() throws Exception {
        Path file = tmp.resolve("real.txt");
        Files.writeString(file, "0 1 3:0.5,3:2.5,5:7\n1 0 3:1\n");
        MultiGraph graph = MgGraphLoader.build(file, 2, 42L, "real", VertexLabelMode.DEGREE);

        assertEquals(2.5, graph.externalUtilityOf(3));
        assertEquals(7.0, graph.externalUtilityOf(5));
    }

    @Test
    void syntheticWeightsIgnoreFileWeights() throws Exception {
        Path plain = tmp.resolve("plain.txt");
        Path weighted = tmp.resolve("weighted.txt");
        Files.writeString(plain, "0 1 3,5\n");
        Files.writeString(weighted, "0 1 3:100,5:200\n");

        for (int type : new int[] {3, 5}) {
            assertEquals(
                    MgGraphLoader.build(plain, 2, 42L, "gaussian", VertexLabelMode.DEGREE)
                            .externalUtilityOf(type),
                    MgGraphLoader.build(weighted, 2, 42L, "gaussian", VertexLabelMode.DEGREE)
                            .externalUtilityOf(type));
        }
    }

    @Test
    void realWeightsRejectAnUnweightedEdge() throws Exception {
        Path file = tmp.resolve("missing.txt");
        Files.writeString(file, "0 1 3:1,5\n");
        assertThrows(IOException.class,
                () -> MgGraphLoader.build(file, 2, 42L, "real", VertexLabelMode.DEGREE));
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
