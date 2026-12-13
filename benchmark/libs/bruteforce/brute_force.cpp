// Brute-force oracle for Top-K HUSM on multigraphs. Shares no code and no search strategy with
// the Java miner: no rightmost extension, no occurrence backtracking, no upper bound.
//
//   1. Enumerate EVERY connected set of (vertex pair, edge type) units of the data graph,
//      level by level (up to --max-m units and --max-v vertices).
//   2. For each set, walk every DFS traversal of it; the smallest DFS code (gSpan order) names
//      its pattern, and the traversals reaching that code are exactly the occurrences of the
//      pattern on this set (pattern vertex -> data vertex).
//   3. An occurrence counts when all its vertices lie within --mer hops of vertex 0's image.
//      s = min over pattern vertices of the distinct images (CMNI),
//      u = s * mean external utility over the pattern's units.
//
// Exponential on purpose: use it on small graphs, or with --max-m on sampled subgraphs.
//
// Build: g++ -O2 -std=c++17 -o brute_force brute_force.cpp
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iostream>
#include <map>
#include <set>
#include <sstream>
#include <string>
#include <vector>

using std::string;
using std::vector;

[[noreturn]] static void die(const string& message) {
    std::cerr << "brute_force: " << message << '\n';
    std::exit(2);
}

// ---------------------------------------------------------------- java.util.Random
// The dataset files carry no vertex labels and no weights; MgGraphLoader synthesizes them
// from the seed, so the same streams must be reproduced here.
class JavaRandom {
    uint64_t state;
    bool haveGaussian = false;
    double nextValue = 0;
    int32_t next(int bits) {
        state = (state * 0x5DEECE66DULL + 0xBULL) & ((1ULL << 48) - 1);
        return static_cast<int32_t>(state >> (48 - bits));
    }

public:
    explicit JavaRandom(uint64_t seed) : state((seed ^ 0x5DEECE66DULL) & ((1ULL << 48) - 1)) {}
    int nextInt(int bound) {
        if ((bound & -bound) == bound) {
            return static_cast<int>((static_cast<int64_t>(bound) * next(31)) >> 31);
        }
        int64_t bits, value;
        do {
            bits = next(31);
            value = bits % bound;
        } while (bits - value + (bound - 1) >= (1LL << 31));
        return static_cast<int>(value);
    }
    double nextDouble() {
        uint64_t high = static_cast<uint32_t>(next(26));
        uint64_t low = static_cast<uint32_t>(next(27));
        return static_cast<double>((high << 27) + low) * (1.0 / (1ULL << 53));
    }
    double nextGaussian() {
        if (haveGaussian) {
            haveGaussian = false;
            return nextValue;
        }
        double v1, v2, s;
        do {
            v1 = 2 * nextDouble() - 1;
            v2 = 2 * nextDouble() - 1;
            s = v1 * v1 + v2 * v2;
        } while (s >= 1 || s == 0);
        double multiplier = std::sqrt(-2 * std::log(s) / s);
        nextValue = v2 * multiplier;
        haveGaussian = true;
        return v1 * multiplier;
    }
};

// ---------------------------------------------------------------- options
struct Options {
    string edges;
    int nlabels = 20;
    long long seed = 42;
    string wdist = "gaussian";
    string labelMode = "random";
    int mer = 1;
    int maxM = 1 << 30;
    int maxV = 1 << 30;
    int k = 0;  // 0 = print every pattern with s > 0
    long long limit = 5000000;  // abort beyond this many edge sets
};

static Options parseOptions(int argc, char** argv) {
    Options o;
    for (int i = 1; i < argc; i += 2) {
        string key = argv[i];
        if (i + 1 >= argc) die("missing value for " + key);
        string value = argv[i + 1];
        if (key == "--edges") o.edges = value;
        else if (key == "--nlabels") o.nlabels = std::stoi(value);
        else if (key == "--seed") o.seed = std::stoll(value);
        else if (key == "--wdist") o.wdist = value;
        else if (key == "--label-mode") o.labelMode = value;
        else if (key == "--mer") o.mer = std::stoi(value);
        else if (key == "--max-m") o.maxM = std::stoi(value);
        else if (key == "--max-v") o.maxV = std::stoi(value);
        else if (key == "--K") o.k = std::stoi(value);
        else if (key == "--limit") o.limit = std::stoll(value);
        else die("unknown option " + key);
    }
    if (o.edges.empty()) die("--edges FILE is required");
    if (o.wdist != "gaussian" && o.wdist != "lognormal") die("unknown --wdist " + o.wdist);
    if (o.labelMode != "random" && o.labelMode != "degree") die("unknown --label-mode");
    return o;
}

