package topk.husm.mg.graph;

import topk.husm.mg.dfs.VecLabel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Undirected multigraph: parallel edges per vertex pair, grouped by integer type,
 * each instance carrying its own weight (sorted descending per type).
 */
public final class MultiGraph {

    private final int vertexCount;
    private final int[] vertexLabels;
    /** Edge type -> max weight over all edges of that type (the external utility). */
    private final Map<Integer, Double> externalUtilityByType = new HashMap<>();
    private final Map<Integer, List<Integer>> verticesByLabel = new TreeMap<>();
    /** Neighbour index, ball cache and ball-maxima memo (see {@link GraphAccelerator}). */
    private final GraphAccelerator accelerator;
    private final Integer[] boxedVertices;
    /** One bundle per connected vertex pair. */
    private final List<EdgeBundle> bundles = new ArrayList<>();
    /** Per vertex: ascending neighbour ids, and the bundle of each (same order). */
    private final int[][] neighborIds;
    private final EdgeBundle[][] neighborBundles;

    /** Unordered vertex pair, smaller id first (used only while building the graph). */
    private record PairKey(int low, int high) {
        static PairKey of(int x, int y) {
            return new PairKey(Math.min(x, y), Math.max(x, y));
        }
    }

    /** (endpointX, endpointY, type) edge key with value semantics. */
    public record EdgeKey(int endpointX, int endpointY, int type) {
    }

    /**
     * @param vertexLabels vertex labels (0-based vertex ids)
     * @param edges (endpointX,endpointY,type) -&gt; parallel edge weights; self loops are rejected
     */
    public MultiGraph(int[] vertexLabels, Map<EdgeKey, double[]> edges) {
        this.vertexCount = vertexLabels.length;
        this.vertexLabels = vertexLabels.clone();
        this.boxedVertices = new Integer[vertexCount];
        for (int vertex = 0; vertex < vertexCount; vertex++) boxedVertices[vertex] = vertex;

        // pair -> edge type -> weights sorted descending
        Map<PairKey, Map<Integer, double[]>> weightsByPairAndType = new HashMap<>();
        for (Map.Entry<EdgeKey, double[]> entry : edges.entrySet()) {
            EdgeKey key = entry.getKey();
            if (key.endpointX() == key.endpointY()) {
                throw new IllegalArgumentException(
                        "self loop at vertex " + key.endpointX() + " not supported");
            }
            double[] descending = entry.getValue().clone();
            Arrays.sort(descending);
            reverseInPlace(descending);
            weightsByPairAndType.computeIfAbsent(PairKey.of(key.endpointX(), key.endpointY()),
                    pair -> new HashMap<>()).put(key.type(), descending);
            externalUtilityByType.merge(key.type(), descending[0], Math::max);
        }

        // external utilities are final now, so each bundle can carry its max
        List<TreeMap<Integer, EdgeBundle>> adjacency = new ArrayList<>(vertexCount);
        for (int vertex = 0; vertex < vertexCount; vertex++) adjacency.add(new TreeMap<>());
        for (Map.Entry<PairKey, Map<Integer, double[]>> entry : weightsByPairAndType.entrySet()) {
            EdgeBundle bundle = buildBundle(entry.getKey(), entry.getValue());
            bundles.add(bundle);
            adjacency.get(bundle.endpointA()).put(bundle.endpointB(), bundle);
            adjacency.get(bundle.endpointB()).put(bundle.endpointA(), bundle);
        }
        neighborIds = new int[vertexCount][];
        neighborBundles = new EdgeBundle[vertexCount][];
        for (int vertex = 0; vertex < vertexCount; vertex++) {
            TreeMap<Integer, EdgeBundle> neighbors = adjacency.get(vertex);
            neighborIds[vertex] = neighbors.keySet().stream().mapToInt(Integer::intValue).toArray();
            neighborBundles[vertex] = neighbors.values().toArray(new EdgeBundle[0]);
            verticesByLabel.computeIfAbsent(this.vertexLabels[vertex], label -> new ArrayList<>())
                    .add(vertex);
        }
        accelerator = new GraphAccelerator(this.vertexLabels, neighborIds, neighborBundles);
    }

    private EdgeBundle buildBundle(PairKey pair, Map<Integer, double[]> weightsByType) {
        int[] types = weightsByType.keySet().stream().sorted().mapToInt(Integer::intValue).toArray();
        int[] counts = new int[types.length];
        double[][] weights = new double[types.length][];
        double maxExternalUtility = Double.NEGATIVE_INFINITY;
        for (int index = 0; index < types.length; index++) {
            weights[index] = weightsByType.get(types[index]);
            counts[index] = weights[index].length;
            maxExternalUtility = Math.max(maxExternalUtility,
                    externalUtilityByType.get(types[index]));
        }
        return new EdgeBundle(pair.low(), pair.high(), types, counts, weights, maxExternalUtility);
    }

