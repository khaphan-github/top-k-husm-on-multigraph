#!/usr/bin/env python3
"""Run ``dump_patterns.sh`` (and the viewer) for every combination in a YAML config.

    ./benchmark/cli/dump_patterns.sh                      # benchmark/cli/patterns.yaml
    ./benchmark/cli/dump_patterns.sh --config other.yaml

Every non-null key of ``parameters`` other than ``dataset`` becomes a miner option
(``max_m`` -> ``--max-m``).
"""

from __future__ import annotations

import argparse
import itertools
import os
import subprocess
import sys
from pathlib import Path

import yaml

REPO = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(REPO))

from benchmark.libs.orchestrator.config import values  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", type=Path, default=REPO / "benchmark/cli/patterns.yaml")
    config = yaml.safe_load(parser.parse_args().config.read_text(encoding="utf-8"))
    run, params = config.get("run") or {}, dict(config["parameters"])
    datasets = values(params.pop("dataset"))
    ks, mers = values(params.pop("K", 10)), values(params.pop("mer", 1))
    labels = values(params.pop("nlabels", None) or 20)
    out_dir = REPO / run.get("out_dir", "benchmark/results/patterns/")
    env = dict(os.environ, HEAP=str(run.get("heap", "4g")))

    if env.get("BENCH_SKIP_BUILD") != "1":
        subprocess.run(["./benchmark/cli/build_artifact.sh", "-DskipTests"], cwd=REPO, check=True)
    env["BENCH_SKIP_BUILD"] = "1"

    failed = []
    for dataset, k, mer, nlabels in itertools.product(datasets, ks, mers, labels):
        name = f"{dataset}-K{k}-mer{mer}" + (f"-L{nlabels}" if nlabels != 20 else "")
        command = ["./benchmark/cli/dump_patterns.sh", dataset, "--K", str(k), "--mer", str(mer),
                   "--nlabels", str(nlabels), "--out", str(out_dir / f"{name}.json")]
        for key, value in params.items():
            if value is not None:
                text = str(value).lower() if isinstance(value, bool) else str(value)
                command += ["--" + key.replace("_", "-"), text]
        print(f"== {name}", flush=True)
        try:
            subprocess.run(command, cwd=REPO, env=env, check=True,
                           timeout=run.get("timeout_sec"))
            if run.get("view", True):
                subprocess.run([sys.executable, "benchmark/libs/visualize/pattern_view.py",
                                str(out_dir / f"{name}.json"), "--top", str(run.get("top", 10)),
                                "--min-edges", str(run.get("min_edges") or 1)],
                               cwd=REPO, check=True)
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
            # one slow or failing combination must not stop the others
            print(f"failed: {name}: {type(error).__name__}", file=sys.stderr, flush=True)
            failed.append(name)
    if failed:
        print("failed combinations: " + ", ".join(failed), file=sys.stderr)
    return 1 if failed else 0


if __name__ == "__main__":
    raise SystemExit(main())