// ---------------------------------------------------------------- data graph
struct Unit {
    int x, y, type;  // x < y; same-type parallel edges are one unit, as in MgGraphLoader
};

struct Graph {
    int n = 0;
    vector<int> labels;
    vector<Unit> units;
    vector<vector<int>> incident;       // vertex -> unit ids
    vector<vector<int>> neighbors;      // vertex -> distinct neighbours
    std::map<int, double> externalUtility;  // type -> heaviest instance weight
};

static Graph loadGraph(const Options& o) {
    std::ifstream in(o.edges);
    if (!in) die("cannot open " + o.edges);
    Graph g;
    std::map<std::pair<int, int>, std::map<int, int>> pairs;  // sorted, as the weight draw needs
    vector<long long> degree;
    string line;
    while (std::getline(in, line)) {
        std::istringstream row(line);
        int u, v;
        if (!(row >> u)) continue;  // blank line
        string types;
        if (!(row >> v) || !std::getline(row >> std::ws, types)) die("bad line: " + line);
        g.n = std::max(g.n, std::max(u, v) + 1);
        degree.resize(g.n, 0);
        if (u == v) continue;
        auto& counts = pairs[{std::min(u, v), std::max(u, v)}];
        std::istringstream list(types);
        string token;
        while (std::getline(list, token, ',')) {
            counts[std::stoi(token)]++;
            degree[u]++;
            degree[v]++;
        }
    }
    degree.resize(g.n, 0);

    g.labels.assign(g.n, 0);
    if (o.labelMode == "random") {
        JavaRandom random(static_cast<uint64_t>(o.seed) ^ 0x9E3779B97F4A7C15ULL);
        for (int v = 0; v < g.n; v++) g.labels[v] = random.nextInt(o.nlabels);
    } else {
        vector<int> order(g.n);
        for (int v = 0; v < g.n; v++) order[v] = v;
        std::stable_sort(order.begin(), order.end(),
                         [&](int a, int b) { return degree[a] < degree[b]; });
        for (int rank = 0; rank < g.n; rank++) {
            long long label = static_cast<long long>(rank) * o.nlabels / g.n;
            g.labels[order[rank]] = static_cast<int>(std::min<long long>(label, o.nlabels - 1));
        }
    }

    JavaRandom random(static_cast<uint64_t>(o.seed));
    g.incident.resize(g.n);
    g.neighbors.resize(g.n);
    for (const auto& [pair, counts] : pairs) {
        g.neighbors[pair.first].push_back(pair.second);
        g.neighbors[pair.second].push_back(pair.first);
        for (const auto& [type, count] : counts) {
            for (int i = 0; i < count; i++) {
                double sample = o.wdist == "gaussian"
                        ? std::max(3.0 + random.nextGaussian(), 1e-3)
                        : std::exp(3.0 + random.nextGaussian());
                double weight = std::floor(sample * 1000.0 + 0.5) / 1000.0;
                double& best = g.externalUtility[type];
                best = std::max(best, weight);
            }
            g.incident[pair.first].push_back(static_cast<int>(g.units.size()));
            g.incident[pair.second].push_back(static_cast<int>(g.units.size()));
            g.units.push_back({pair.first, pair.second, type});
        }
    }
    return g;
}

/** Per centre, the ascending vertices within mer hops (sparse: an n*n table is too big). */
static vector<vector<int>> buildBalls(const Graph& g, int mer) {
    vector<vector<int>> balls(g.n);
    vector<int> visitedBy(g.n, -1);
    for (int center = 0; center < g.n; center++) {
        vector<int>& ball = balls[center];
        ball.push_back(center);
        visitedBy[center] = center;
        size_t begin = 0;
        for (int radius = 0; radius < mer; radius++) {
            size_t end = ball.size();
            for (size_t i = begin; i < end; i++) {
                for (int w : g.neighbors[ball[i]]) {
                    if (visitedBy[w] != center) {
                        visitedBy[w] = center;
                        ball.push_back(w);
                    }
                }
            }
            begin = end;
        }
        std::sort(ball.begin(), ball.end());
    }
    return balls;
}

// ---------------------------------------------------------------- minimum DFS code
struct Tuple {
    int from, to, fromLabel;
    vector<int> types;  // sorted; vector order equals VecLabel order (all multiplicities are 1)
    int toLabel;
};

