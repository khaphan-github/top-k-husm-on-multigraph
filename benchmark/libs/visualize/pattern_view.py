#!/usr/bin/env python3
"""Draw the patterns written by ``benchmark/cli/dump_patterns.sh`` as one PNG grid.

    python3 benchmark/libs/visualize/pattern_view.py \
        benchmark/results/patterns/london-transport-K20-mer2.json --top 12

Vertex text is ``id:Llabel`` (labels are synthesized, the datasets have none). Each edge
type of a pattern edge is one arc; ``xN`` marks a multiplicity above 1. Type names come
from ``<dataset>.types.txt`` next to the edge file, when it exists.
"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import matplotlib.pyplot as plt
import networkx as nx

from draw_multigraph import pair_offsets

REPO = Path(__file__).resolve().parents[3]


def load_patterns(path: Path) -> tuple[dict, list[nx.MultiGraph]]:
    data = json.loads(path.read_text(encoding="utf-8"))
    return data["meta"], [nx.node_link_graph(p, edges="edges") for p in data["patterns"]]


def type_names(meta: dict) -> dict[int, str]:
    path = REPO / Path(meta["edges_file"]).parent / f"{meta['dataset']}.types.txt"
    if not path.is_file():
        return {}
    rows = (line.split(None, 1) for line in path.read_text(encoding="utf-8").splitlines())
    return {int(r[0]): r[1].strip() for r in rows if len(r) == 2}


def draw_pattern(graph: nx.MultiGraph, ax, colors: dict) -> None:
    simple = nx.Graph(graph)
    pos = nx.kamada_kawai_layout(simple, weight=None)
    offsets = pair_offsets(graph)
    for u, v, key, data in graph.edges(keys=True, data=True):
        rad = offsets.get((u, v, key), offsets.get((v, u, key), 0.0))
        a, b = sorted((u, v))  # one direction, so the arcs of a pair bend apart
        nx.draw_networkx_edges(
            graph, pos, ax=ax, edgelist=[(a, b, key)], edge_color=[colors[data["type"]]],
            width=2.2, arrows=True, arrowstyle="-", connectionstyle=f"arc3,rad={rad}",
            min_source_margin=0, min_target_margin=0,
        )
        if data["multiplicity"] > 1:
            (x1, y1), (x2, y2) = pos[a], pos[b]
            ax.text((x1 + x2) / 2 + 0.5 * rad * (y2 - y1), (y1 + y2) / 2 - 0.5 * rad * (x2 - x1),
                    f"x{data['multiplicity']}", fontsize=8, ha="center", va="center",
                    bbox={"boxstyle": "round,pad=0.15", "fc": "white", "ec": "none"})
    nx.draw_networkx_nodes(simple, pos, ax=ax, node_size=520, node_color="#e8eefc",
                           edgecolors="#33415c")
    nx.draw_networkx_labels(simple, pos, ax=ax, font_size=8,
                            labels={n: f"{n}:L{d['label']}" for n, d in graph.nodes(data=True)})
    info = graph.graph
    ax.set_title(f"#{info['rank']}  u={info['utility']:.1f}  s={info['support']}", fontsize=9)
    ax.margins(0.2)
    ax.axis("off")


def render(meta: dict, graphs: list[nx.MultiGraph], out: Path) -> None:
    types = sorted({d["type"] for g in graphs for *_, d in g.edges(data=True)})
    cmap = plt.get_cmap("tab20" if len(types) > 10 else "tab10")
    colors = {t: cmap(i % cmap.N) for i, t in enumerate(types)}
    names = type_names(meta)

    cols = min(4, len(graphs))
    rows = math.ceil(len(graphs) / cols)
    fig, axes = plt.subplots(rows, cols, figsize=(max(3.4 * cols, 9), 3.0 * rows + 1), squeeze=False,
                             layout="constrained")
    for ax in axes.flat:
        ax.axis("off")
    for ax, graph in zip(axes.flat, graphs):
        draw_pattern(graph, ax, colors)
    handles = [plt.Line2D([], [], color=colors[t], lw=2.2, label=names.get(t, f"type {t}"))
               for t in types]
    fig.legend(handles=handles, loc="outside lower center", ncols=min(5, len(types)), fontsize=8)
    fig.suptitle(f"{meta['dataset']}  K={meta['K']}  mer={meta['mer']}  "
                 f"theta={meta['theta']:.1f}", fontsize=11)
    out.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(out, dpi=150)
    plt.close(fig)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("patterns", type=Path, help="JSON from dump_patterns.sh")
    parser.add_argument("--top", type=int, default=12, help="draw the N best patterns")
    parser.add_argument("--min-edges", type=int, default=1,
                        help="draw only patterns with at least N typed edges (parallel ones count)")
    parser.add_argument("--out", type=Path, default=None, help="PNG (default: next to the JSON)")
    args = parser.parse_args()

    meta, graphs = load_patterns(args.patterns)
    total = len(graphs)
    graphs = [g for g in graphs if g.number_of_edges() >= args.min_edges]
    suffix = f"-min{args.min_edges}edges.png" if args.min_edges > 1 else ".png"
    out = args.out or args.patterns.with_name(args.patterns.stem + suffix)
    if not graphs or args.top < 1:
        print(f"nothing to draw: {len(graphs)} of {total} patterns have >= {args.min_edges} edges")
        return 0
    render(meta, graphs[:args.top], out)
    print(f"saved: {out} ({min(args.top, len(graphs))} of {len(graphs)} matching, {total} mined)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
