#!/usr/bin/env bash
# Mine one configuration once and dump the patterns as networkx node-link JSON.
#
#   ./benchmark/cli/dump_patterns.sh                       settings from benchmark/cli/patterns.yaml
#   ./benchmark/cli/dump_patterns.sh --config FILE.yaml
#   ./benchmark/cli/dump_patterns.sh DATASET [mining options]
#   ./benchmark/cli/dump_patterns.sh london-transport --K 20 --mer 2
#
# Uses benchmark/dataset/formated/DATASET.weighted.txt with its real weights if present,
# else DATASET.txt with generated weights. Output: benchmark/results/patterns/ (--out overrides).
# BENCH_SKIP_BUILD=1 reuses the jar; HEAP sets -Xmx (default 4g).
set -euo pipefail
config_given=0
if [ $# -eq 0 ] || [[ $1 == --config* ]]; then config_given=1; fi
[ $config_given = 1 ] || [[ $1 != -* ]] || { echo "usage: $0 [--config FILE | DATASET [mining options]]" >&2; exit 2; }
root=$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/../..
# a relative --config path is resolved from the caller's directory
[ $config_given = 0 ] || exec python3 "$root/benchmark/libs/visualize/pattern_run.py" "$@"
cd "$root"

dataset=$1
shift
given() { local a f=$1; shift; for a in "$@"; do [[ $a == "$f" || $a == "$f="* ]] && return 0; done; return 1; }

defaults=()
if ! given --edges-file "$@"; then
  data=benchmark/dataset/formated/$dataset
  if [ -f "$data.weighted.txt" ]; then
    defaults+=(--edges-file "$data.weighted.txt")
    given --weight "$@" || given --wdist "$@" || defaults+=(--weight real)
  else
    defaults+=(--edges-file "$data.txt")
  fi
fi
given --out "$@" || given --out-file "$@" || defaults+=(--out benchmark/results/patterns/)

[ "${BENCH_SKIP_BUILD:-0}" = "1" ] || ./benchmark/cli/build_artifact.sh -DskipTests >&2
jar=$(ls artifact/target/top-k-husm-mg-*.jar | head -n 1)
exec java -Xmx"${HEAP:-4g}" -cp "$jar" topk.husm.mg.cli.MgPatternDump "$dataset" "${defaults[@]}" "$@"
