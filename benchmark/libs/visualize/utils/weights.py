"""Histogram of the edge weights the miner draws (``--wdist``), per dataset.

The weights are reproduced from the edge file with the same Java RNG port and draw
order as ``MgGraphLoader.build``: one draw per edge instance, and each
(vertex pair, type) edge keeps its heaviest instance.
"""

from __future__ import annotations

from pathlib import Path
from typing import Mapping, Sequence

import matplotlib as mpl
import matplotlib.pyplot as plt
import numpy as np

from benchmark.libs.validator.verify_mg_run import JavaRandom, draw_weight, load_graph

from .report_plots import apply_theme

SEED = 42   # default of the CLI (--seed), which the orchestrator does not override


def edge_weights(pair_types: dict, wdist: str, seed: int = SEED) -> np.ndarray:
    rng = JavaRandom(seed)
    return np.array([max(draw_weight(rng, wdist) for _ in range(pair_types[pair][t]))
                     for pair in sorted(pair_types) for t in sorted(pair_types[pair])])


def real_weights(path: Path) -> np.ndarray:
    """One weight per (vertex pair, type): the heaviest one written in the file."""
    best: dict[tuple, float] = {}
    for line in path.read_text().splitlines():
        if not line.strip():
            continue
        u, v, raw = line.split(None, 2)
        for tok in raw.split(","):
            t, w = tok.split(":")
            key = (*sorted((int(u), int(v))), int(t))
            if key[0] != key[1]:
                best[key] = max(float(w), best.get(key, 0.0))
    return np.array(list(best.values()))


def plot_weights(datasets: Mapping[str, str], wdists: Sequence[str], out: Path,
                 theme: str | None = None, dpi: int = 300) -> Path:
    """Grid ``wdist x dataset``, saved as ``png/<name>.png`` and ``pdf/<name>.pdf``
    next to ``out``."""
    style = apply_theme(theme)
    color = next(iter(style.colors.values()))
    pairs = {ds: load_graph(Path(path), 1, SEED, "gaussian").pair_types
             for ds, path in datasets.items()}
    # a file with "type:weight" edges is run with its own weights only
    weighted = {ds for ds, path in datasets.items() if ":" in Path(path).read_text()}
    fig, axes = plt.subplots(len(wdists), len(pairs), squeeze=False,
                             figsize=(3.2 * len(pairs), 2.5 * len(wdists)))
    for row, wdist in enumerate(wdists):
        for col, (ds, pair_types) in enumerate(pairs.items()):
            ax = axes[row][col]
            if (ds in weighted) != (wdist == "real"):
                ax.axis("off")
                continue
            w = (real_weights(Path(datasets[ds])) if wdist == "real"
                 else edge_weights(pair_types, wdist))
            note = ""
            if wdist == "lognormal":   # linear axis shows the skew; cut the long tail at p99
                top = np.percentile(w, 99)
                ax.hist(w, bins=50, range=(0, top), color=color)
                ax.set_xlim(0, top)
                note = f"\nshown ≤ p99={top:.0f}"
            else:
                ax.hist(w, bins=50, color=color)
            ax.axvline(np.median(w), color=style.ink, linestyle="--", linewidth=0.8)
            ax.set_title(f"{ds} — {wdist}", fontweight="bold")
            ax.set_xlabel("Edge weight")
            ax.set_ylabel("Edges")
            ax.text(0.97, 0.95, f"n={w.size:,}\nmedian={np.median(w):.2f}\nmax={w.max():.2f}{note}",
                    transform=ax.transAxes, ha="right", va="top",
                    fontsize=mpl.rcParams["font.size"] - 1)
    fig.tight_layout()
    out.parent.mkdir(parents=True, exist_ok=True)
    targets = [out.parent / ext / f"{out.name}.{ext}" for ext in ("png", "pdf")]
    for target in targets:
        target.parent.mkdir(exist_ok=True)
        fig.savefig(target, dpi=dpi)
    plt.close(fig)
    return targets[0]
