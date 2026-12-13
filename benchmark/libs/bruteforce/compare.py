#!/usr/bin/env python3
"""Compare the Java miner's Top-K with the C++ brute force, pattern by pattern.

Cases are random small multigraphs plus small BFS samples of the given datasets.

    cd artifact && mvn -q -DskipTests package && cd ..
    python3 benchmark/libs/bruteforce/compare.py
    python3 benchmark/libs/bruteforce/compare.py --random 0 \
        --dataset benchmark/dataset/formated/celegans-connectome.txt --samples 20

Exit code 1 when any case differs; the failing edge file is copied to --keep.
"""

from __future__ import annotations

import argparse
import random
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
# utilities are printed and compared to 10 decimals (with room for one rounding step)
EPS = 1.5e-10


def run(command: list[str]) -> str:
    done = subprocess.run(command, capture_output=True, text=True)
    if done.returncode != 0:
        raise SystemExit(f"command failed: {' '.join(command)}\n{done.stderr[-2000:]}")
    return done.stdout


def random_graph(path: Path, seed: int) -> None:
    """Connected multigraph of 5-9 vertices, 1-3 edge types per pair."""
    rng = random.Random(seed)
    n = rng.randint(5, 9)
    types = rng.randint(2, 4)
    pairs = {(rng.randrange(v), v) for v in range(1, n)}  # spanning tree
    for _ in range(rng.randint(0, n)):
        pairs.add(tuple(sorted(rng.sample(range(n), 2))))
    with open(path, "w", encoding="utf-8") as out:
        for x, y in sorted(pairs):
            chosen = rng.sample(range(types), min(types, rng.choice([1, 1, 1, 2, 3])))
            out.write(f"{x} {y} {','.join(map(str, sorted(chosen)))}\n")


def load_adjacency(dataset: Path) -> dict[int, dict[int, str]]:
    adjacency: dict[int, dict[int, str]] = {}
    with open(dataset, encoding="utf-8") as fh:
        for line in fh:
            parts = line.split(None, 2)
            if len(parts) < 3 or parts[0] == parts[1]:
                continue
            x, y, labels = int(parts[0]), int(parts[1]), parts[2].strip()
            for a, b in ((x, y), (y, x)):
                old = adjacency.setdefault(a, {}).get(b)
                adjacency[a][b] = labels if old is None else f"{old},{labels}"
    return adjacency


def sample_graph(path: Path, adjacency: dict[int, dict[int, str]], size: int, seed: int) -> None:
    """Induced subgraph of ``size`` vertices grown by randomised BFS, ids renumbered."""
    rng = random.Random(seed)
    start = rng.choice(sorted(adjacency))
    local = {start: 0}
    queue = [start]
    while queue and len(local) < size:
        v = queue.pop(0)
        neighbours = sorted(adjacency[v])
        rng.shuffle(neighbours)
        for w in neighbours[:3]:
            if w not in local and len(local) < size:
                local[w] = len(local)
                queue.append(w)
    with open(path, "w", encoding="utf-8") as out:
        for v in local:
            for w, labels in adjacency[v].items():
                if w in local and local[v] < local[w]:
                    out.write(f"{local[v]} {local[w]} {labels}\n")


def parse_rows(text: str) -> list[tuple[float, str]]:
    rows = []
    for line in text.splitlines():
        if line and not line.startswith("#"):
            fields = line.split("\t")
            rows.append((float(fields[0]), fields[-1]))
    return rows


def top_k(rows: list[tuple[float, str]], k: int) -> tuple[float, dict[str, float]]:
    """``rows`` is sorted by utility, descending."""
    theta = rows[k - 1][0] if len(rows) >= k else 0.0
    return theta, {code: u for u, code in rows if u >= theta - EPS}


def differences(expected: dict[str, float], theta: float,
                actual: dict[str, float]) -> tuple[list[str], int]:
    """Problems, plus the number of patterns that differ only as a floating-point tie at theta."""
    problems, ties = [], 0
    for code in expected.keys() | actual.keys():
        want, got = expected.get(code), actual.get(code)
        if want is not None and got is not None:
            if abs(want - got) > EPS:
                problems.append(f"utility {code}: brute={want:.9f} miner={got:.9f}")
        elif abs((want if want is not None else got) - theta) <= EPS:
            ties += 1
        elif want is not None:
            problems.append(f"MISSING in miner: u={want:.6f} {code}")
        else:
            problems.append(f"EXTRA in miner: u={got:.6f} {code}")
    return problems, ties


