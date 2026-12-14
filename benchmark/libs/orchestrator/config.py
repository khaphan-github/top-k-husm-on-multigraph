"""benchmark.yaml -> lanes of cells.

A *lane* is a sequential queue of cells with its own CPU set, heap and
parameter overrides. Lanes run in parallel; the cells of a lane run one after
another. A dataset belongs to exactly one lane, so the timeout cut-off (see
`Cell.group`) never needs state from another lane.
"""

from __future__ import annotations

import itertools
from dataclasses import dataclass, field
from pathlib import Path

import yaml

SWEEP = ("wdist", "K", "mer", "ieu_bound", "incremental_domains", "enable_top_k")


@dataclass(frozen=True)
class Cell:
    dataset: str
    path: str
    K: int
    mer: int
    bound: str
    inc: bool
    topk: bool
    wdist: str = "gaussian"

    @property
    def id(self) -> str:
        suffix = "" if self.topk else ".notopk"
        if self.wdist != "gaussian":   # gaussian keeps the old ids, so old runs stay resumable
            suffix += f".{self.wdist}"
        return f"{self.dataset}.K{self.K}.mer{self.mer}.{self.bound}.inc{str(self.inc).lower()}{suffix}"

    @property
    def group(self) -> tuple:
        """Cells of one group differ only in K and mer (timeout cut-off scope)."""
        return (self.dataset, self.wdist, self.bound, self.inc, self.topk)


@dataclass
class Lane:
    name: str
    cpus: str          # taskset list ("0", "2-3"); "" = not pinned
    heap: str
    params: dict       # scalar options passed to the JVM (nlabels, label_mode, ...)
    cells: list[Cell] = field(default_factory=list)
    young: str = ""    # -Xmn; "" = sized by the JVM


@dataclass
class Config:
    run: dict
    lanes: list[Lane]


def _list(value) -> list:
    return value if isinstance(value, list) else [value]


def _cpu_set(spec: str) -> set[int]:
    cpus: set[int] = set()
    for part in spec.split(","):
        lo, _, hi = part.partition("-")
        cpus.update(range(int(lo), int(hi or lo) + 1))
    return cpus


def load(path: Path) -> Config:
    if not path.is_file():
        raise SystemExit(f"error: config not found: {path}")
    cfg = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    run = cfg.get("run") or {}
    defaults = cfg.get("parameters") or {}
    catalog = {d["id"]: d["path"] for d in cfg.get("datasets") or []}
    # datasets with real_weight: true use the weights in their file instead of sweeping wdist
    real = {d["id"] for d in cfg.get("datasets") or [] if d.get("real_weight")}
    if not catalog:
        raise SystemExit(f"error: no dataset in {path}")

    lane_specs = cfg.get("lanes") or [{"name": "main", "datasets": list(catalog)}]
    lanes: list[Lane] = []
    seen_ds: dict[str, str] = {}
    used_cpus: dict[int, str] = {}
    for spec in lane_specs:
        name = spec.get("name") or f"lane{len(lanes)}"
        params = {**defaults, **(spec.get("parameters") or {})}
        cpus = str(spec.get("cpus", "")).strip()
        for cpu in _cpu_set(cpus) if cpus else ():
            if cpu in used_cpus:
                raise SystemExit(f"error: cpu {cpu} is used by lanes '{used_cpus[cpu]}' and '{name}'")
            used_cpus[cpu] = name

        lane = Lane(name, cpus, str(spec.get("heap") or run.get("heap") or ""),
                    {k: v for k, v in params.items() if k not in SWEEP},
                    young=str(spec.get("young") or run.get("young") or ""))
        for ds in spec.get("datasets") or []:
            if ds not in catalog:
                raise SystemExit(f"error: lane '{name}': unknown dataset '{ds}' (known: {', '.join(catalog)})")
            if ds in seen_ds:
                raise SystemExit(f"error: dataset '{ds}' is in lanes '{seen_ds[ds]}' and '{name}'")
            if not Path(catalog[ds]).is_file():
                raise SystemExit(f"error: dataset file not found: {catalog[ds]}")
            seen_ds[ds] = name
            axes = [_list(params.get(a, d)) for a, d in
                    zip(SWEEP, (["gaussian"], [10], [1], ["ivu"], [True], [True]))]
            if ds in real:
                axes[0] = ["real"]
            for wdist, K, mer, bound, inc, topk in itertools.product(*axes):
                lane.cells.append(Cell(ds, catalog[ds], K, mer, bound, inc, topk, wdist))
        lanes.append(lane)
    return Config(run, lanes)
