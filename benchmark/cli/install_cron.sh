#!/usr/bin/env bash
# Install (or remove) the cron entry that redraws the plots of the latest run.
#
#   ./benchmark/cli/install_cron.sh                 every 15 minutes
#   ./benchmark/cli/install_cron.sh "*/5 * * * *"   custom schedule
#   ./benchmark/cli/install_cron.sh --remove
set -euo pipefail
ROOT=$(cd "$(dirname "$(readlink -f "${BASH_SOURCE[0]}")")/../.." && pwd)
TAG="# top-k-husm-mg plot job"

current=$(crontab -l 2>/dev/null | grep -vF "$TAG" || true)
if [ "${1:-}" = "--remove" ]; then
  printf '%s\n' "$current" | crontab -
  echo "cron entry removed"
  exit 0
fi
schedule=${1:-*/15 * * * *}
entry="$schedule cd $ROOT && python3 -m benchmark.libs.orchestrator.plot_job >> benchmark/results/plot_job.log 2>&1 $TAG"
printf '%s\n%s\n' "$current" "$entry" | sed '/^$/d' | crontab -
echo "installed: $entry"
