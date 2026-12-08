#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
# Nutzung: ./backup.sh [Zielordner]   (Standard: ./backups). Per Cron nutzbar, z. B. täglich um 03:30.
set -eu
cd "$(dirname "$0")"
dest="${1:-./backups}"
stamp="$(date +%Y%m%d-%H%M%S)"
mkdir -p "$dest"
occ() { docker compose exec -T -u www-data app php occ "$@"; }
occ maintenance:mode --on
trap 'occ maintenance:mode --off' EXIT
docker compose exec -T db sh -c 'pg_dump -U nextcloud -Fc nextcloud' > "$dest/db-$stamp.dump"
tar -czf "$dest/files-$stamp.tar.gz" --exclude='*/preview' -C data/html config data
find "$dest" -type f -mtime +14 -delete
echo "Backup: $dest/*-$stamp.*"
