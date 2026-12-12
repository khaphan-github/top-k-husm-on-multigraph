package topk.husm.mg.csp;

import topk.husm.mg.dfs.MgEdge;
import topk.husm.mg.dfs.VecLabel;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.log.MgLog;
import topk.husm.mg.log.MgProfile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Exact image sets of all MER-valid occurrences of a pattern, using GraMi-style
 * cross-marking. Precondition: pattern vertices are in DFS-code order.
 */
public final class MgOccurrences {

    private MgOccurrences() {
    }

    /** One neighbour of a pattern vertex: the other endpoint plus the edge label to satisfy. */
    private record Neighbor(int vertex, VecLabel edgeLabel) {
    }

    public static CMNITable images(MultiGraph graph, int[] vertexLabels, List<MgEdge> patternEdges,
                                   int mer) {
        return images(graph, vertexLabels, patternEdges, mer, null);
    }

    /**
     * Uses the parent image table as initial domains; the appended edge is the only new
     * constraint, so only its endpoints are re-filtered.
     */
    public static CMNITable images(MultiGraph graph, int[] vertexLabels, List<MgEdge> patternEdges,
                                   int mer, CMNITable parentImages) {
        MgProfile.begin();
        int vertexCount = vertexLabels.length;
        @SuppressWarnings("unchecked")
        List<Neighbor>[] neighbors = new List[vertexCount];
        for (int vertex = 0; vertex < vertexCount; vertex++) neighbors[vertex] = new ArrayList<>();
        for (MgEdge edge : patternEdges) {
            neighbors[edge.fromVertex()].add(new Neighbor(edge.toVertex(), edge.edgeLabel()));
            neighbors[edge.toVertex()].add(new Neighbor(edge.fromVertex(), edge.edgeLabel()));
        }

        // For vertices incident to the appended edge, filter parent images by that edge only.
        // Other vertices keep their parent domains.
        MgEdge appendedEdge = (parentImages != null && !patternEdges.isEmpty())
                ? patternEdges.get(patternEdges.size() - 1) : null;
        MgProfile.begin();
        List<Set<Integer>> domains = new ArrayList<>(vertexCount);
        for (int vertex = 0; vertex < vertexCount; vertex++) {
            Set<Integer> domain = new HashSet<>();
            boolean seededFromParent = parentImages != null && vertex < parentImages.nColumns();
            boolean touchedByAppendedEdge = appendedEdge != null
                    && (vertex == appendedEdge.fromVertex() || vertex == appendedEdge.toVertex());
            if (seededFromParent && touchedByAppendedEdge) {
                int otherVertex = vertex == appendedEdge.fromVertex()
                        ? appendedEdge.toVertex() : appendedEdge.fromVertex();
                int otherLabel = vertexLabels[otherVertex];
                for (int graphVertex : parentImages.images(vertex)) {
                    if (graph.hasNeighborMatching(graphVertex, otherLabel,
                            appendedEdge.edgeLabel())) {
                        domain.add(graph.boxedVertex(graphVertex));
                    }
                }
            } else if (seededFromParent) {
                domain.addAll(parentImages.images(vertex));
            } else {
                for (int graphVertex : smallestPosting(graph, vertexLabels, vertex,
                        neighbors[vertex])) {
                    if (matchesAllNeighbors(graph, graphVertex, vertexLabels, neighbors[vertex])) {
                        domain.add(graph.boxedVertex(graphVertex));
                    }
                }
            }
            domains.add(domain);
        }
        MgProfile.end("occ/domains");

        // dfsParent[v] = the earliest pattern vertex adjacent to v; the search maps it first and
        // takes candidates from its neighbour list. The other earlier neighbours are checked
        // pair by pair.
        int[] dfsParent = new int[vertexCount]; // dfsParent[0] unused
        VecLabel[] parentEdgeLabel = new VecLabel[vertexCount];
        List<List<Neighbor>> otherEarlierNeighbors = new ArrayList<>(vertexCount);
        for (int vertex = 0; vertex < vertexCount; vertex++) {
            Neighbor parent = null;
            for (Neighbor neighbor : neighbors[vertex]) {
                if (neighbor.vertex() < vertex
                        && (parent == null || neighbor.vertex() < parent.vertex())) {
                    parent = neighbor;
                }
            }
            List<Neighbor> others = new ArrayList<>();
            for (Neighbor neighbor : neighbors[vertex]) {
                if (neighbor.vertex() < vertex && neighbor != parent) others.add(neighbor);
            }
            otherEarlierNeighbors.add(others);
            if (vertex > 0) {
                if (parent == null) {
                    throw new IllegalStateException("pattern vertex " + vertex
                            + " has no earlier neighbour"
                            + " -- edges are not in DFS-code order");
                }
                dfsParent[vertex] = parent.vertex();
                parentEdgeLabel[vertex] = parent.edgeLabel();
            }
        }

        List<Set<Integer>> confirmedImages = new ArrayList<>(vertexCount);
        for (int vertex = 0; vertex < vertexCount; vertex++) confirmedImages.add(new HashSet<>());

        OccurrenceSearch search = new OccurrenceSearch(graph, mer, domains, dfsParent,
                parentEdgeLabel, otherEarlierNeighbors, vertexCount);
        MgProfile.begin();
        for (int patternVertex = 0; patternVertex < vertexCount; patternVertex++) {
            for (int graphVertex : new ArrayList<>(domains.get(patternVertex))) {
                if (confirmedImages.get(patternVertex).contains(graphVertex)) continue;
                int[] occurrence = search.solve(patternVertex, graphVertex);
                if (occurrence == null) {
                    domains.get(patternVertex).remove(graph.boxedVertex(graphVertex));
                } else {
                    for (int vertex = 0; vertex < vertexCount; vertex++) {
                        confirmedImages.get(vertex).add(graph.boxedVertex(occurrence[vertex]));
                    }
                }
            }
        }
        MgProfile.end("occ/solve");
        if (MgLog.isTrace()) {
            MgLog.trace("images: vertices=%d edges=%d mer=%d incremental=%s domains=%s"
                            + " -> images=%s steps=%d",
                    vertexCount, patternEdges.size(), mer, parentImages != null,
                    CMNITable.formatSizes(domains), CMNITable.formatSizes(confirmedImages),
                    search.stepCount);
        }
        MgProfile.end("occ");
        return new CMNITable(confirmedImages);
    }