def write_table(path: Path, theta: float, expected: dict[str, float],
                mined: dict[str, dict[str, float]]) -> None:
    """One row per pattern: brute-force utility next to each bound's ("-" = not returned)."""
    codes = set(expected).union(*mined.values())
    best = {c: expected.get(c, max((m.get(c, 0.0) for m in mined.values()))) for c in codes}
    cell = lambda rows, code: f"{rows[code]:.10f}" if code in rows else "-"
    with open(path, "w", encoding="utf-8") as out:
        out.write(f"# theta={theta:.10f} brute_patterns={len(expected)}\n")
        out.write("\t".join(["rank", "status", "brute", *mined, "dfs_code"]) + "\n")
        for rank, code in enumerate(sorted(codes, key=lambda c: (-best[c], c)), 1):
            values = [expected, *mined.values()]
            same = all(code in v and abs(v[code] - best[code]) <= EPS for v in values)
            status = "OK" if same else "TIE" if abs(best[code] - theta) <= EPS else "DIFF"
            out.write("\t".join([str(rank), status, *(cell(v, code) for v in values), code])
                      + "\n")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--jar", type=Path, help="default: newest jar in artifact/target")
    ap.add_argument("--random", type=int, default=50, help="number of random graphs")
    ap.add_argument("--dataset", type=Path, action="append", default=[])
    ap.add_argument("--full", type=Path, action="append", default=[],
                    help="run a whole dataset (keep --max-m small)")
    ap.add_argument("--limit", type=int, default=50_000_000, help="brute force edge-set cap")
    ap.add_argument("--samples", type=int, default=5, help="samples per dataset")
    ap.add_argument("--sample-size", type=int, default=12, help="vertices per sample")
    ap.add_argument("--K", default="1,5,20,100")
    ap.add_argument("--mer", default="1,2,3")
    ap.add_argument("--bounds", default="ivu,eu,ceu,tub")
    ap.add_argument("--nlabels", type=int, default=3)
    ap.add_argument("--seed", type=int, default=42)
    ap.add_argument("--wdist", default="gaussian")
    ap.add_argument("--label-mode", default="random")
    ap.add_argument("--max-m", type=int, default=5, help="pattern units (edge types) cap")
    ap.add_argument("--max-v", type=int, default=5)
    ap.add_argument("--out", type=Path,
                    help="write summary.txt and one pattern table per (graph, mer, K) here")
    ap.add_argument("--keep", type=Path, default=ROOT / "benchmark/results/bruteforce-failures")
    args = ap.parse_args()

    jar = args.jar or max((ROOT / "artifact/target").glob("top-k-husm-mg-*.jar"),
                          key=lambda p: p.stat().st_mtime, default=None)
    if jar is None:
        raise SystemExit("no jar: run `mvn -q -DskipTests package` in artifact/")
    ks = [int(k) for k in args.K.split(",")]
    bounds = args.bounds.split(",")

    failed = total = tie_total = 0
    summary = ["command: compare.py " + " ".join(sys.argv[1:]), f"jar: {jar.name}"]
    if args.out:
        args.out.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp_name:
        tmp = Path(tmp_name)
        brute = tmp / "brute_force"
        run(["g++", "-O2", "-std=c++17", "-o", str(brute), str(HERE / "brute_force.cpp")])
        run(["javac", "-cp", str(jar), "-d", str(tmp), str(HERE / "DumpTopK.java")])

        cases = []
        for i in range(args.random):
            path = tmp / f"random-{i}.txt"
            random_graph(path, i)
            cases.append(path)
        for dataset in args.dataset:
            adjacency = load_adjacency(dataset)
            for i in range(args.samples):
                path = tmp / f"{dataset.stem}-sample-{i}.txt"
                sample_graph(path, adjacency, args.sample_size, i)
                cases.append(path)

        cases.extend(path.resolve() for path in args.full)

        for path in cases:
            for mer in args.mer.split(","):
                rows = parse_rows(run(
                    [str(brute), "--edges", str(path), "--nlabels", str(args.nlabels),
                     "--seed", str(args.seed), "--wdist", args.wdist,
                     "--label-mode", args.label_mode, "--mer", mer,
                     "--max-m", str(args.max_m), "--max-v", str(args.max_v),
                     "--K", str(max(ks)), "--limit", str(args.limit)]))
                output = run(["java", "-Xmx4g", "-cp", f"{jar}:{tmp}", "DumpTopK", str(path),
                              str(args.nlabels), str(args.seed), args.wdist, args.label_mode,
                              mer, str(args.max_m), str(args.max_v), args.K, args.bounds])
                mined: dict[tuple[int, str], dict[str, float]] = {}
                for line in output.splitlines():
                    if line.startswith("# "):
                        _, k, bound = line.split()
                        current = mined[(int(k), bound)] = {}
                    elif line:
                        utility, code = line.split("\t")
                        current[code] = float(utility)
                case_failed = False
                for k in ks:
                    theta, expected = top_k(rows, k)
                    if args.out:
                        write_table(args.out / f"{path.stem}.mer{mer}.K{k}.tsv", theta, expected,
                                    {bound: mined[(k, bound)] for bound in bounds})
                    for bound in bounds:
                        total += 1
                        problems, ties = differences(expected, theta, mined[(k, bound)])
                        tie_total += ties
                        summary.append(f"{path.stem} mer={mer} K={k} bound={bound} "
                                       f"theta={theta:.10f} brute={len(expected)} "
                                       f"miner={len(mined[(k, bound)])} ties={ties} "
                                       f"{'FAIL' if problems else 'OK'}")
                        if problems:
                            failed += 1
                            case_failed = True
                            print(f"FAIL {path.name} mer={mer} K={k} bound={bound}: "
                                  f"{len(problems)} difference(s)")
                            for problem in problems[:5]:
                                print("     " + problem)
                if case_failed:
                    args.keep.mkdir(parents=True, exist_ok=True)
                    shutil.copy(path, args.keep / path.name)
            thetas = " ".join(f"K={k}:{top_k(rows, k)[0]:.10f}" for k in ks)
            print(f"done {path.name} mer={mer} theta {thetas}", flush=True)

    result = (f"{total - failed}/{total} comparisons match, {failed} fail, "
              f"{tie_total} floating-point tie(s) at theta")
    print("\n" + result)
    if args.out:
        (args.out / "summary.txt").write_text("\n".join([*summary, result]) + "\n",
                                              encoding="utf-8")
        print(f"written to {args.out}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
