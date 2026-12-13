# Brute-force oracle (C++)

Checks the Java miner's Top-K pattern list against an exhaustive enumeration.

| File | Role |
|---|---|
| `brute_force.cpp` | Enumerates every connected edge set, computes CMNI (with `mer`) and utility. No pruning. |
| `DumpTopK.java` | Prints the miner's Top-K list (pruning on) using the jar's public API. |
| `compare.py` | Builds both, runs them on the same graphs and compares DFS code + utility. |

```bash
(cd artifact && mvn -q -DskipTests package)

# 50 random multigraphs
python3 benchmark/libs/bruteforce/compare.py

# 12-vertex samples of a real dataset
python3 benchmark/libs/bruteforce/compare.py --random 0 \
    --dataset benchmark/dataset/formated/celegans-connectome.txt --samples 5

# a whole dataset, patterns up to 3 units
python3 benchmark/libs/bruteforce/compare.py --random 0 --nlabels 20 --mer 1 \
    --K 100,250,500 --max-m 3 --full benchmark/dataset/formated/dblp-multigraph.txt

# brute force alone (all patterns, or Top-K with --K)
g++ -O2 -std=c++17 -o /tmp/brute_force benchmark/libs/bruteforce/brute_force.cpp
/tmp/brute_force --edges artifact/src/test/resources/small/eight.txt \
    --nlabels 3 --mer 1 --max-m 4 --K 10
```

Add `--out DIR` to keep the results: `summary.txt` plus `<graph>.mer<M>.K<K>.tsv`, one row per
pattern with the brute-force utility next to each bound's (`OK`, `TIE` at theta, or `DIFF`).

Exit code is 1 on any mismatch; the failing edge files are copied to
`benchmark/results/bruteforce-failures/`.

## Limits

- Exponential: small graphs only. `--max-m` / `--max-v` (default 5 in `compare.py`) cap the
  pattern size on both sides, so larger patterns are not checked.
- Shared with the miner by construction, not by code: the synthetic labels and weights, and the
  definitions of CMNI, `mer` and `u(P)`. A wrong definition would not be detected.
- **Ties at theta** are counted separately, not as failures. Patterns with mathematically equal
  utility can differ by 1-2 ulp because the terms are summed in a different order, and the miner
  compares utilities exactly, so it may drop some of them.
