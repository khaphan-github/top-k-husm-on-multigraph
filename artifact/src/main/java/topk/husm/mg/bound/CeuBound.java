package topk.husm.mg.bound;

import topk.husm.mg.graph.MultiGraph;

/**
 * CEU(P) = EU restricted to edges whose BOTH endpoint labels are {@code >= label(v0)}.
 * Sound because in a minimum DFS code {@code v0} carries the minimum pattern label.
 */
public final class CeuBound extends BallMaximaBound {

    CeuBound(MultiGraph graph, int mer) {
        super(graph, mer);
    }

    @Override
    double fold(BallMaxima maxima, int support) {
        return TopKSum.of(maxima.ge(), maxima.geCount(), support);
    }
}
