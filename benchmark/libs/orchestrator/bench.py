#!/usr/bin/env python3
"""Multigraph benchmark orchestrator (driven by run_benchmark.sh / stop_benchmark.sh).

    bench.py start [CONFIG] [--resume [RUN_ID]]   new run, or continue the unfinished cells of one
    bench.py status [RUN_ID]                      progress per lane
    bench.py stop [RUN_ID]                        stop the live run(s)

CONFIG is a yaml path or a file name in benchmark/conf. `--resume` alone continues the
latest run with the config saved in it; `CONFIG --resume` continues the latest run of
that config and reads the file again.

Every start creates (or reuses, with --resume) a run directory under
`run.output_root`, see store.py. Lanes run in parallel, cells of a lane in order.
"""

from __future__ import annotations

import argparse
import json
import os
import platform
import shlex
import shutil
import signal
import subprocess
import sys
import threading
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import benchmark.libs.orchestrator.config as config
import benchmark.libs.orchestrator.grid as grid
from benchmark.libs.orchestrator.store import TERMINAL, Run, now

DEFAULT_CONFIG = "benchmark/conf/thesis-real-weight.yaml"
# yaml key -> JVM flag, for the options that are not swept
FLAGS = {"label_mode": "--label-mode",
         "max_m": "--max-m", "max_v": "--max-v", "min_util": "--min-util",
         "mem_logger_ms": "--mem-logger-ms", "log_level": "--log-level", "profile": "--profile"}


def fmt(value) -> str:
    return str(value).lower() if isinstance(value, bool) else str(value)


class Worker:
    """Runs the cells of one lane, one JVM at a time."""

    def __init__(self, cfg: config.Config, lane: config.Lane, run: Run, stop, procs):
        self.run_cfg, self.lane, self.run = cfg.run, lane, run
        self.stop, self.procs = stop, procs
        self.timed_out = [c for c in lane.cells if run.status(c.id) == "timeout"]

    def command(self, cell: config.Cell) -> list[str]:
        r, p = self.run_cfg, self.lane.params
        flags = [f"-Xms{self.lane.heap}", f"-Xmx{self.lane.heap}"] if self.lane.heap else []
        if self.lane.young:
            flags.append(f"-Xmn{self.lane.young}")
        opts = os.environ.get("BENCH_JAVA_OPTS", " ".join(flags))
        cmd = ["taskset", "-c", self.lane.cpus] if self.lane.cpus else []
        cmd += ["java", *shlex.split(opts), "-cp", r["jar"], r.get("main", "topk.husm.mg.cli.MgBenchOne"),
                cell.dataset, "--edges-file", cell.path, "--K", str(cell.K), "--mer", str(cell.mer),
                "--use-bound", cell.bound, "--incremental-domains", fmt(cell.inc),
                "--enable-top-k", fmt(cell.topk), "--wdist", cell.wdist, "--nlabels", str(cell.nlabels)]
        for key, flag in FLAGS.items():
            value = p.get(key, r.get(key))
            if isinstance(value, list):   # a swept-looking list: the first value wins
                value = value[0] if value else None
            if value not in (None, "", "off") and not (key == "mem_logger_ms" and value == 0):
                cmd += [flag, fmt(value)]
        return cmd + ["--warmup", str(r.get("warmup", 3)), "--repeats", str(r.get("repeats", 5))]

    def execute(self, cell: config.Cell, log) -> tuple[str, dict] | None:
        """(status, result json) or None when interrupted by `stop`."""
        r = self.run_cfg
        runs = r.get("warmup", 3) + r.get("repeats", 5)
        budget = r.get("timeout_sec", 1800) * runs   # timeout_sec is per mining run
        cmd = self.command(cell)
        log.write(f"{'=' * 80}\n[{now()}] {cell.id}\nCMD: {shlex.join(cmd)}\nTIMEOUT: {budget}s for {runs} runs\n")
        log.flush()
        started = time.time()
        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=log, text=True, start_new_session=True)
        self.procs.add(proc)
        status = "ok"
        try:
            out, _ = proc.communicate(timeout=budget)
        except subprocess.TimeoutExpired:
            os.killpg(proc.pid, signal.SIGKILL)
            out, _ = proc.communicate()
            status = "timeout"
        finally:
            self.procs.discard(proc)
        log.write(f"EXIT: {status} rc={proc.returncode} ({time.time() - started:.0f}s)\n\n")
        log.flush()
        if self.stop.is_set():
            return None
        if status == "ok":
            try:
                result = json.loads(out)
            except ValueError:
                result = None
            if isinstance(result, dict) and "cpu_ms" in result and proc.returncode == 0:
                return "ok", result
            return "failed", {}
        return status, {}

    def blocker(self, cell: config.Cell):
        """A timed-out cell of the same group that is no harder than `cell`."""
        return next((t for t in self.timed_out
                     if t.group == cell.group and t.K <= cell.K and t.mer <= cell.mer), None)

    def __call__(self) -> None:
        with (self.run.logs / f"{self.lane.name}.log").open("a") as log:
            for cell in self.lane.cells:
                if self.stop.is_set():
                    return
                if self.run.status(cell.id) in TERMINAL:
                    continue
                base = {"dataset": cell.dataset, "wdist": cell.wdist, "nlabels": cell.nlabels}
                if (blocker := self.blocker(cell)):
                    print(f"[{self.lane.name}] skipped {cell.id}: {blocker.id} timed out")
                    self.run.write(cell.id, self.lane.name, "skipped", base)
                    continue
                print(f"[{self.lane.name}] {cell.id}", flush=True)
                outcome = self.execute(cell, log)
                if outcome is None:
                    return
                status, result = outcome
                self.run.write(cell.id, self.lane.name, status, {**base, **result})
                if status == "timeout":
                    self.timed_out.append(cell)
                if status != "ok":
                    print(f"[{self.lane.name}] {status}: {cell.id}", flush=True)


