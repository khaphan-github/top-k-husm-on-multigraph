package topk.husm.mg.dfs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimum DFS code under gSpan lexicographic order (Yan &amp; Han 2002), comparing edge
 * labels with {@link VecLabel#compareTo}. Each vertex pair has at most one edge; the
 * multiplicity lives inside {@link VecLabel}.
 */
public final class MgMinCode {

    private MgMinCode() {
    }

    /** One neighbour of a pattern vertex inside the pattern graph. */
    private record PatternNeighbor(int vertex, VecLabel edgeLabel, int edgeId) {
    }

    /** The label of the pattern edge between an unordered vertex pair, plus its edge id. */
    private record LabelledEdge(VecLabel edgeLabel, int edgeId) {
    }

    /** A partial embedding of the code being built into the pattern graph. */
    private record Projection(int[] patternToGraphVertex, boolean[] graphVertexMapped,
                              boolean[] edgeConsumed) {

        Projection withBackward(int edgeId) {
            boolean[] consumed = edgeConsumed.clone();
            consumed[edgeId] = true;
            return new Projection(patternToGraphVertex, graphVertexMapped, consumed);
        }

        Projection withForward(int codeVertex, int graphVertex, int edgeId) {
            int[] mapping = patternToGraphVertex.clone();
            mapping[codeVertex] = graphVertex;
            boolean[] mapped = graphVertexMapped.clone();
            mapped[graphVertex] = true;
            boolean[] consumed = edgeConsumed.clone();
            consumed[edgeId] = true;
            return new Projection(mapping, mapped, consumed);
        }
    }

    /** The pattern graph being canonicalised, with the lookups the search needs. */
    private record PatternGraph(int[] labels, int edgeCount, List<PatternNeighbor>[] neighbors,
                                Map<Long, LabelledEdge> edgeByPair) {

        @SuppressWarnings("unchecked")
        static PatternGraph of(int[] labels, List<MgEdge> edges) {
            List<PatternNeighbor>[] neighbors = new List[labels.length];
            for (int vertex = 0; vertex < labels.length; vertex++) neighbors[vertex] = new ArrayList<>();
            Map<Long, LabelledEdge> edgeByPair = new HashMap<>();
            for (int edgeId = 0; edgeId < edges.size(); edgeId++) {
                MgEdge edge = edges.get(edgeId);
                neighbors[edge.fromVertex()].add(
                        new PatternNeighbor(edge.toVertex(), edge.edgeLabel(), edgeId));
                neighbors[edge.toVertex()].add(
                        new PatternNeighbor(edge.fromVertex(), edge.edgeLabel(), edgeId));
                edgeByPair.put(pairKey(edge.fromVertex(), edge.toVertex()),
                        new LabelledEdge(edge.edgeLabel(), edgeId));
            }
            return new PatternGraph(labels, edges.size(), neighbors, edgeByPair);
        }
    }

    /** The chosen next tuple plus the projections that still realise the code with it. */
    private record Step(MgEdgeTuple extension, List<Projection> projections) {
    }

    public static boolean isMin(MgDFSCode code) {
        return minCodeOf(code.labels(), code.patternEdges()).equals(code.edges());
    }

    public static List<MgEdgeTuple> minCodeOf(int[] labels, List<MgEdge> edges) {
        if (edges.isEmpty()) return List.of();
        PatternGraph graph = PatternGraph.of(labels, edges);

        MgEdgeTuple first = smallestFirstEdge(graph);
        List<MgEdgeTuple> code = new ArrayList<>();
        code.add(first);
        List<Projection> projections = initialProjections(graph, first);

        // grow one minimal edge at a time until all pattern edges are used
        while (code.size() < graph.edgeCount()) {
            MgDFSCode partialCode = MgDFSCode.of(code);
            Step step = smallestBackwardStep(graph, partialCode, projections);
            if (step == null) step = smallestForwardStep(graph, partialCode, projections);
            if (step == null) throw new IllegalStateException("pattern graph is not connected");
            code.add(step.extension());
            projections = step.projections();
        }
        return code;
    }

    /** Step 0: the smallest 1-edge tuple over both orientations of every pattern edge. */
    private static MgEdgeTuple smallestFirstEdge(PatternGraph graph) {
        int[] labels = graph.labels();
        int fromLabel = 0;
        int toLabel = 0;
        VecLabel edgeLabel = null;
        for (int vertex = 0; vertex < labels.length; vertex++) {
            for (PatternNeighbor neighbor : graph.neighbors()[vertex]) {
                if (edgeLabel == null || compareFirstEdge(labels[vertex], neighbor.edgeLabel(),
                        labels[neighbor.vertex()], fromLabel, edgeLabel, toLabel) < 0) {
                    fromLabel = labels[vertex];
                    edgeLabel = neighbor.edgeLabel();
                    toLabel = labels[neighbor.vertex()];
                }
            }
        }
        return new MgEdgeTuple(0, 1, fromLabel, edgeLabel, toLabel);
    }

    /** Every embedding of the first tuple into the pattern graph. */
    private static List<Projection> initialProjections(PatternGraph graph, MgEdgeTuple first) {
        int[] labels = graph.labels();
        List<Projection> projections = new ArrayList<>();
        for (int vertex = 0; vertex < labels.length; vertex++) {
            for (PatternNeighbor neighbor : graph.neighbors()[vertex]) {
                int other = neighbor.vertex();
                if (labels[vertex] != first.fromLabel() || labels[other] != first.toLabel()
                        || !neighbor.edgeLabel().equals(first.edgeLabel())) {
                    continue;
                }
                int[] mapping = new int[labels.length];
                Arrays.fill(mapping, -1);
                mapping[0] = vertex;
                mapping[1] = other;
                boolean[] mapped = new boolean[labels.length];
                mapped[vertex] = true;
                mapped[other] = true;
                boolean[] consumed = new boolean[graph.edgeCount()];
                consumed[neighbor.edgeId()] = true;
                projections.add(new Projection(mapping, mapped, consumed));
            }
        }
        return projections;
    }

    /**
     * Backward edge from the rightmost vertex, smaller target vertex first; the first target
     * that any projection can close wins, with its smallest edge label. {@code null} if none.
     */
    private static Step smallestBackwardStep(PatternGraph graph, MgDFSCode partialCode,
                                             List<Projection> projections) {
        int[] rightmostPath = partialCode.rightmostPath();
        int rightmostVertex = partialCode.rightmostVertex();
        for (int pathIndex = rightmostPath.length - 1; pathIndex >= 0; pathIndex--) {
            int targetVertex = rightmostPath[pathIndex];
            if (targetVertex == rightmostVertex
                    || partialCode.containsEdge(rightmostVertex, targetVertex)) {
                continue;
            }
            VecLabel bestEdgeLabel = null;
            List<Projection> supporting = new ArrayList<>();
            for (Projection projection : projections) {
                int mappedFrom = projection.patternToGraphVertex()[rightmostVertex];
                int mappedTo = projection.patternToGraphVertex()[targetVertex];
                LabelledEdge found = graph.edgeByPair().get(pairKey(mappedFrom, mappedTo));
                if (found == null || projection.edgeConsumed()[found.edgeId()]) continue;
                if (bestEdgeLabel == null || found.edgeLabel().compareTo(bestEdgeLabel) < 0) {
                    bestEdgeLabel = found.edgeLabel();
                    supporting.clear();
                }
                if (found.edgeLabel().equals(bestEdgeLabel)) {
                    supporting.add(projection.withBackward(found.edgeId()));
                }
            }
            if (bestEdgeLabel != null) {
                return new Step(new MgEdgeTuple(rightmostVertex, targetVertex,
                        partialCode.vertexLabel(rightmostVertex), bestEdgeLabel,
                        partialCode.vertexLabel(targetVertex)), supporting);
            }
        }
        return null;
    }

    /**
     * Forward edge to a new vertex from a rightmost-path vertex, deeper source first; the
     * first source with any unmapped neighbour wins, with the smallest (edge label, new-vertex
     * label). {@code null} if none.
     */
    private static Step smallestForwardStep(PatternGraph graph, MgDFSCode partialCode,
                                            List<Projection> projections) {
        int[] rightmostPath = partialCode.rightmostPath();
        int newVertex = partialCode.nVertices();
        for (int sourceVertex : rightmostPath) {
            VecLabel bestEdgeLabel = null;
            int bestCandidateLabel = Integer.MAX_VALUE;
            List<Projection> supporting = new ArrayList<>();
            for (Projection projection : projections) {
                int mappedVertex = projection.patternToGraphVertex()[sourceVertex];
                for (PatternNeighbor neighbor : graph.neighbors()[mappedVertex]) {
                    int candidateVertex = neighbor.vertex();
                    if (projection.graphVertexMapped()[candidateVertex]) continue;
                    VecLabel edgeLabel = neighbor.edgeLabel();
                    int candidateLabel = graph.labels()[candidateVertex];
                    int comparison = bestEdgeLabel == null
                            ? -1 : edgeLabel.compareTo(bestEdgeLabel);
                    if (comparison < 0 || (comparison == 0 && candidateLabel < bestCandidateLabel)) {
                        bestEdgeLabel = edgeLabel;
                        bestCandidateLabel = candidateLabel;
                        supporting.clear();
                    }
                    if (edgeLabel.equals(bestEdgeLabel) && candidateLabel == bestCandidateLabel) {
                        supporting.add(projection.withForward(newVertex, candidateVertex,
                                neighbor.edgeId()));
                    }
                }
            }
            if (bestEdgeLabel != null) {
                return new Step(new MgEdgeTuple(sourceVertex, newVertex,
                        partialCode.vertexLabel(sourceVertex), bestEdgeLabel,
                        bestCandidateLabel), supporting);
            }
        }
        return null;
    }

    /** Order of two 1-edge tuples: label(from), then edge label, then label(to). */
    private static int compareFirstEdge(int fromLabel1, VecLabel edgeLabel1, int toLabel1,
                                        int fromLabel2, VecLabel edgeLabel2, int toLabel2) {
        if (fromLabel1 != fromLabel2) return Integer.compare(fromLabel1, fromLabel2);
        int comparison = edgeLabel1.compareTo(edgeLabel2);
        if (comparison != 0) return comparison;
        return Integer.compare(toLabel1, toLabel2);
    }

    private static long pairKey(int firstVertex, int secondVertex) {
        int low = Math.min(firstVertex, secondVertex);
        int high = Math.max(firstVertex, secondVertex);
        return ((long) low << 32) | (high & 0xffffffffL);
    }
}
