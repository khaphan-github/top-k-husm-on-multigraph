"""Real-weighted multigraphs from external sources -> ``<id>.weighted.txt``.

    python3 benchmark/dataset/converter/external_weighted_converter.py            # all available
    python3 benchmark/dataset/converter/external_weighted_converter.py --only baci-hs22 --top 50

Output lines are ``u v type:weight[,type:weight...]`` (``real_weight: true`` in the benchmark config)
plus ``<id>.types.txt`` naming the type ids. Shared rules:

* records of one directed (u, v, type) are summed; the two directions then keep the larger;
* self loops and weights <= 0 are dropped;
* ``top`` keeps only the heaviest pairs of every type, to keep dense sources minable;
* ``max_types`` keeps only the heaviest types of every pair: the miner enumerates every subset
  of a pair's types, so a pair with all 21 HS sections would alone give 2^21 seed labels.

A source whose raw file is missing is skipped. Raw files, under ``dataset/raw_data``:

=================  ==========================================================================
fao-trade          comune-FAO_Multiplex_Trade (ODbL); the FAO_PRODUCTS largest products, top 100
celegans-cook2019  networks.skewed.de/net/celegans_2019, the two ``*_synapse.csv.zip`` files of
                   the hermaphrodite; weight = synapse count
berlin-transport   zenodo.org/records/1186215 ``berlin.zip`` (CC BY 3.0 DE); type = vehicle mode,
                   weight = n_vehicles; walking links are left out
string-mpneumoniae stringdb-downloads.org 272634 protein.links.detailed v12.0 (CC BY 4.0); type =
                   evidence channel, weight = its score, channels scoring < STRING_MIN dropped
baci-hs22          cepii.fr BACI_HS22_V202601.zip (Etalab 2.0), year BACI_YEAR; type = HS
                   section, weight = value in thousand USD, top 100
bts-t100           transtats.bts.gov T-100 segment CSV with UNIQUE_CARRIER, ORIGIN, DEST,
                   PASSENGERS (download by hand into bts-t100/); type = carrier, the
                   BTS_CARRIERS largest, top 100
=================  ==========================================================================
"""

from __future__ import annotations

import argparse
import csv
import gzip
import io
import zipfile
from collections import defaultdict
from pathlib import Path

from base_converter import OUT_DIR, RAW_DIR

FAO_PRODUCTS = 15
BTS_CARRIERS = 30
STRING_MIN = 400
BACI_YEAR = 2024

# last HS chapter of each of the 21 HS sections, in section order
HS_SECTION_END = (5, 14, 15, 24, 27, 38, 40, 43, 46, 49, 63, 67, 70, 71, 83, 85, 89, 92, 93, 96, 97)


def lines_of(archive: Path, member: str):
    with zipfile.ZipFile(archive) as zf, zf.open(member) as fh:
        yield from io.TextIOWrapper(fh, "utf-8")


def largest_types(records: list, count: int) -> list:
    total: dict = defaultdict(float)
    for _, _, t, w in records:
        total[t] += w
    keep = set(sorted(total, key=lambda t: (-total[t], str(t)))[:count])
    return [r for r in records if r[2] in keep]


# ---------------------------------------------------------------- readers: (u, v, type, weight)
def fao_trade(raw: Path):
    base = raw / "comune-FAO_Multiplex_Trade/FAO_Multiplex_Trade/Dataset"
    names = dict(line.split(None, 1) for line in
                 (base / "fao_trade_layers.txt").read_text(encoding="utf-8").splitlines()[1:])
    records = []
    for line in (base / "fao_trade_multiplex.edges").read_text().splitlines():
        layer, u, v, w = line.split()
        records.append((int(u), int(v), names[layer].strip(), float(w)))
    return largest_types(records, FAO_PRODUCTS)


def celegans_cook2019(raw: Path):
    for kind in ("chemical", "gap_junction"):
        archive = raw / f"celegans-cook2019/hermaphrodite_{kind}_synapse.csv.zip"
        for line in lines_of(archive, "edges.csv"):
            if not line.startswith("#"):
                u, v, w = line.strip().split(",")[:3]
                yield int(u), int(v), kind, float(w)


def berlin_transport(raw: Path):
    archive = raw / "kujala-transport/berlin.zip"
    for mode in ("bus", "tram", "subway", "rail", "ferry"):
        for row in csv.DictReader(lines_of(archive, f"berlin/network_{mode}.csv"), delimiter=";"):
            yield int(row["from_stop_I"]), int(row["to_stop_I"]), mode, float(row["n_vehicles"])