/** gSpan order of two tuples that follow the same code prefix. */
static int compareTuple(const Tuple& a, const Tuple& b) {
    bool forwardA = a.from < a.to, forwardB = b.from < b.to;
    if (forwardA != forwardB) return forwardA ? 1 : -1;  // backward first
    if (!forwardA && a.to != b.to) return a.to < b.to ? -1 : 1;
    if (forwardA && a.from != b.from) return a.from > b.from ? -1 : 1;  // deeper source first
    if (a.fromLabel != b.fromLabel) return a.fromLabel < b.fromLabel ? -1 : 1;
    if (a.types != b.types) return a.types < b.types ? -1 : 1;
    if (a.toLabel != b.toLabel) return a.toLabel < b.toLabel ? -1 : 1;
    return 0;
}

static int compareCode(const vector<Tuple>& a, const vector<Tuple>& b) {
    for (size_t i = 0; i < a.size() && i < b.size(); i++) {
        int c = compareTuple(a[i], b[i]);
        if (c != 0) return c;
    }
    return 0;  // traversals of one graph all have the same length
}

/** The subgraph spanned by one edge set, in local vertex ids. */
struct Sub {
    vector<int> data;                        // local id -> data vertex
    vector<int> labels;                      // local id -> label
    vector<vector<vector<int>>> types;       // [a][b] -> sorted types, empty = no edge
};

class Traversals {
    const Sub& sub;
    vector<int> order;  // local -> DFS index, -1 = unvisited
    vector<int> local;  // DFS index -> local
    vector<int> stack;  // local ids on the rightmost path
    vector<Tuple> code;

    void emit(int from, int to) {
        code.push_back({order[from], order[to], sub.labels[from], sub.types[from][to],
                        sub.labels[to]});
    }

    void finish() {
        int c = best.empty() ? -1 : compareCode(code, best);
        if (c < 0) {
            best = code;
            phis.clear();
        }
        if (c <= 0) {
            vector<int> phi;
            for (int v : local) phi.push_back(sub.data[v]);
            phis.push_back(phi);
        }
    }

    void walk() {
        int size = static_cast<int>(sub.data.size());
        // true DFS: grow from the deepest stack vertex that still has an unvisited neighbour
        vector<int> saved = stack;
        while (!stack.empty()) {
            int v = stack.back();
            bool open = false;
            for (int w = 0; w < size; w++) open = open || (order[w] < 0 && !sub.types[v][w].empty());
            if (open) break;
            stack.pop_back();
        }
        if (stack.empty()) {
            if (static_cast<int>(local.size()) == size) finish();
            stack = saved;
            return;
        }
        int v = stack.back();
        for (int w = 0; w < size; w++) {
            if (order[w] >= 0 || sub.types[v][w].empty()) continue;
            size_t mark = code.size();
            order[w] = static_cast<int>(local.size());
            local.push_back(w);
            emit(v, w);
            // backward edges of the new vertex, earliest ancestor first
            for (int earlier : local) {
                if (earlier != w && earlier != v && !sub.types[w][earlier].empty()) emit(w, earlier);
            }
            stack.push_back(w);
            walk();
            stack.pop_back();
            code.erase(code.begin() + static_cast<long>(mark), code.end());
            local.pop_back();
            order[w] = -1;
        }
        stack = saved;
    }

public:
    vector<Tuple> best;
    vector<vector<int>> phis;  // every occurrence: pattern vertex -> data vertex

    explicit Traversals(const Sub& s) : sub(s), order(s.data.size(), -1) {
        for (int root = 0; root < static_cast<int>(s.data.size()); root++) {
            order[root] = 0;
            local = {root};
            stack = {root};
            walk();
            order[root] = -1;
        }
    }
};

/** Same text as MgDFSCode.key(). */
static string codeKey(const vector<Tuple>& code) {
    std::ostringstream out;
    for (const Tuple& t : code) {
        out << '(' << t.from << ',' << t.to << ',' << t.fromLabel << ",[";
        for (size_t i = 0; i < t.types.size(); i++) out << (i ? "," : "") << t.types[i] << ":1";
        out << "]," << t.toLabel << ')';
    }
    return out.str();
}

// ---------------------------------------------------------------- mining
struct Pattern {
    double externalSum = 0;
    int units = 0;
    vector<std::set<int>> images;
};

