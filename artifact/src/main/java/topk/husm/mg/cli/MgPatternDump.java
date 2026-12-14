package topk.husm.mg.cli;

import topk.husm.mg.csp.MgOccurrences;
import topk.husm.mg.dfs.MgDFSCode;
import topk.husm.mg.dfs.MgEdgeTuple;
import topk.husm.mg.dfs.VecLabel;
import topk.husm.mg.graph.MgGraphLoader;
import topk.husm.mg.graph.MultiGraph;
import topk.husm.mg.mining.MgHUSM;
import topk.husm.mg.mining.MgTopK;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;

/**
 * Mines one configuration once and writes the resulting patterns as JSON, one networkx
 * node-link multigraph per pattern ({@code nx.node_link_graph(pattern)}).
 *
 * <p>Takes the dataset and mining options of {@link MgBenchOne} (and its logging options,
 * e.g. {@code --profile}). {@code --out} names a file, or a directory (ending with '/') that
 * gets {@code <dataset>-K<k>-mer<mer>.json}; without it the JSON goes to stdout.
 */
public final class MgPatternDump {

    public static void main(String[] args) throws Exception {
        CliOptions opt = CliOptions.parse(args);
        opt.rejectRemoved();
        CliLogging.apply(opt.values());
        MgRunConfig rc = MgRunConfig.of(opt);

        MultiGraph graph = MgGraphLoader.build(rc.edgesFile(), rc.nlabels(), rc.seed(),
                rc.weight(), rc.labelMode());
        MgHUSM.Config config = new MgHUSM.Config(rc.k(), rc.mer(), rc.prune(), false,
                rc.maxMultiplicity(), rc.maxVertices(), rc.boundType(), rc.incrementalDomains(),
                rc.enableTopK(), rc.minUtil());
        MgHUSM.Result result = MgHUSM.mine(graph, config);
        List<MgTopK.Entry> patterns = ranked(result);
        String json = toJson(rc, graph, result, patterns);

        String out = MgReport.option(opt.values());
        if (!MgReport.requested(opt.values())) {
            System.out.println(json);
            return;
        }
        Path path = Path.of(out);
        if (out.endsWith("/") || Files.isDirectory(path)) {
            path = path.resolve(String.format(Locale.ROOT, "%s-K%d-mer%d.json",
                    rc.dataset(), rc.k(), rc.mer()));
        }
        Files.createDirectories(path.toAbsolutePath().getParent());
        MgReport.write(path, json + System.lineSeparator());
        System.err.printf(Locale.ROOT, "%d patterns (theta=%.4f) written: %s%n",
                patterns.size(), result.stats.finalThreshold,
                path.toAbsolutePath().normalize());
    }

    /** The patterns of {@link MgHUSM#topkSet}, highest utility first (ties by DFS code). */
    static List<MgTopK.Entry> ranked(MgHUSM.Result result) {
        double theta = result.stats.finalThreshold;
        return result.top.stream()
                .filter(e -> e.utility() >= theta && e.utility() > 0)
                .sorted(Comparator.comparingDouble(MgTopK.Entry::utility).reversed()
                        .thenComparing(e -> e.dfsCode().key()))
                .toList();
    }

    private static String toJson(MgRunConfig rc, MultiGraph graph, MgHUSM.Result result,
                                 List<MgTopK.Entry> patterns) {
        String meta = String.format(Locale.ROOT,
                "{\"dataset\":%s,\"edges_file\":%s,\"K\":%d,\"enable_top_k\":%s,"
                        + "\"min_util\":%s,\"mer\":%d,\"nlabels\":%d,\"label_mode\":%s,"
                        + "\"seed\":%d,\"wdist\":%s,\"ieu_bound\":%s,\"theta\":%s,"
                        + "\"evaluated\":%d,\"mine_ms\":%.2f}",
                quote(rc.dataset()), quote(rc.edgesFile().toString()), rc.k(), rc.enableTopK(),
                rc.minUtil(), rc.mer(), rc.nlabels(), quote(rc.labelMode().toString()),
                rc.seed(), quote(rc.weight()), quote(rc.boundType().toString()),
                result.stats.finalThreshold, result.stats.evaluated,
                result.stats.elapsedNanos / 1e6);
        StringJoiner list = new StringJoiner(",\n", "[\n", "\n]");
        int rank = 1;
        for (MgTopK.Entry entry : patterns) {
            list.add(patternJson(graph, rc.mer(), rank++, entry));
        }
        return "{\"meta\":" + meta + ",\n\"patterns\":" + list + "}";
    }

    private static String patternJson(MultiGraph graph, int mer, int rank, MgTopK.Entry entry) {
        MgDFSCode code = entry.dfsCode();
        // the miner keeps only (utility, code), so support is recounted for the output
        int support = MgOccurrences.images(graph, code.labels(), code.patternEdges(), mer, null)
                .cmni();
        StringJoiner nodes = new StringJoiner(",", "[", "]");
        for (int vertex = 0; vertex < code.nVertices(); vertex++) {
            nodes.add("{\"id\":" + vertex + ",\"label\":" + code.vertexLabel(vertex) + "}");
        }
        StringJoiner edges = new StringJoiner(",", "[", "]");
        for (MgEdgeTuple edge : code.edges()) {
            for (VecLabel.Comp comp : edge.edgeLabel().components()) {
                edges.add("{\"source\":" + edge.fromVertex() + ",\"target\":" + edge.toVertex()
                        + ",\"key\":" + comp.type() + ",\"type\":" + comp.type()
                        + ",\"multiplicity\":" + comp.multiplicity() + "}");
            }
        }
        return "{\"directed\":false,\"multigraph\":true,\"graph\":{\"rank\":" + rank
                + ",\"utility\":" + entry.utility() + ",\"support\":" + support
                + ",\"multiplicity\":" + code.multiplicity()
                + ",\"dfs_code\":" + quote(code.key()) + "},\"nodes\":" + nodes
                + ",\"edges\":" + edges + "}";
    }

    private static String quote(String text) {
        return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }
}
