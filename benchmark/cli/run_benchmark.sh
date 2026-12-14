#!/usr/bin/env bash
# Build the jar and start a benchmark, all in the background: returns at once.
#
#   ./benchmark/cli/run_benchmark.sh [CONFIG]                  new run
#   ./benchmark/cli/run_benchmark.sh --resume                  latest run, with its saved config
#   ./benchmark/cli/run_benchmark.sh CONFIG --resume           latest run of CONFIG, file read again
#   ./benchmark/cli/run_benchmark.sh [CONFIG] --resume RUN_ID  a specific run
#
# CONFIG: a yaml path (relative to the repo root) or a file name in benchmark/conf;
# default thesis-real-weight. `run.mode: new|resume` (+ `run.run_id`) sets the mode.
# Build/start output: benchmark/results/launch.log
# Progress: bench.py status | stop: stop_benchmark.sh | BENCH_SKIP_BUILD=1 reuses the jar.
set -euo pipefail
cd "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/../.."

command -v java >/dev/null || { echo "error: java not on PATH" >&2; exit 1; }
log=benchmark/results/launch.log
if [ "${BENCH_DETACHED:-0}" != "1" ]; then
  mkdir -p benchmark/results
  # fail here, in the terminal, on a bad config or run id
  python3 -m benchmark.libs.orchestrator.bench start --check "$@"
  # `mvn clean` would delete the jar under a running campaign
  if [ "${BENCH_SKIP_BUILD:-0}" != "1" ]; then
    for f in benchmark/results/*/bench.pid; do
      if [ -f "$f" ] && kill -0 "$(cat "$f")" 2>/dev/null; then
        echo "error: a benchmark is running ($(dirname "$f")): stop it first, or set BENCH_SKIP_BUILD=1 to start next to it with the current jar" >&2
        exit 1
      fi
    done
  fi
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