def string_mpneumoniae(raw: Path):
    with gzip.open(raw / "string-v12/272634.links.detailed.txt.gz", "rt") as fh:
        channels = fh.readline().split()[2:-1]   # all but the two proteins and combined_score
        for line in fh:
            fields = line.split()
            for channel, score in zip(channels, fields[2:-1]):
                if int(score) >= STRING_MIN:
                    yield fields[0], fields[1], channel, float(score)


def baci_hs22(raw: Path):
    total: dict = defaultdict(float)
    rows = lines_of(raw / "baci-hs22/BACI_HS22_V202601.zip",
                    f"BACI_HS22_Y{BACI_YEAR}_V202601.csv")
    next(rows)
    for line in rows:
        _, i, j, k, v, _ = line.split(",")
        chapter = int(k[:2])
        section = next((s for s, end in enumerate(HS_SECTION_END, 1) if chapter <= end), None)
        if section is not None:
            total[int(i), int(j), f"section_{section:02d}"] += float(v)
    return [(*key, w) for key, w in total.items()]


def bts_t100(raw: Path):
    records = []
    for path in sorted((raw / "bts-t100").glob("*.csv")):
        with path.open(newline="", encoding="utf-8-sig") as fh:
            for row in csv.DictReader(fh):
                records.append((row["ORIGIN"], row["DEST"], row["UNIQUE_CARRIER"],
                                float(row["PASSENGERS"] or 0)))
    return largest_types(records, BTS_CARRIERS)


# id -> (reader, raw path that must exist, top pairs per type, max types per pair; None = all)
SOURCES = {
    "fao-trade": (fao_trade, "comune-FAO_Multiplex_Trade", 100, 3),
    "celegans-cook2019": (celegans_cook2019, "celegans-cook2019", None, None),
    "berlin-transport": (berlin_transport, "kujala-transport/berlin.zip", None, None),
    "string-mpneumoniae": (string_mpneumoniae, "string-v12", None, None),
    "baci-hs22": (baci_hs22, "baci-hs22", 100, 3),
    "bts-t100": (bts_t100, "bts-t100", 100, 3),
}


def convert(records, dataset_id: str, top: int | None, max_types: int | None,
            out_dir: Path) -> None:
    directed: dict = defaultdict(float)
    for u, v, t, w in records:
        if u != v and w > 0:
            directed[u, v, t] += w
    merged: dict = defaultdict(dict)   # type -> pair -> weight
    for (u, v, t), w in directed.items():
        pair = (u, v) if u < v else (v, u)
        merged[t][pair] = max(w, merged[t].get(pair, 0.0))
    if top:
        merged = {t: dict(sorted(p.items(), key=lambda kv: (-kv[1], kv[0]))[:top])
                  for t, p in merged.items()}

    types = sorted(merged, key=str)
    vertices = sorted({v for p in merged.values() for pair in p for v in pair})
    vertex = {raw_id: i for i, raw_id in enumerate(vertices)}
    pairs: dict = defaultdict(dict)
    for index, t in enumerate(types):
        for (u, v), w in merged[t].items():
            pairs[vertex[u], vertex[v]][index] = w
    if max_types:
        pairs = {pair: dict(sorted(labels.items(), key=lambda kv: (-kv[1], kv[0]))[:max_types])
                 for pair, labels in pairs.items()}

    with (out_dir / f"{dataset_id}.weighted.txt").open("w", newline="\n") as fh:
        for (u, v), labels in sorted(pairs.items()):
            fh.write(f"{u} {v} {','.join(f'{t}:{labels[t]:.12g}' for t in sorted(labels))}\n")
    (out_dir / f"{dataset_id}.types.txt").write_text(
        "".join(f"{i} {t}\n" for i, t in enumerate(types)), encoding="utf-8")
    edges = sum(len(labels) for labels in pairs.values())
    print(f"[{dataset_id}] {len(vertices):,} vertices | {len(pairs):,} pairs | {edges:,} edges | "
          f"{len(types)} types | top per type: {top or 'all'} | max types per pair: {max_types or 'all'}")


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--only", nargs="+", choices=sorted(SOURCES))
    ap.add_argument("--top", type=int, help="pairs kept per type (0 = all); default per source")
    ap.add_argument("--max-types", type=int, help="types kept per pair (0 = all); default per source")
    ap.add_argument("--out-dir", type=Path, default=OUT_DIR)
    args = ap.parse_args()
    for dataset_id, (reader, needs, top, max_types) in SOURCES.items():
        if args.only and dataset_id not in args.only:
            continue
        path = RAW_DIR / needs
        if not path.exists() or (path.is_dir() and not any(path.iterdir())):
            print(f"[{dataset_id}] skipped: {path} is missing")
            continue
        convert(reader(RAW_DIR), dataset_id, top if args.top is None else args.top or None,
                max_types if args.max_types is None else args.max_types or None, args.out_dir)


if __name__ == "__main__":
    main()
