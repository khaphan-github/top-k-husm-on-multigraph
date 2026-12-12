#!/usr/bin/env bash
# Build the jar and start a benchmark, all in the background: returns at once.
#
#   ./benchmark/cli/run_benchmark.sh                  new run, new run id
#   ./benchmark/cli/run_benchmark.sh --resume         continue the latest run's unfinished cells
#   ./benchmark/cli/run_benchmark.sh --resume RUN_ID  continue a specific run
#
# `run.mode: new|resume` (+ `run.run_id`) in benchmark.yaml sets the default.
# Build/start output: benchmark/results/launch.log
# Progress: bench.py status | stop: stop_benchmark.sh | BENCH_SKIP_BUILD=1 reuses the jar.
set -euo pipefail
cd "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/../.."

command -v java >/dev/null || { echo "error: java not on PATH" >&2; exit 1; }
log=benchmark/results/launch.log
if [ "${BENCH_DETACHED:-0}" != "1" ]; then
  mkdir -p benchmark/results
  # one launch at a time: `mvn clean` of a second one would break the first.
  # The background copy inherits the lock and holds it until the build is over.
  exec 9>>benchmark/results/.launch.lock
  flock -n 9 || { echo "error: another launch is still building, see $PWD/$log" >&2; exit 1; }
  BENCH_DETACHED=1 setsid nohup ./benchmark/cli/run_benchmark.sh "$@" >"$log" 2>&1 </dev/null &
  echo "building and starting in background, follow with: tail -f $PWD/$log"
  exit 0
fi

[ "${BENCH_SKIP_BUILD:-0}" = "1" ] || ./benchmark/cli/build_artifact.sh
exec python3 -m benchmark.libs.orchestrator.bench start "$@" 9>&-