    /**
     * The parallel edges between x and y, or {@code null} when the pair has none. Binary-searches
     * the sorted neighbour list of the endpoint with fewer neighbours.
     */
    private EdgeBundle bundle(int x, int y) {
        int from = neighborIds[x].length <= neighborIds[y].length ? x : y;
        int to = from == x ? y : x;
        int index = Arrays.binarySearch(neighborIds[from], to);
        return index < 0 ? null : neighborBundles[from][index];
    }

    /** Pre-boxed vertex id, so sets of vertices need no per-element Integer allocation. */
    public Integer boxedVertex(int vertex) {
        return boxedVertices[vertex];
    }

    public int vertexCount() {
        return vertexCount;
    }

    public int vertexLabel(int vertex) {
        return vertexLabels[vertex];
    }

    /** Sorted distinct vertex labels present in the graph. */
    public List<Integer> distinctVertexLabels() {
        return new ArrayList<>(verticesByLabel.keySet());
    }

    /** Sorted distinct edge types present anywhere in the graph. */
    public List<Integer> distinctTypes() {
        return new ArrayList<>(new TreeSet<>(externalUtilityByType.keySet()));
    }

    /** Ids of the neighbours of {@code vertex}, as a primitive array (read-only). */
    public int[] neighborIds(int vertex) {
        return neighborIds[vertex];
    }

    /** Vertices carrying {@code label}, in ascending vertex order. */
    public List<Integer> verticesWithLabel(int label) {
        return verticesByLabel.getOrDefault(label, List.of());
    }

    /**
     * Vertices labelled {@code label} with at least one {@code type} edge to a vertex
     * labelled {@code neighborLabel}, in ascending order (read-only).
     */
    public int[] verticesWithNeighbor(int label, int type, int neighborLabel) {
        return accelerator.verticesWithNeighbor(label, type, neighborLabel);
    }

    /** Cached ball vertices, ascending (read-only, do not modify). */
    public int[] ballVertexArray(int center, int mer) {
        return accelerator.ballVertexArray(center, mer);
    }

    /** Empties the ball caches, so that every mining run starts cold. */
    public void clearBallCaches() {
        accelerator.clearBallCaches();
    }

    /** True when {@code vertex} is in {@code ball}, an array returned by {@link #ballVertexArray}. */
    public static boolean ballContains(int[] ball, int vertex) {
        return GraphAccelerator.ballContains(ball, vertex);
    }

    /**
     * Both ESV maxima of one image (all edges in the ball, and edges with both endpoint
     * labels &gt;= {@code minLabel}); see {@link GraphAccelerator#ballMaxima}.
     *
     * @param out caller-supplied scratch pair, so this method allocates nothing
     */
    public void ballMaxima(int center, int mer, int minLabel, double[] out) {
        accelerator.ballMaxima(center, mer, minLabel, out);
    }

    /** True iff every (type,multiplicity) component of {@code edgeLabel} holds between x,y. */
    public boolean edgeLabelSatisfied(int x, int y, VecLabel edgeLabel) {
        EdgeBundle bundle = bundle(x, y);
        return bundle != null && bundle.satisfies(edgeLabel);
    }

    /**
     * Like {@link #edgeLabelSatisfied} for the edge to {@code neighborIds(vertex)[neighborIndex]},
     * without searching for the pair.
     */
    public boolean edgeLabelSatisfiedAt(int vertex, int neighborIndex, VecLabel edgeLabel) {
        return neighborBundles[vertex][neighborIndex].satisfies(edgeLabel);
    }

    /** True iff some neighbour of {@code vertex} has {@code label} and satisfies the edge label. */
    public boolean hasNeighborMatching(int vertex, int label, VecLabel edgeLabel) {
        int[] ids = neighborIds[vertex];
        EdgeBundle[] bundlesOfVertex = neighborBundles[vertex];
        for (int index = 0; index < ids.length; index++) {
            if (vertexLabels[ids[index]] == label && bundlesOfVertex[index].satisfies(edgeLabel)) {
                return true;
            }
        }
        return false;
    }

    /** w(x,y,edgeLabel): sum of the top-{@code multiplicity} weights for each component. */
    public double pairWeight(int x, int y, VecLabel edgeLabel) {
        EdgeBundle bundle = bundle(x, y);
        if (bundle == null) return 0;
        double total = 0;
        for (int index = 0, count = edgeLabel.componentCount(); index < count; index++) {
            VecLabel.Comp component = edgeLabel.component(index);
            int typeIndex = bundle.indexOfType(component.type());
            if (typeIndex < 0) continue;
            for (int rank = 0; rank < component.multiplicity(); rank++) {
                total += bundle.weights()[typeIndex][rank];
            }
        }
        return total;
    }