static Sub subgraphOf(const Graph& g, const vector<int>& unitIds) {
    Sub sub;
    std::map<int, int> local;
    for (int id : unitIds) {
        for (int v : {g.units[id].x, g.units[id].y}) {
            if (local.emplace(v, static_cast<int>(sub.data.size())).second) {
                sub.data.push_back(v);
                sub.labels.push_back(g.labels[v]);
            }
        }
    }
    size_t size = sub.data.size();
    sub.types.assign(size, vector<vector<int>>(size));
    for (int id : unitIds) {  // unit ids are sorted, so types arrive in ascending order
        int a = local[g.units[id].x], b = local[g.units[id].y];
        sub.types[a][b].push_back(g.units[id].type);
        sub.types[b][a].push_back(g.units[id].type);
    }
    return sub;
}

static int vertexCount(const Graph& g, const vector<int>& unitIds) {
    std::set<int> vertices;
    for (int id : unitIds) {
        vertices.insert(g.units[id].x);
        vertices.insert(g.units[id].y);
    }
    return static_cast<int>(vertices.size());
}

static std::map<string, Pattern> mineAll(const Graph& g, const Options& o) {
    vector<vector<int>> balls = buildBalls(g, o.mer);
    std::map<string, Pattern> patterns;
    std::set<vector<int>> level;
    if (o.maxM >= 1 && o.maxV >= 2) {
        for (int id = 0; id < static_cast<int>(g.units.size()); id++) level.insert({id});
    }
    long long seen = 0;
    for (int m = 1; !level.empty(); m++) {
        seen += static_cast<long long>(level.size());
        std::cerr << "m=" << m << " edge_sets=" << level.size() << '\n';
        for (const vector<int>& unitIds : level) {
            Sub sub = subgraphOf(g, unitIds);
            Traversals traversals(sub);
            Pattern& p = patterns[codeKey(traversals.best)];
            if (p.units == 0) {
                p.units = m;
                p.images.resize(sub.data.size());
                for (const Tuple& t : traversals.best) {
                    for (int type : t.types) p.externalSum += g.externalUtility.at(type);
                }
            }
            for (const vector<int>& phi : traversals.phis) {
                bool inBall = true;
                for (int v : phi) inBall = inBall && std::binary_search(balls[phi[0]].begin(), balls[phi[0]].end(), v);
                if (!inBall) continue;
                for (size_t i = 0; i < phi.size(); i++) p.images[i].insert(phi[i]);
            }
        }
        if (m >= o.maxM) break;
        std::set<vector<int>> next;
        for (const vector<int>& unitIds : level) {
            std::set<int> frontier;
            for (int id : unitIds) {
                for (int v : {g.units[id].x, g.units[id].y}) {
                    frontier.insert(g.incident[v].begin(), g.incident[v].end());
                }
            }
            for (int id : frontier) {
                if (std::binary_search(unitIds.begin(), unitIds.end(), id)) continue;
                vector<int> grown = unitIds;
                grown.insert(std::upper_bound(grown.begin(), grown.end(), id), id);
                if (vertexCount(g, grown) > o.maxV) continue;
                next.insert(grown);
                if (seen + static_cast<long long>(next.size()) > o.limit) {
                    die("more than --limit edge sets; use a smaller graph or --max-m");
                }
            }
        }
        level.swap(next);
    }
    return patterns;
}

int main(int argc, char** argv) {
    Options o = parseOptions(argc, argv);
    Graph g = loadGraph(o);
    std::map<string, Pattern> patterns = mineAll(g, o);

    struct Row {
        double utility;
        int support;
        string key;
    };
    vector<Row> rows;
    for (const auto& [key, p] : patterns) {
        size_t support = p.images.empty() ? 0 : p.images[0].size();
        for (const auto& column : p.images) support = std::min(support, column.size());
        if (support == 0) continue;
        double utility = static_cast<double>(support) * (p.externalSum / p.units);
        rows.push_back({utility, static_cast<int>(support), key});
    }
    std::sort(rows.begin(), rows.end(), [](const Row& a, const Row& b) {
        return a.utility != b.utility ? a.utility > b.utility : a.key < b.key;
    });
    // Top-K keeps ties: everything that reaches the K-th largest utility
    double theta = o.k > 0 && static_cast<int>(rows.size()) >= o.k ? rows[o.k - 1].utility : 0;
    std::printf("# patterns=%zu theta=%.6f\n", rows.size(), theta);
    for (const Row& r : rows) {
        if (r.utility < theta - 1e-9) break;
        std::printf("%.10f\t%d\t%s\n", r.utility, r.support, r.key.c_str());
    }
    return 0;
}
