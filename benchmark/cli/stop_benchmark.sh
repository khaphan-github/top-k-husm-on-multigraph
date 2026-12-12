#!/usr/bin/env bash
# Stop the running benchmark (or RUN_ID). Finished cells are kept; resume with
# `run_benchmark.sh --resume`.
set -euo pipefail
cd "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/../.."
exec python3 -m benchmark.libs.orchestrator.bench stop "$@"
