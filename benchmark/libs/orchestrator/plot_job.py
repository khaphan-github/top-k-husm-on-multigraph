#!/usr/bin/env python3
"""Periodic job: rebuild runs.csv from the cells and redraw the plots of a run.

    plot_job.py            latest run
    plot_job.py RUN_ID     one run
    plot_job.py --all      every run
    plot_job.py --theme slides     redraw with another theme (see --help)

Plots go to <run>/plots/. Started automatically by bench.py every `run.plot_every_min`
minutes and when the run ends; run it by hand for any other run. A run is redrawn only
when its runs.csv changed since the last drawing, and overlapping invocations are skipped.
"""

from __future__ import annotations

import argparse
import fcntl
import hashlib
import sys
from pathlib import Path

import matplotlib

matplotlib.use("Agg")

import benchmark.libs.orchestrator.config as config  # noqa: E402
from benchmark.libs.orchestrator.notify import send_report  # noqa: E402
from benchmark.libs.orchestrator.store import Run  # noqa: E402
from benchmark.libs.visualize.utils.report import ReportViewer  # noqa: E402
from benchmark.libs.visualize.utils.themes import DEFAULT_THEME, THEMES  # noqa: E402
from benchmark.libs.visualize.utils.weights import plot_weights  # noqa: E402


def draw_weights(run: Run, cfg_path: Path, theme: str) -> None:
    """Weight histograms; they depend only on the config, so draw them once per theme."""
    snapshot = run.dir / "config.yaml"
    cells = [c for lane in config.load(snapshot if snapshot.exists() else cfg_path).lanes
             for c in lane.cells]
    datasets = {c.dataset: c.path for c in cells}
    wdists = sorted({c.wdist for c in cells})
    out = run.dir / "plots" / "weights_distribution"
    stamp = out.with_name(".weights")
    key = f"{theme} {datasets} {wdists}"
    if not (stamp.exists() and stamp.read_text() == key):
        plot_weights(datasets, wdists, out, theme=theme)
        stamp.write_text(key)


def draw(run: Run, theme: str, cfg_path: Path) -> str:
    csv = run.export_csv()
    digest = hashlib.sha1(csv.read_bytes() + theme.encode()).hexdigest()
    plots, stamp = run.dir / "plots", run.dir / "plots" / ".stamp"
    if stamp.exists() and stamp.read_text() == digest:
        return "unchanged"
    plots.mkdir(exist_ok=True)
    draw_weights(run, cfg_path, theme)
    try:
        ReportViewer(csv, out_dir=plots, theme=theme).plot_all(show=False, close=True)
    except ValueError as err:   # no finished cell yet
        return f"nothing to plot ({err})"
    stamp.write_text(digest)
    return "drawn"


def run_settings(path: Path) -> dict:
    return config.load(path).run if path.is_file() else {}


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("run_id", nargs="?")
    ap.add_argument("--all", action="store_true")
    ap.add_argument("--config", help="default: the config saved in each run")
    ap.add_argument("--theme", choices=sorted(THEMES), help="default: run.plot_theme of --config")
    args = ap.parse_args()

    # a config moved or renamed during a run falls back to the run's own copy
    given = Path(args.config) if args.config and Path(args.config).is_file() else None
    run_cfg = run_settings(given) if given else {}
    root = Path(run_cfg.get("output_root", "benchmark/results"))
    root.mkdir(parents=True, exist_ok=True)
    with (root / ".plot.lock").open("w") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            print("previous plot job still running, skipped")
            return 0
        runs = Run.all(root) if args.all else [Run.find(root, args.run_id)]
        for run in runs:
            cfg_path = given or run.dir / "config.yaml"
            theme = args.theme or str(run_settings(cfg_path).get("plot_theme") or DEFAULT_THEME)
            print(f"{run.id}: {draw(run, theme, cfg_path)}")
            if (run.dir / "plots" / ".stamp").exists():
                print(f"{run.id}: {send_report(run, run.dir / 'plots')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
