"""``<dataset>.weighted.txt``: the multiplex edge lists that keep the raw weight column.

    python3 benchmark/dataset/converter/weighted_converter.py

Same vertex ids, type ids and line order as ``<dataset>.txt``; each label becomes
``type:weight``. A (pair, type) listed more than once keeps its heaviest weight.
Only datasets whose raw weights are not all 1 are listed.
"""

from __future__ import annotations

from arxiv_netscience_converter import ArxivNetscienceConverter
from london_transport_converter import LondonTransportConverter
from pierre_auger_converter import PierreAugerConverter

CONVERTERS = (ArxivNetscienceConverter, LondonTransportConverter, PierreAugerConverter)


def convert(converter) -> None:
    rows = [line.split() for line in converter.raw_path.read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.lstrip().startswith(("#", "%"))]
    raw_ids, meta = converter.scan(converter.raw_path)
    vertex = {raw: new for new, raw in enumerate(sorted(raw_ids))}
    layer = meta["layer_index"]

    pairs: dict[tuple[int, int], dict[int, str]] = {}
    for layer_id, u, v, weight in rows:
        a, b = sorted((vertex[int(u)], vertex[int(v)]))
        if a == b:
            continue
        types = pairs.setdefault((a, b), {})
        t = layer[int(layer_id)]
        if t not in types or float(weight) > float(types[t]):
            types[t] = weight   # the raw text, so no precision is lost

    out = converter.out_path.with_suffix(".weighted.txt")
    with out.open("w", encoding="utf-8", newline="\n") as fh:
        for (a, b), types in sorted(pairs.items()):
            fh.write(f"{a} {b} {','.join(f'{t}:{types[t]}' for t in sorted(types))}\n")

    # the unweighted file and this one must describe the same graph
    stripped = [" ".join((a, b, ",".join(x.split(":")[0] for x in labels.split(","))))
                for a, b, labels in (line.split() for line in out.read_text().splitlines())]
    if stripped != converter.out_path.read_text().splitlines():
        raise AssertionError(f"{out} does not match {converter.out_path}")
    print(f"{out}: {len(pairs):,} pairs, topology identical to {converter.out_path.name}")


if __name__ == "__main__":
    for cls in CONVERTERS:
        convert(cls())