    /** True when {@code graphVertex} has a matching neighbour for every pattern neighbour. */
    private static boolean matchesAllNeighbors(MultiGraph graph, int graphVertex,
                                               int[] vertexLabels, List<Neighbor> neighbors) {
        for (Neighbor neighbor : neighbors) {
            if (!graph.hasNeighborMatching(graphVertex, vertexLabels[neighbor.vertex()],
                    neighbor.edgeLabel())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Candidates for {@code patternVertex}: the shortest index posting over all of its
     * (neighbour label, edge type) constraints. Every valid image is in each posting, so
     * the shortest one is a complete candidate list; the caller still checks them all.
     */
    private static int[] smallestPosting(MultiGraph graph, int[] vertexLabels, int patternVertex,
                                         List<Neighbor> neighbors) {
        int[] smallest = null;
        for (Neighbor neighbor : neighbors) {
            VecLabel edgeLabel = neighbor.edgeLabel();
            for (int index = 0; index < edgeLabel.componentCount(); index++) {
                int[] posting = graph.verticesWithNeighbor(vertexLabels[patternVertex],
                        edgeLabel.component(index).type(), vertexLabels[neighbor.vertex()]);
                if (smallest == null || posting.length < smallest.length) smallest = posting;
            }
        }
        // a vertex without pattern edges has no constraint to index on
        return smallest != null ? smallest
                : graph.verticesWithLabel(vertexLabels[patternVertex]).stream()
                        .mapToInt(Integer::intValue).toArray();
    }

    /**
     * Backtracking search for one MER-valid occurrence in which pattern vertex
     * {@code forcedPatternVertex} is mapped to graph vertex {@code forcedGraphVertex}.
     */
    private static final class OccurrenceSearch {
        private final MultiGraph graph;
        private final int mer;
        private final List<Set<Integer>> domains;
        private final int[] dfsParent;
        private final VecLabel[] parentEdgeLabel;
        private final List<List<Neighbor>> otherEarlierNeighbors;
        private final int vertexCount;
        private final boolean countSteps;
        /** mapping[patternVertex] = graph vertex, or -1 while unmapped. */
        private final int[] mapping;
        private long stepCount;
        private int forcedPatternVertex;
        private int forcedGraphVertex;
        /** Ball of mapping[0], set when the search reaches pattern vertex 1. */
        private int[] ball;

        OccurrenceSearch(MultiGraph graph, int mer, List<Set<Integer>> domains, int[] dfsParent,
                         VecLabel[] parentEdgeLabel, List<List<Neighbor>> otherEarlierNeighbors,
                         int vertexCount) {
            this.graph = graph;
            this.mer = mer;
            this.domains = domains;
            this.dfsParent = dfsParent;
            this.parentEdgeLabel = parentEdgeLabel;
            this.otherEarlierNeighbors = otherEarlierNeighbors;
            this.vertexCount = vertexCount;
            this.countSteps = MgLog.isTrace();
            this.mapping = new int[vertexCount];
        }

        /** @return a complete mapping, or {@code null} when no occurrence exists */
        int[] solve(int forcedPatternVertex, int forcedGraphVertex) {
            this.forcedPatternVertex = forcedPatternVertex;
            this.forcedGraphVertex = forcedGraphVertex;
            Arrays.fill(mapping, -1);
            return search(0) ? mapping.clone() : null;
        }

        private boolean search(int patternVertex) {
            if (countSteps) stepCount++;
            if (patternVertex == vertexCount) return true;
            if (patternVertex == 0) return searchFirstVertex();
            // Every later vertex must lie in the ball of mapping[0].
            if (patternVertex == 1) ball = graph.ballVertexArray(mapping[0], mer);
            int parentVertex = mapping[dfsParent[patternVertex]];
            // neighbours of mapping[0] are always inside its ball (mer >= 1)
            boolean parentIsCenter = dfsParent[patternVertex] == 0 && mer >= 1;
            int[] candidateVertices = graph.neighborIds(parentVertex);
            for (int candidateIndex = 0; candidateIndex < candidateVertices.length;
                    candidateIndex++) {
                int graphVertex = candidateVertices[candidateIndex];
                if (patternVertex == forcedPatternVertex && graphVertex != forcedGraphVertex) {
                    continue;
                }
                if (isVertexAlreadyMapped(graphVertex, patternVertex)) continue;
                if (!domains.get(patternVertex).contains(graph.boxedVertex(graphVertex))) continue;
                if (!graph.edgeLabelSatisfiedAt(parentVertex, candidateIndex,
                        parentEdgeLabel[patternVertex])) {
                    continue;
                }
                if (!otherEarlierNeighborsCompatible(patternVertex, graphVertex)) continue;
                if (!parentIsCenter && !MultiGraph.ballContains(ball, graphVertex)) continue;
                mapping[patternVertex] = graphVertex;
                if (search(patternVertex + 1)) return true;
                mapping[patternVertex] = -1;
            }
            return false;
        }

        private boolean searchFirstVertex() {
            if (forcedPatternVertex == 0) {
                if (!domains.get(0).contains(forcedGraphVertex)) return false;
                mapping[0] = forcedGraphVertex;
                if (search(1)) return true;
                mapping[0] = -1;
                return false;
            }
            // mapping[0] may map to any in-ball vertex, in cached ball order.
            for (int graphVertex : graph.ballVertexArray(forcedGraphVertex, mer)) {
                if (!domains.get(0).contains(graphVertex)) continue;
                mapping[0] = graphVertex;
                if (search(1)) return true;
                mapping[0] = -1;
            }
            return false;
        }

        /** True when {@code graphVertex} is already used by one of mapping[0..upto-1]. */
        private boolean isVertexAlreadyMapped(int graphVertex, int upto) {
            for (int index = 0; index < upto; index++) {
                if (mapping[index] == graphVertex) return true;
            }
            return false;
        }

        /** True when every earlier neighbour other than the DFS parent stays compatible. */
        private boolean otherEarlierNeighborsCompatible(int patternVertex, int graphVertex) {
            for (Neighbor neighbor : otherEarlierNeighbors.get(patternVertex)) {
                if (!graph.edgeLabelSatisfied(mapping[neighbor.vertex()], graphVertex,
                        neighbor.edgeLabel())) {
                    return false;
                }
            }
            return true;
        }
    }
}
