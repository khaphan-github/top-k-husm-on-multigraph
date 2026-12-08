package topk.husm.mg.graph;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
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
 *   <li><b>Ball cache</b>: BFS balls in an LRU bounded by {@code -Dmg.ballCacheMb}
 *       (default 256 MB), so heap use cannot grow without limit.</li>
 *   <li><b>Active ball view</b>: O(1) membership test for one ball at a time.</li>
 *   <li><b>Ball maxima memo</b>: the two ESV maxima per centre and MER.</li>
 * </ul>
 *
 * Not thread-safe: mining is single-threaded.
 */
final class GraphAccelerator {

    /** Maximum external utility of the edges between two vertices. */
    @FunctionalInterface
    interface PairUtility {
        double of(int x, int y);
    }

    private record NeighborKey(int label, int type, int neighborLabel) {
    }

    private static final int[] NO_VERTICES = new int[0];
    /** Approximate per-entry overhead (key, node, array header), in vertex ids. */
    private static final int BALL_ENTRY_OVERHEAD = 24;

    private final int vertexCount;
    private final int[] vertexLabels;
    private final int[][] neighborIds;
    private final PairUtility pairUtility;

    private final Map<NeighborKey, int[]> verticesByNeighbor = new HashMap<>();

    /** LRU cache of balls (access order), bounded by {@link #ballCacheCapacity}. */
    private final LinkedHashMap<Long, int[]> ballCache = new LinkedHashMap<>(16, 0.75f, true);
    /** Budget in cached vertex ids. */
    private final long ballCacheCapacity =
            Long.getLong("mg.ballCacheMb", 256L) * 1024 * 1024 / Integer.BYTES;
    private long ballCacheSize;

    /** mer -> two ball maxima per centre, for minLabel = label(centre); NaN = not computed. */
    private final Map<Integer, double[]> ballMaximaCache = new HashMap<>();

    // One active ball membership view at a time.
    private final int[] ballMembershipStamp;
    private int ballMembershipGeneration;

    /**
     * @param neighborPairSlots per vertex, the pair slot of each entry of {@code neighborIds}
     * @param pairTypes         per pair slot, the edge types present
     */
    GraphAccelerator(int[] vertexLabels, int[][] neighborIds, int[][] neighborPairSlots,
                     int[][] pairTypes, PairUtility pairUtility) {
        this.vertexCount = vertexLabels.length;
        this.vertexLabels = vertexLabels;
        this.neighborIds = neighborIds;
        this.pairUtility = pairUtility;
        this.ballMembershipStamp = new int[vertexCount];
        buildNeighborIndex(neighborPairSlots, pairTypes);
    }

    private void buildNeighborIndex(int[][] neighborPairSlots, int[][] pairTypes) {
        Map<NeighborKey, List<Integer>> postings = new HashMap<>();
        for (int vertex = 0; vertex < vertexCount; vertex++) {
            for (int index = 0; index < neighborIds[vertex].length; index++) {
                int neighborLabel = vertexLabels[neighborIds[vertex][index]];
                for (int type : pairTypes[neighborPairSlots[vertex][index]]) {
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
    int[] verticesWithNeighbor(int label, int type, int neighborLabel) {
        return verticesByNeighbor.getOrDefault(
                new NeighborKey(label, type, neighborLabel), NO_VERTICES);
    }

    /** Cached ball vertices (read-only, do not modify). */
    int[] ballVertexArray(int center, int mer) {
        long key = ballKey(center, mer);
        int[] cached = ballCache.get(key);
        if (cached == null) {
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
            cached = members.stream().mapToInt(Integer::intValue).toArray();
            ballCache.put(key, cached);
            ballCacheSize += cached.length + BALL_ENTRY_OVERHEAD;
            evictBalls();
        }
        return cached;
    }

    /** Drops least recently used balls until the cache fits; evicted arrays stay valid. */
    private void evictBalls() {
        Iterator<int[]> eldest = ballCache.values().iterator();
        while (ballCacheSize > ballCacheCapacity && eldest.hasNext()) {
            ballCacheSize -= eldest.next().length + BALL_ENTRY_OVERHEAD;
            eldest.remove();
        }
    }

    /** Empties the ball caches, so that every mining run starts cold. */
    void clearBallCaches() {
        ballCache.clear();
        ballCacheSize = 0;
        ballMaximaCache.clear();
    }

    /**
     * Makes the ball of {@code center} the active membership view and returns its cached
     * vertex list. Only one view is active at a time; a nested call replaces it.
     */
    int[] activateBallView(int center, int mer) {
        int[] ball = ballVertexArray(center, mer);
        if (++ballMembershipGeneration == Integer.MAX_VALUE) {
            Arrays.fill(ballMembershipStamp, 0);
            ballMembershipGeneration = 1;
        }
        for (int vertex : ball) ballMembershipStamp[vertex] = ballMembershipGeneration;
        return ball;
    }

    /** True when {@code vertex} is inside the ball passed to the last {@link #activateBallView}. */
    boolean isInActiveBall(int vertex) {
        return ballMembershipStamp[vertex] == ballMembershipGeneration;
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
     * The miner always asks with {@code minLabel == label(center)}, so that case is memoised
     * per centre (unlike the baseline). A memo hit leaves the active ball unchanged.
     *
     * @param out caller-supplied scratch pair, so this method allocates nothing
     */
    void ballMaxima(int center, int mer, int minLabel, double[] out) {
        double[] memo = minLabel != vertexLabels[center] ? null
                : ballMaximaCache.computeIfAbsent(mer, key -> {
                    double[] empty = new double[2 * vertexCount];
                    Arrays.fill(empty, Double.NaN);
                    return empty;
                });
        if (memo != null && !Double.isNaN(memo[2 * center])) {
            out[0] = memo[2 * center];
            out[1] = memo[2 * center + 1];
            return;
        }
        int[] ball = activateBallView(center, mer);
        double bestAll = Double.NEGATIVE_INFINITY;
        double bestAtLeast = Double.NEGATIVE_INFINITY;
        for (int vertex : ball) {
            for (int neighbor : neighborIds[vertex]) {
                if (vertex >= neighbor || !isInActiveBall(neighbor)) continue;
                double utility = pairUtility.of(vertex, neighbor);
                if (utility > bestAll) bestAll = utility;
                if (vertexLabels[vertex] >= minLabel && vertexLabels[neighbor] >= minLabel
                        && utility > bestAtLeast) {
                    bestAtLeast = utility;
                }
            }
        }
        out[0] = bestAll;
        out[1] = bestAtLeast;
        if (memo != null) {
            memo[2 * center] = bestAll;
            memo[2 * center + 1] = bestAtLeast;
        }
    }

    /** Cache key of one ball: (center, mer) packed into a long. */
    private static long ballKey(int center, int mer) {
        return ((long) center << 32) | (mer & 0xffffffffL);
    }
}
