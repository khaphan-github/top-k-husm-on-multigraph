package topk.husm.mg.bound;

import topk.husm.mg.graph.MultiGraph;

/**
 * A bound folded from the per-image ball maxima: one traversal of each image ball, then
 * {@link #fold}.
 */
abstract class BallMaximaBound implements PruningBound {
    private final MultiGraph graph;
    private final int mer;

    BallMaximaBound(MultiGraph graph, int mer) {
        this.graph = graph;
        this.mer = mer;
    }

    @Override
    public final double compute(BoundInput pattern) {
        BallMaxima maxima = new BallMaxima(pattern.rootImages().size());
        double[] ball = new double[2]; // [all-label max, filtered max] of one ball
        for (int center : pattern.rootImages()) {
            graph.accelerator.ballMaxima(center, mer, pattern.rootLabel(), ball);
            maxima.add(ball[0], ball[1]);
        }
        return fold(maxima, pattern.support());
    }

    abstract double fold(BallMaxima maxima, int support);
}
