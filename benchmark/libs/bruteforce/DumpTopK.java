import topk.husm.mg.bound.MgBoundType;
import topk.husm.mg.graph.MgGraphLoader;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.graph.VertexLabelMode;
import topk.husm.mg.mining.MgHUSM;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Prints the miner's Top-K pattern list for several (K, bound) pairs, for compare.py.
 *
 * <pre>
 *   DumpTopK EDGES NLABELS SEED WDIST LABEL_MODE MER MAX_M MAX_V K1,K2 bound1,bound2
 * </pre>
 */
public final class DumpTopK {
    public static void main(String[] args) throws Exception {
        MultiGraph graph = MgGraphLoader.build(Path.of(args[0]), Integer.parseInt(args[1]),
                Long.parseLong(args[2]), args[3], VertexLabelMode.from(args[4]));
        int mer = Integer.parseInt(args[5]);
        int maxM = Integer.parseInt(args[6]);
        int maxV = Integer.parseInt(args[7]);
        for (String k : args[8].split(",")) {
            for (String bound : args[9].split(",")) {
                // same switches as a benchmark run: pruning on, rows not kept
                MgHUSM.Result result = MgHUSM.mine(graph, new MgHUSM.Config(Integer.parseInt(k),
                        mer, true, false, maxM, maxV, MgBoundType.from(bound), false, true, 0));
                System.out.println("# " + k + " " + bound);
                MgHUSM.topkSet(result).forEach((code, utility) ->
                        System.out.printf(Locale.ROOT, "%.10f\t%s%n", utility, code));
            }
        }
    }
}
