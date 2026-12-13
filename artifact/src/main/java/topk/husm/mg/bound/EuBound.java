package topk.husm.mg.bound;

import topk.husm.mg.graph.MultiGraph;

/** EU(P) = sum of the top-CMNI(P) of the per-ball maxima (all edges). */
public final class EuBound extends BallMaximaBound {

    EuBound(MultiGraph graph, int mer) {
        super(graph, mer);
    }

    @Override
    double fold(BallMaxima maxima, int support) {
        return TopKSum.of(maxima.all(), maxima.allCount(), support);
    }
}