def plot_loop(cfg_path: str, run: Run, every_min: float, finished: threading.Event) -> None:
    """Redraw the plots every `every_min` minutes and once more when the run ends."""
    cmd = ["nice", "-n", "19", sys.executable, "-m", "benchmark.libs.orchestrator.plot_job",
           run.id, "--config", cfg_path]   # low priority: never compete with the JVMs
    log = (run.logs / "plots.log").open("a")
    while not finished.wait(every_min * 60):
        subprocess.run(cmd, stdout=log, stderr=log)
    subprocess.run(cmd, stdout=log, stderr=log)


def write_grid(cfg: config.Config, run: Run) -> None:
    try:
        print(f"parameter grid: {grid.write(cfg, run.dir / 'grid' / 'grid.xlsx', run.id)}", flush=True)
    except Exception as err:   # e.g. openpyxl missing: never a reason not to benchmark
        print(f"warning: parameter grid not written: {err}", flush=True)


def serve(cfg: config.Config, run: Run, cfg_path: str) -> int:
    """Foreground orchestrator: runs every lane to the end (or until stopped)."""
    stop, procs = threading.Event(), set()

    def on_signal(*_):
        stop.set()
        for proc in list(procs):
            try:
                os.killpg(proc.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass

    for sig in (signal.SIGINT, signal.SIGTERM, signal.SIGHUP):
        signal.signal(sig, on_signal)

    run.pidfile.write_text(str(os.getpid()))
    total = sum(len(lane.cells) for lane in cfg.lanes)
    todo = sum(run.status(c.id) not in TERMINAL for lane in cfg.lanes for c in lane.cells)
    print(f"run {run.id}: {total} cells, {total - todo} finished, {todo} to run, "
          f"lanes: {', '.join(f'{l.name}[cpus={l.cpus or 'all'}]' for l in cfg.lanes)}", flush=True)
    write_grid(cfg, run)
    finished = threading.Event()
    plotter = None
    if (every := cfg.run.get("plot_every_min", 15)):
        plotter = threading.Thread(target=plot_loop, args=(cfg_path, run, every, finished))
        plotter.start()
    try:
        with ThreadPoolExecutor(len(cfg.lanes)) as pool:
            for future in [pool.submit(Worker(cfg, lane, run, stop, procs)) for lane in cfg.lanes]:
                future.result()
    finally:
        run.pidfile.unlink(missing_ok=True)
        run.export_csv()
        finished.set()
        if plotter:
            plotter.join()
    if stop.is_set():
        print("stopped; finished cells are kept, resume with: run_benchmark.sh --resume", flush=True)
        return 130
    print("done: " + ", ".join(f"{n} {s}" for s, n in sorted(Counter(r["status"] for r in run.records()).items())))
    return 0


def record_start(config_path: str, run: Run) -> None:
    """Snapshot the config and keep the provenance of the run in meta.json."""
    snapshot = run.dir / "config.yaml"
    if not (snapshot.exists() and os.path.samefile(config_path, snapshot)):
        shutil.copyfile(config_path, snapshot)
    meta_file = run.dir / "meta.json"
    meta = json.loads(meta_file.read_text()) if meta_file.exists() else {
        "run_id": run.id, "created_utc": now(), "host": f"{platform.platform()} / {os.cpu_count()} cpus",
        "java": (subprocess.run(["java", "-version"], capture_output=True, text=True)
                 .stderr.splitlines() or ["unknown"])[0],
    }
    meta.setdefault("starts_utc", []).append(now())
    meta_file.write_text(json.dumps(meta, indent=2))


def default_config() -> Path:
    return config.resolve(os.environ.get("CONFIG") or DEFAULT_CONFIG)


def prepare(args) -> tuple[config.Config, Path, Path, Run | None]:
    """(config, its file, output root, run to resume or None) for `start`."""
    spec = args.conf or args.config or os.environ.get("CONFIG")
    path = config.resolve(spec) if spec else default_config()
    cfg = config.load(path)
    root = Path(cfg.run.get("output_root", "benchmark/results"))
    if args.resume is None and cfg.run.get("mode") != "resume":
        return cfg, path, root, None
    run_id = args.resume or cfg.run.get("run_id") or None
    if run_id and not Run.all(root):
        raise SystemExit(f"error: no run in {root}")
    run = Run.find(root, run_id, cfg.name if spec else "")
    snapshot = run.dir / "config.yaml"
    if snapshot.exists():
        saved = config.load(snapshot)
        if not spec:
            cfg, path = saved, snapshot
        elif saved.name and saved.name != cfg.name:
            raise SystemExit(f"error: run {run.id} belongs to '{saved.name}', not '{cfg.name}'")
    return cfg, path, root, run


def cmd_start(args) -> int:
    cfg, path, root, run = prepare(args)
    if run and run.pid():
        raise SystemExit(f"error: run {run.id} is already running (pid {run.pid()})")
    if args.check:
        total = sum(len(lane.cells) for lane in cfg.lanes)
        print(f"config {path} ({cfg.name or 'unnamed'}): {total} cells, "
              + ", ".join(f"{l.name}[cpus={l.cpus or 'all'}]={len(l.cells)}" for l in cfg.lanes)
              + (f"; resume {run.id}" if run else "; new run"))
        for other in (r for r in Run.all(root) if r.pid()):
            print(f"warning: run {other.id} is running; shared CPU or memory distorts timings")
        return 0
    resume = run is not None
    root.mkdir(parents=True, exist_ok=True)
    run = run or Run.create(root, cfg.name)

    if args.foreground:
        record_start(str(path), run)
        return serve(cfg, run, str(path))
    log = (run.logs / "orchestrator.log").open("a")
    subprocess.Popen([sys.executable, "-m", __spec__.name, "--config", str(path), "start", "--foreground",
                      "--resume", run.id], stdout=log, stderr=log, stdin=subprocess.DEVNULL,
                     start_new_session=True)
    print(f"run {run.id} started in background ({'resumed' if resume else 'new'})")
    print(f"  grid: {run.dir}/grid/grid.xlsx")
    print(f"  dir : {run.dir}\n  logs: {run.logs}/<lane>.log\n  stop: ./benchmark/cli/stop_benchmark.sh")
    return 0


def output_root(args) -> Path:
    path = config.resolve(args.config) if args.config else default_config()
    return Path(config.load(path).run.get("output_root", "benchmark/results"))


def cmd_status(args) -> int:
    """The run asked for, else every live run, else the latest one."""
    root = output_root(args)
    if args.run_id:
        runs = [Run.find(root, args.run_id)]
    else:
        runs = [r for r in Run.all(root) if r.pid()] or [Run.find(root)]
    for run in runs:
        snapshot = run.dir / "config.yaml"
        cfg = config.load(snapshot if snapshot.exists() else default_config())
        state = f"running (pid {run.pid()})" if run.pid() else "not running"
        print(f"run {run.id}: {state}")
        done = {r["cell"]: r["status"] for r in run.records()}
        for lane in cfg.lanes:
            counts = Counter(done.get(c.id, "pending") for c in lane.cells)
            print(f"  {lane.name:<12} cpus={lane.cpus or 'all':<6} "
                  + " ".join(f"{s}={n}" for s, n in sorted(counts.items())))
    return 0


def cmd_stop(args) -> int:
    root = output_root(args)
    runs = [Run.find(root, args.run_id)] if args.run_id else Run.all(root)
    live = [r for r in runs if r.pid()]
    for run in live:
        pid = run.pid()
        print(f"stopping {run.id} (pid {pid})...")
        os.kill(pid, signal.SIGTERM)
        for _ in range(40):
            if not run.pid():
                break
            time.sleep(0.5)
        else:
            os.kill(pid, signal.SIGKILL)
    print("stopped; resume with: run_benchmark.sh --resume" if live else "not running (nothing to stop)")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--config", help=f"yaml path or name in benchmark/conf (env CONFIG; default {DEFAULT_CONFIG})")
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("start")
    p.add_argument("conf", nargs="?", metavar="CONFIG", help="yaml path or name in benchmark/conf")
    p.add_argument("--check", action="store_true", help="only load the config and report its cells")
    p.add_argument("--resume", nargs="?", const="", metavar="RUN_ID",
                   help="continue a run (default: the latest) instead of creating a new one")
    p.add_argument("--foreground", action="store_true", help=argparse.SUPPRESS)
    p.set_defaults(fn=cmd_start)
    for name, fn in (("status", cmd_status), ("stop", cmd_stop)):
        p = sub.add_parser(name)
        p.add_argument("run_id", nargs="?")
        p.set_defaults(fn=fn)
    args = ap.parse_args()
    return args.fn(args)


if __name__ == "__main__":
    sys.exit(main())
