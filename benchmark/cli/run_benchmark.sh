#!/usr/bin/env bash
# Start a benchmark in the background (build the jar first).
#
#   ./benchmark/cli/run_benchmark.sh                  new run, new run id
#   ./benchmark/cli/run_benchmark.sh --resume         continue the latest run's unfinished cells
#   ./benchmark/cli/run_benchmark.sh --resume RUN_ID  continue a specific run
#
# `run.mode: new|resume` (+ `run.run_id`) in benchmark.yaml sets the default.
# Progress: bench.py status | stop: stop_benchmark.sh | BENCH_SKIP_BUILD=1 reuses the jar.
set -euo pipefail
cd "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/../.."

command -v java >/dev/null || { echo "error: java not on PATH" >&2; exit 1; }
[ "${BENCH_SKIP_BUILD:-0}" = "1" ] || ./benchmark/cli/build_artifact.sh
exec python3 -m benchmark.libs.orchestrator.bench start "$@"
