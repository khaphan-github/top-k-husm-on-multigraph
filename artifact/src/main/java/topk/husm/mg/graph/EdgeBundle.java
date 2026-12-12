package topk.husm.mg.graph;

import topk.husm.mg.dfs.VecLabel;

/**
 * All parallel edges between one unordered vertex pair, grouped by edge type.
 *
 * @param endpointA          smaller endpoint id
 * @param endpointB          larger endpoint id
 * @param types              sorted edge types present
 * @param counts             parallel-edge count per type (same order as {@code types})
 * @param weights            per type, the edge weights sorted descending
 * @param maxExternalUtility max external utility over the types present
 */
record EdgeBundle(int endpointA, int endpointB, int[] types, int[] counts, double[][] weights,
                  double maxExternalUtility) {

    /** Index of {@code type} in {@link #types}, or -1. */
    int indexOfType(int type) {
        for (int index = 0; index < types.length; index++) {
            if (types[index] == type) return index;
        }
        return -1;
    }

    /** True iff every (type, multiplicity) component of {@code edgeLabel} is available. */
    boolean satisfies(VecLabel edgeLabel) {
        for (int index = 0, count = edgeLabel.componentCount(); index < count; index++) {
            VecLabel.Comp component = edgeLabel.component(index);
            int typeIndex = indexOfType(component.type());
            if (typeIndex < 0 || counts[typeIndex] < component.multiplicity()) return false;
        }
        return true;
    }
}