    /** Max weight of a type anywhere in the graph (the external utility of the type). */
    public double externalUtilityOf(int type) {
        Double utility = externalUtilityByType.get(type);
        return utility == null ? Double.NEGATIVE_INFINITY : utility;
    }

    /** Max external utility over the types present between x,y. */
    public double maxExternalUtility(int x, int y) {
        EdgeBundle bundle = bundle(x, y);
        return bundle == null ? Double.NEGATIVE_INFINITY : bundle.maxExternalUtility();
    }

    /** Number of parallel edges of {@code type} between x,y (0 if none). */
    public int parallelEdgeCount(int x, int y, int type) {
        EdgeBundle bundle = bundle(x, y);
        if (bundle == null) return 0;
        int typeIndex = bundle.indexOfType(type);
        return typeIndex < 0 ? 0 : bundle.counts()[typeIndex];
    }

    /** All per-instance edge weights, flattened (for offline analysis). */
    public double[] allWeightsFlat() {
        return bundles.stream()
                .flatMap(bundle -> Arrays.stream(bundle.weights()))
                .flatMapToDouble(Arrays::stream)
                .toArray();
    }

    /** One 1-edge seed type, with {@code labelLow <= labelHigh}. */
    public record SeedType(int labelLow, VecLabel edgeLabel, int labelHigh)
            implements Comparable<SeedType> {
        /** HUSM/gSpan order of 1-edge types: {@code (la, le, lb)}. */
        @Override
        public int compareTo(SeedType other) {
            if (labelLow != other.labelLow) return Integer.compare(labelLow, other.labelLow);
            int comparison = edgeLabel.compareTo(other.edgeLabel);
            if (comparison != 0) return comparison;
            return Integer.compare(labelHigh, other.labelHigh);
        }
    }

    /**
     * All 1-edge types allowed by the data, over every combination of parallel edges.
     *
     * <p>Returned in HUSM/gSpan order: ascending {@code (labelLow, edgeLabel, labelHigh)},
     * the multigraph analogue of the baseline's {@code TreeSet<EdgeType>} over
     * {@code (la, le, lb)}. Root enumeration, forward extensions and the per-label-pair
     * backward lists all inherit this order, so the traversal visits candidates in the
     * same order as Algorithms 1-2 of the paper instead of hash order.
     */
    public Set<SeedType> seedTypes() {
        Set<SeedType> result = new TreeSet<>();
        for (EdgeBundle bundle : bundles) {
            int labelA = vertexLabels[bundle.endpointA()];
            int labelB = vertexLabels[bundle.endpointB()];
            int labelLow = Math.min(labelA, labelB);
            int labelHigh = Math.max(labelA, labelB);
            List<int[]> availableByType = new ArrayList<>(bundle.types().length);
            int totalParallelEdges = 0;
            for (int index = 0; index < bundle.types().length; index++) {
                availableByType.add(new int[] {bundle.types()[index], bundle.counts()[index]});
                totalParallelEdges += bundle.counts()[index];
            }
            generateEdgeLabelVectors(availableByType, 0, totalParallelEdges,
                    new ArrayList<>(), components -> {
                        if (components.isEmpty()) return;
                        result.add(new SeedType(labelLow, VecLabel.of(components), labelHigh));
                    });
        }
        return result;
    }

    /**
     * Enumerates every non-empty (type,multiplicity) combination that fits in
     * {@code remainingMultiplicity} parallel edges.
     */
    private static void generateEdgeLabelVectors(List<int[]> availableByType, int typeIndex,
                                                 int remainingMultiplicity,
                                                 List<VecLabel.Comp> currentComponents,
                                                 Consumer<List<VecLabel.Comp>> emit) {
        if (typeIndex == availableByType.size()) {
            emit.accept(currentComponents);
            return;
        }
        generateEdgeLabelVectors(availableByType, typeIndex + 1, remainingMultiplicity,
                currentComponents, emit); // skip this type
        int type = availableByType.get(typeIndex)[0];
        int available = availableByType.get(typeIndex)[1];
        for (int multiplicity = 1; multiplicity <= Math.min(available, remainingMultiplicity);
                multiplicity++) {
            currentComponents.add(new VecLabel.Comp(type, multiplicity));
            generateEdgeLabelVectors(availableByType, typeIndex + 1,
                    remainingMultiplicity - multiplicity, currentComponents, emit);
            currentComponents.remove(currentComponents.size() - 1);
        }
    }

    private static void reverseInPlace(double[] values) {
        for (int low = 0, high = values.length - 1; low < high; low++, high--) {
            double swap = values[low];
            values[low] = values[high];
            values[high] = swap;
        }
    }
}
