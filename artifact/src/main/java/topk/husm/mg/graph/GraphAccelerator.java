package topk.husm.mg.graph;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only accelerators layered over a {@link MultiGraph}'s adjacency, kept apart so the
 * graph model stays small. None of them changes a result; they only avoid repeated work:
 *
 * <ul>
 *   <li><b>Neighbour index</b>: (vertex label, edge type, neighbour label) to the sorted
 *       vertices having such an edge, so a candidate domain is a short posting list instead
 *       of a scan over every vertex with the label.</li>
 * </ul>
 *
 * Not thread-safe: mining is single-threaded.
 */
public final class GraphAccelerator {

    private record NeighborKey(int label, int type, int neighborLabel) {
    }

    private static final int[] NO_VERTICES = new int[0];

    private final int vertexCount;
    private final int[] vertexLabels;
    private final int[][] neighborIds;
    private final EdgeBundle[][] neighborBundles;

    private final Map<NeighborKey, int[]> verticesByNeighbor = new HashMap<>();

    /** @param neighborBundles per vertex, the parallel edges to each entry of {@code neighborIds} */
    GraphAccelerator(int[] vertexLabels, int[][] neighborIds, EdgeBundle[][] neighborBundles) {
        this.vertexCount = vertexLabels.length;
        this.vertexLabels = vertexLabels;
        this.neighborIds = neighborIds;
        this.neighborBundles = neighborBundles;
        buildNeighborIndex();
    }

    private void buildNeighborIndex() {
        Map<NeighborKey, List<Integer>> postings = new HashMap<>();
        for (int vertex = 0; vertex < vertexCount; vertex++) {
            for (int index = 0; index < neighborIds[vertex].length; index++) {
                int neighborLabel = vertexLabels[neighborIds[vertex][index]];
                for (int type : neighborBundles[vertex][index].types()) {
                    List<Integer> posting = postings.computeIfAbsent(
                            new NeighborKey(vertexLabels[vertex], type, neighborLabel),
                            key -> new ArrayList<>());
                    // vertices are visited in order, so a repeat can only be the last entry
                    if (posting.isEmpty() || posting.get(posting.size() - 1) != vertex) {
                        posting.add(vertex);
                    }
                }
            }
        }
        postings.forEach((key, posting) -> verticesByNeighbor.put(key,
                posting.stream().mapToInt(Integer::intValue).toArray()));
    }

    /**
     * Vertices labelled {@code label} with at least one {@code type} edge to a vertex
     * labelled {@code neighborLabel}, in ascending order (read-only).
     */
    public int[] verticesWithNeighbor(int label, int type, int neighborLabel) {
        return verticesByNeighbor.getOrDefault(
                new NeighborKey(label, type, neighborLabel), NO_VERTICES);
    }

    /** Ball vertices, ascending; computed by BFS on every call (not cached). */
    public int[] ballVertexArray(int center, int mer) {
        Set<Integer> members = new HashSet<>();
        members.add(center);
        List<Integer> frontier = new ArrayList<>(List.of(center));
        for (int radius = 0; radius < mer; radius++) {
            List<Integer> nextFrontier = new ArrayList<>();
            for (int vertex : frontier) {
                for (int neighbor : neighborIds[vertex]) {
                    if (members.add(neighbor)) nextFrontier.add(neighbor);
                }
            }
            frontier = nextFrontier;
        }
        return members.stream().mapToInt(Integer::intValue).sorted().toArray();
    }

    /** True when {@code vertex} is in {@code ball}, an ascending array from {@link #ballVertexArray}. */
    public static boolean ballContains(int[] ball, int vertex) {
        return Arrays.binarySearch(ball, vertex) >= 0;
    }

    /**
     * Both ESV maxima of one image, computed in a single traversal of the ball exactly like
     * the baseline {@code ValueCompute.segment}:
     *
     * <pre>
     *   out[0] = max external utility over every edge inside the ball
     *   out[1] = same, restricted to edges whose BOTH endpoint labels are &gt;= minLabel
     * </pre>
     *
     * Both entries stay {@code -Infinity} when the ball contains no qualifying edge.
     *
     * @param out caller-supplied scratch pair, so this method allocates nothing
     */
    public void ballMaxima(int center, int mer, int minLabel, double[] out) {
        int[] ball = ballVertexArray(center, mer);
        double bestAll = Double.NEGATIVE_INFINITY;
        double bestAtLeast = Double.NEGATIVE_INFINITY;
        for (int vertex : ball) {
            int[] neighbors = neighborIds[vertex];
            for (int index = 0; index < neighbors.length; index++) {
                int neighbor = neighbors[index];
                if (vertex >= neighbor || !ballContains(ball, neighbor)) continue;
                double utility = neighborBundles[vertex][index].maxExternalUtility();
                if (utility > bestAll) bestAll = utility;
                if (vertexLabels[vertex] >= minLabel && vertexLabels[neighbor] >= minLabel
                        && utility > bestAtLeast) {
                    bestAtLeast = utility;
                }
            }
        }
        out[0] = bestAll;
        out[1] = bestAtLeast;
    }
}
