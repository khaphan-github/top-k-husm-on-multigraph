// Checks that the top-n of a K=n run equals the first n of a K=N run (default 10 vs 100).
// Ties: both sides hold every pattern with u >= the n-th utility, so a side can exceed n.
// Mining is done by the Java miner (DumpTopK); exit code 1 on any difference or unfinished case.
//
//   (cd artifact && mvn -q -DskipTests package)
//   g++ -O2 -std=c++17 -pthread -o /tmp/topk_prefix benchmark/libs/validator/topk_prefix.cpp
//   /tmp/topk_prefix -j 4 benchmark/dataset/formated/london-transport.weighted.txt
//
// Run from the repository root. Options: -n 10, -N 100, -mer 1,2, -bounds ivu,eu,tub,
// -wdist real, -heap 4g, -timeout 900 (seconds per case), -j 1 (parallel JVMs).

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <functional>
#include <map>
#include <mutex>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

using std::string;
using Rows = std::vector<std::pair<double, string>>;  // (utility, DFS code)

static const double EPS = 1.5e-10;  // utilities are printed to 10 decimals

static std::vector<string> split(const string& text) {
    std::vector<string> parts;
    std::stringstream in(text);
    for (string part; std::getline(in, part, ',');) parts.push_back(part);
    return parts;
}

static string quote(const string& s) {
    string out = "'";
    for (char c : s) out += c == '\'' ? string("'\\''") : string(1, c);
    return out + "'";
}

int main(int argc, char** argv) {
    std::map<string, string> opt = {{"-n", "10"}, {"-N", "100"}, {"-mer", "1,2"},
                                    {"-bounds", "ivu,eu,tub"}, {"-wdist", "real"},
                                    {"-heap", "4g"}, {"-timeout", "900"}, {"-j", "1"}};
    std::vector<string> datasets;
    for (int i = 1; i < argc; i++) {
        string arg = argv[i];
        if (opt.count(arg) && i + 1 < argc) opt[arg] = argv[++i];
        else if (arg[0] == '-') { std::fprintf(stderr, "unknown option %s\n", arg.c_str()); return 2; }
        else datasets.push_back(arg);
    }
    if (datasets.empty()) { std::fprintf(stderr, "usage: topk_prefix [options] DATASET...\n"); return 2; }
    const size_t n = std::stoul(opt["-n"]);

    char tmp[] = "/tmp/topk_prefix.XXXXXX";
    if (!mkdtemp(tmp)) { std::perror("mkdtemp"); return 2; }
    // newest jar in artifact/target
    const string cp = "\"$(ls -t artifact/target/top-k-husm-mg-*.jar | head -1)\":" + string(tmp);
    const string javac = "javac -cp " + cp + " -d " + tmp + " benchmark/libs/bruteforce/DumpTopK.java";
    if (std::system(javac.c_str()) != 0) return 2;

    struct Case { string dataset, mer, bound; };
    std::vector<Case> cases;
    for (const auto& d : datasets)
        for (const auto& m : split(opt["-mer"]))
            for (const auto& b : split(opt["-bounds"])) cases.push_back({d, m, b});

    std::atomic<size_t> next{0};
    std::atomic<int> failed{0};
    std::mutex print;
    std::printf("dataset\tmer\tbound\tu_at_%zu\tin_K%zu\tin_K%s_head\ttie_diffs\tstatus\n",
                n, n, opt["-N"].c_str());

    auto work = [&] {
        for (size_t i; (i = next++) < cases.size();) {
            const Case& c = cases[i];
            const string name = c.dataset.substr(c.dataset.find_last_of('/') + 1);
            const string head = name + "\t" + c.mer + "\t" + c.bound;
            // DumpTopK EDGES NLABELS SEED WDIST LABEL_MODE MER MAX_M MAX_V K1,K2 bound
            const string command = "timeout " + quote(opt["-timeout"]) + " java -Xmx" + quote(opt["-heap"])
                + " -cp " + cp + " DumpTopK " + quote(c.dataset) + " 20 42 " + quote(opt["-wdist"])
                + " random " + quote(c.mer) + " 2147483647 2147483647 "
                + quote(opt["-n"] + "," + opt["-N"]) + " " + quote(c.bound);

            std::vector<Rows> runs;
            FILE* pipe = popen(command.c_str(), "r");
            char* line = nullptr;
            size_t size = 0;
            while (pipe && getline(&line, &size, pipe) > 0) {
                string text(line);
                while (!text.empty() && text.back() == '\n') text.pop_back();
                if (text.rfind("# ", 0) == 0) runs.emplace_back();
                else if (!runs.empty() && text.find('\t') != string::npos)
                    runs.back().emplace_back(std::atof(text.c_str()), text.substr(text.find('\t') + 1));
            }
            std::free(line);
            const int status = pipe ? pclose(pipe) : -1;

            std::lock_guard<std::mutex> lock(print);
            if (status != 0 || runs.size() != 2) {
                failed++;
                std::printf("%s\t-\t-\t-\t-\t%s\n", head.c_str(),
                            WEXITSTATUS(status) == 124 ? "TIMEOUT" : "ERROR");
                std::fflush(stdout);
                continue;
            }
            Rows& large = runs[1];
            std::sort(large.begin(), large.end(), std::greater<>());
            const double theta = large.size() >= n ? large[n - 1].first : 0.0;
            std::map<string, double> expected, actual;
            for (const auto& [u, code] : large)
                if (u >= theta - EPS) expected[code] = u;
            for (const auto& [u, code] : runs[0]) actual[code] = u;

            // a pattern on one side only is a floating-point tie when its u equals theta
            std::vector<string> problems;
            int ties = 0;
            for (const auto& [code, u] : expected) {
                const auto it = actual.find(code);
                if (it != actual.end()) {
                    if (std::fabs(u - it->second) > EPS) problems.push_back("utility differs: " + code);
                } else if (std::fabs(u - theta) <= EPS) ties++;
                else problems.push_back("missing from K=n: " + code);
            }
            for (const auto& [code, u] : actual) {
                if (expected.count(code)) continue;
                if (std::fabs(u - theta) <= EPS) ties++;
                else problems.push_back("extra in K=n: " + code);
            }
            if (!problems.empty()) failed++;
            std::printf("%s\t%.10g\t%zu\t%zu\t%d\t%s\n", head.c_str(), theta, actual.size(),
                        expected.size(), ties, problems.empty() ? "OK" : "FAIL");
            for (size_t p = 0; p < problems.size() && p < 5; p++)
                std::printf("    %s\n", problems[p].c_str());
            std::fflush(stdout);
        }
    };

    std::vector<std::thread> threads;
    for (int t = 0; t < std::max(1, std::stoi(opt["-j"])); t++) threads.emplace_back(work);
    for (auto& t : threads) t.join();
    std::system(("rm -rf " + string(tmp)).c_str());
    return failed ? 1 : 0;
}
