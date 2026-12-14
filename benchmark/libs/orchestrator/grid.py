"""The parameter grid of a run as an Excel workbook, `<run>/grid/grid.xlsx`.

Written when a benchmark starts. By hand, for a config or an existing run:

    python3 -m benchmark.libs.orchestrator.grid <RUN_ID>      # -> <run>/grid/grid.xlsx
    python3 -m benchmark.libs.orchestrator.grid paper-main    # -> benchmark/results/grid/paper-main.xlsx

Sheets: `Run` (settings), `Parameters` (values of every dataset), `Grid` (cells per
K x mer), `Cells` (every cell in the order its lane runs it).
"""

from __future__ import annotations

import sys
from collections import Counter
from pathlib import Path

from benchmark.libs.orchestrator import config
from benchmark.libs.orchestrator.store import Run

# column title -> value of one cell
AXES = {"K": lambda c: c.K, "mer": lambda c: c.mer, "nlabels": lambda c: c.nlabels,
        "wdist": lambda c: c.wdist, "bound": lambda c: c.bound,
        "incremental_domains": lambda c: c.inc, "top_k": lambda c: c.topk}
OPTIONS = ("max_m", "max_v", "label_mode")


def _joined(values) -> str:
    return ", ".join(str(v).lower() if isinstance(v, bool) else str(v) for v in dict.fromkeys(values))


def _option(value) -> str:
    """A lane option that is not swept: like the JVM flags, the first of a list wins."""
    value = value[0] if isinstance(value, list) and value else value
    return "" if value in (None, []) else str(value)


def write(cfg: config.Config, path: Path, title: str) -> Path:
    from openpyxl import Workbook
    from openpyxl.styles import Alignment, Border, Font, PatternFill, Side

    head_font, head_fill = Font(bold=True), PatternFill("solid", fgColor="D9E1F2")
    thin = Side(style="thin", color="999999")
    border = Border(left=thin, right=thin, top=thin, bottom=thin)

    def table(sheet, rows: list[list]) -> None:
        """Append `rows` as one bordered table, the first row styled as its header."""
        for i, row in enumerate(rows):
            sheet.append(row)
            for cell in sheet[sheet.max_row][:len(row)]:
                cell.border = border
                cell.alignment = Alignment(horizontal="left", vertical="top")
                if i == 0:
                    cell.font, cell.fill = head_font, head_fill

    def fit(sheet, widths: list[int]) -> None:
        for i, width in enumerate(widths):
            sheet.column_dimensions[chr(ord("A") + i)].width = width

    def auto_width(sheet) -> None:
        fit(sheet, [min(max(len(str(c.value)) for c in column) + 3, 70) for column in sheet.columns])
        sheet.freeze_panes = "A2"

    cells = [(lane, c) for lane in cfg.lanes for c in lane.cells]
    datasets = [(lane, ds, [c for c in lane.cells if c.dataset == ds])
                for lane in cfg.lanes for ds in dict.fromkeys(c.dataset for c in lane.cells)]
    warmup, repeats = cfg.run.get("warmup", 3), cfg.run.get("repeats", 5)
    timeout = cfg.run.get("timeout_sec", 1800)

    book = Workbook()
    sheet = book.active
    sheet.title = "Run"
    table(sheet, [["setting", "value"], ["run", title], ["cells", len(cells)],
                  ["warmup", warmup], ["repeats", repeats],
                  ["timeout per mining run (s)", timeout],
                  ["timeout per cell (s)", timeout * (warmup + repeats)]])
    auto_width(sheet)

    sheet = book.create_sheet("Parameters")
    table(sheet, [["lane", "cpus", "heap", "dataset", *AXES, *OPTIONS, "cells"]]
          + [[lane.name, lane.cpus or "all", lane.heap, ds,
              *(_joined(get(c) for c in own) for get in AXES.values()),
              *(_option(lane.params.get(k)) for k in OPTIONS), len(own)]
             for lane, ds, own in datasets])
    auto_width(sheet)

    sheet = book.create_sheet("Grid")
    widest = 1
    for lane, ds, own in datasets:
        count = Counter((c.K, c.mer) for c in own)
        Ks, mers = sorted({k for k, _ in count}), sorted({m for _, m in count})
        widest = max(widest, len(mers) + 1)
        sheet.append([f"{ds} (lane {lane.name}): number of cells per K x mer"])
        sheet[sheet.max_row][0].font = head_font
        table(sheet, [["K \\ mer", *mers], *([K, *(count[K, m] for m in mers)] for K in Ks)])
        sheet.append([])
    fit(sheet, [12] * widest)   # fixed: the dataset titles spill over to the right

    sheet = book.create_sheet("Cells")
    table(sheet, [["#", "lane", "dataset", *AXES, "cell id"]]
          + [[i, lane.name, c.dataset, *(get(c) for get in AXES.values()), c.id]
             for i, (lane, c) in enumerate(cells, 1)])
    auto_width(sheet)
    sheet.auto_filter.ref = sheet.dimensions

    path.parent.mkdir(parents=True, exist_ok=True)
    book.save(path)
    return path


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    target = sys.argv[1]
    root = Path("benchmark/results")
    run = next((r for r in Run.all(root) if r.id == target), None)
    cfg = config.load(run.dir / "config.yaml" if run else config.resolve(target))
    name = cfg.name or Path(target).stem
    out = run.dir / "grid" / "grid.xlsx" if run else root / "grid" / f"{name}.xlsx"
    print(write(cfg, out, run.id if run else name))
    return 0


if __name__ == "__main__":
    sys.exit(main())
