#!/usr/bin/env bash
# Builds the test env from scratch, seeds a mailbox and runs the smoke test.
# Usage: tests/docker-env/run.sh [message-count]   (default 20000)
set -euo pipefail
cd "$(dirname "$0")"
N=${1:-20000}
DC="docker compose"
OCC="$DC exec -T -u www-data nc php occ"
[ -d ../../vendor ] || (cd ../.. && composer install --no-dev -o)
$DC down -v
$DC up -d
until $OCC status 2>&1 | grep -q "installed: true"; do sleep 5; done
$OCC app:enable mail
$DC exec -T nc php /seed.php imap test "$N"
$OCC mail:account:create admin Admin admin@example.org imap 143 none test test imap 25 none test test
time $OCC mail:account:sync 1 -vv | tail -3
[ "${SKIP_SMOKE:-}" = 1 ] || python3 smoke.py
