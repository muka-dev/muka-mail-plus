#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
# Nutzung: ./install-mail.sh <mail-X.tar.gz|URL> [<sha256-Datei>]
# Entpackt das Release-Paket nach ./apps/mail (Prüfsumme wird geprüft, wenn angegeben).
set -eu
src="${1:?Paket (Datei oder URL) angeben}"
sum="${2:-}"
cd "$(dirname "$0")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
case "$src" in
    http*) curl -fsSL -o "$tmp/mail.tar.gz" "$src" ;;
    *) cp "$src" "$tmp/mail.tar.gz" ;;
esac
if [ -n "$sum" ]; then
    expected="$(cut -d' ' -f1 "$sum")"
    echo "$expected  $tmp/mail.tar.gz" | sha256sum -c -
fi
tar -xzf "$tmp/mail.tar.gz" -C "$tmp"
[ -f "$tmp/mail/appinfo/info.xml" ] || { echo "Kein gültiges Mail-Paket" >&2; exit 1; }
mkdir -p apps
rm -rf apps/mail.new
mv "$tmp/mail" apps/mail.new
# Mit .git-Ordner überspringt Nextcloud Store-Updates, sonst ersetzt occ upgrade den Fork durch das Original
mkdir -p apps/mail.new/.git
rm -rf apps/mail
mv apps/mail.new apps/mail
chown -R 33:33 apps 2>/dev/null || true
grep -m1 '<version>' apps/mail/appinfo/info.xml
echo "Fertig. Neustart und Upgrade: docker compose up -d && docker compose exec -u www-data app php occ upgrade"
