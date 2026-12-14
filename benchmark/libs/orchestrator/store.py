"""On-disk state of one benchmark run: one JSON file per finished cell.

    <output_root>/<run_id>/
        config.yaml  meta.json  bench.pid  runs.csv
        grid/grid.xlsx            the parameter grid, written at start
        cells/<cell_id>.json      written atomically when a cell ends
        logs/<lane>.log           one log per lane (no interleaving)

`runs.csv` is derived from `cells/`, so any process can rebuild it at any time.
"""

from __future__ import annotations

import csv
import json
import os
import re
import subprocess
from datetime import datetime, timezone
from pathlib import Path

HEADER = ("cell,timestamp,status,dataset,K,mer,nlabels,wdist,label_mode,ieu_bound,"
          "incremental_domains,evaluated,expanded,pruned,theta,cpu_ms,wall_ms,"
          "mem_logger_peak_bytes,mem_logger_interval_ms,mem_logger_samples,"
          "warmup,repeats,mem_live_bytes,allocated_bytes").split(",")
TERMINAL = {"ok", "timeout", "skipped"}   # anything else (failed) is retried on resume
_RUN_ID = re.compile(r"^\d{8}-\d{6}")


def now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


class Run:
    def __init__(self, path: Path):
        self.dir = path
        self.id = path.name
        self.cells = path / "cells"
        self.logs = path / "logs"
        self.pidfile = path / "bench.pid"
        self.csv = path / "runs.csv"

    # ------------------------------------------------------------ lookup
    @classmethod
    def create(cls, root: Path, name: str = "") -> "Run":
        try:
            sha = subprocess.check_output(["git", "rev-parse", "--short", "HEAD"],
                                          text=True, stderr=subprocess.DEVNULL).strip()
        except (OSError, subprocess.CalledProcessError):
            sha = "nogit"
        run = cls(root / "-".join(filter(None, (f"{datetime.now():%Y%m%d-%H%M%S}", name, sha))))
        run.cells.mkdir(parents=True)
        run.logs.mkdir()
        return run

    @classmethod
    def all(cls, root: Path) -> list["Run"]:
        dirs = sorted(p for p in root.glob("*") if p.is_dir() and _RUN_ID.match(p.name))
        return [cls(p) for p in dirs]

    @classmethod
    def find(cls, root: Path, run_id: str | None = None, name: str = "") -> "Run":
        """`run_id` or, when empty, the most recent run (of config `name`, if given)."""
        runs = cls.all(root)
        if name and not run_id:
            own = re.compile(rf"\d{{8}}-\d{{6}}-{re.escape(name)}-[^-]+")
            runs = [r for r in runs if own.fullmatch(r.id)]
        if run_id:
            runs = [r for r in runs if r.id == run_id]
        if not runs:
            what = f" {run_id}" if run_id else f" of '{name}'" if name else ""
            raise SystemExit(f"error: no run{what} in {root}")
        return runs[-1]

    # ------------------------------------------------------------- state
    def pid(self) -> int | None:
        """Pid of the live orchestrator, or None."""
        try:
            pid = int(self.pidfile.read_text())
            os.kill(pid, 0)
            return pid
        except (OSError, ValueError):
            return None

    def result(self, cell_id: str) -> dict | None:
        try:
            return json.loads((self.cells / f"{cell_id}.json").read_text())
        except (OSError, ValueError):
            return None

    def status(self, cell_id: str) -> str | None:
        res = self.result(cell_id)
        return res and res.get("status")

    def write(self, cell_id: str, lane: str, status: str, payload: dict) -> None:
        record = {"cell": cell_id, "lane": lane, "timestamp": now(), "status": status, **payload}
        tmp = self.cells / f".{cell_id}.tmp"
        tmp.write_text(json.dumps(record))
        os.replace(tmp, self.cells / f"{cell_id}.json")

    def records(self) -> list[dict]:
        out = []
        for f in self.cells.glob("*.json"):
            try:
                out.append(json.loads(f.read_text()))
            except ValueError:
                pass
        return sorted(out, key=lambda r: (r["timestamp"], r["cell"]))

    def export_csv(self) -> Path:
        tmp = self.csv.with_suffix(".tmp")
        with tmp.open("w", newline="") as fh:
            w = csv.DictWriter(fh, HEADER, extrasaction="ignore", restval="")
            w.writeheader()
            for rec in self.records():
                w.writerow({k: ("true" if v is True else "false" if v is False else v)
                            for k, v in rec.items()})
        os.replace(tmp, self.csv)
        return self.csv
