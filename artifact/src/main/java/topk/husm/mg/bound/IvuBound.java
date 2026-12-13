package topk.husm.mg.bound;

import topk.husm.mg.graph.MultiGraph;

/** IVU(P) = sum over ESVs of the max external utility inside each ball. */
public final class IvuBound extends BallMaximaBound {

    IvuBound(MultiGraph graph, int mer) {
        super(graph, mer);
    }

    @Override
    double fold(BallMaxima maxima, int support) {
        double[] values = maxima.all();
        double total = 0;
        for (int index = 0, len = maxima.allCount(); index < len; index++) total += values[index];
        return total;
    }
}
