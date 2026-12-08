#!/usr/bin/env bash
# Upgrade test: upstream release (OLD_DIR, e.g. a worktree of tag v5.13.5 with composer deps) -> this fork checkout.
# Usage: OLD_DIR=/path/to/upstream-checkout tests/docker-env/upgrade.sh [message-count]
set -euo pipefail
cd "$(dirname "$0")"
N=${1:-5000}
FORK_DIR=$(cd ../.. && pwd)
DC="docker compose"
OCC="$DC exec -T -u www-data nc php occ"
DBQ="$DC exec -T db mariadb -unc -pnc nc -N -e"
waitnc() { until $OCC status 2>&1 | grep -q "installed: true"; do sleep 5; done; }

$DC down -v
APP_DIR=$OLD_DIR $DC up -d
waitnc
$OCC app:enable mail
echo "== old version: $($OCC app:list | grep -A0 ' mail:')"
$DC exec -T nc php /seed.php imap test "$N"
$OCC mail:account:create admin Admin admin@example.org imap 143 none test test imap 25 none test test
$OCC mail:account:sync 1 | tail -1
$OCC mail:account:create admin Second second@example.org imap 143 none test test imap 25 none test test >/dev/null
echo "== before: $($DBQ 'select count(*) from oc_mail_messages') messages, $($DBQ 'select count(*) from oc_mail_accounts') accounts"
$DBQ "select version from oc_migrations where app='mail' order by version desc limit 1"
$DBQ "show index from oc_mail_messages" | awk '{print $3}' | sort -u | tr '\n' ' '; echo

echo "== switch app code to fork"
APP_DIR=$FORK_DIR $DC up -d --force-recreate nc
waitnc
$OCC status | grep -i "needsDbUpgrade" || true
$OCC upgrade 2>&1 | tail -15
$OCC db:add-missing-indices 2>&1 | tail -8
echo "== after: $($DBQ 'select count(*) from oc_mail_messages') messages, $($DBQ 'select count(*) from oc_mail_accounts') accounts"
$DBQ "select version from oc_migrations where app='mail' order by version desc limit 1"
$DBQ "show index from oc_mail_messages" | awk '{print $3}' | sort -u | tr '\n' ' '; echo
$OCC mail:account:sync 1 | tail -1
