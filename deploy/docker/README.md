<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# muka Mail Store

Minimaler, eigenständiger Mail-Speicher: Nextcloud mit der Mail-App aus muka Mail Plus, als Docker-Stack. Kein Paket
installieren, kein Upgrade-Skript. Die App ist im Image enthalten.

English: [README.en.md](README.en.md)

## Bestandteile

| Dienst | Zweck |
|---|---|
| `app` | Nextcloud mit Mail-App (Image `ghcr.io/muka-dev/muka-mail-store`) |
| `cron` | Hintergrundjobs alle 5 Minuten |
| `db` | PostgreSQL 17 |
| `redis` | Datei-Locking und Cache, 64 MB |
| `caddy` | TLS (Let's Encrypt automatisch), HSTS |

## Einrichtung

Voraussetzungen: Linux-Server mit Docker und Compose, DNS-A-Eintrag für die Domain, Ports 80 und 443 offen.

```bash
V=6.0.0-alpha.8
B=https://github.com/muka-dev/muka-mail-plus/releases/download/v$V-slim
curl -fLO $B/docker-compose.yml -fLO $B/Caddyfile
curl -fLo .env $B/env.example
```

In `.env` `NC_DOMAIN`, `NC_ADMIN_PASSWORD`, `DB_PASSWORD` und `REDIS_PASSWORD` setzen. Zufällige Werte:

```bash
openssl rand -base64 24
```

Starten (erster Start dauert 1 bis 2 Minuten):

```bash
docker compose up -d
```

Danach `https://<NC_DOMAIN>` öffnen, mit `NC_ADMIN_USER` anmelden, die Mail-App öffnen.

## Anmeldung

Ein eigenes lokales Konto mit Passwort und TOTP ist der einfachste Weg. TOTP unter Persönliche Einstellungen, Sicherheit.
Erzwingen:

```bash
docker compose exec -u www-data app php occ twofactorauth:enforce --on
```

Weitere Konten nur per `occ user:add`. Keine Selbstregistrierung.

## Update

Neue Version in `.env` bei `MAIL_STORE_IMAGE` eintragen (Tag `…-nc34` bleibt, wenn Nextcloud gleich bleibt), dann:

```bash
docker compose pull && docker compose up -d
```

Nextcloud-Hauptversionen nicht überspringen. Für einen Sprung auf eine neue Hauptversion gibt es einen neuen Image-Tag.

## Backup

Vor jedem Update ausführen:

```bash
docker compose exec -T -u www-data app php occ maintenance:mode --on
docker compose exec -T db pg_dump -U nextcloud -Fc nextcloud > "db-$(date +%F).dump"
tar czf "files-$(date +%F).tar.gz" --exclude='*/preview' data/html
docker compose exec -T -u www-data app php occ maintenance:mode --off
```

Backups liegen auf dem Server. Zusätzlich extern sichern. Die Wiederherstellung ist nicht getestet: Dump per `pg_restore`
in die Datenbank, `data/html` zurückspielen.

## Eigener Reverse Proxy

Läuft auf dem Server bereits ein Proxy mit TLS, den Dienst `caddy` aus `docker-compose.yml` entfernen. `app` in das Netz
des Proxys hängen und `TRUSTED_PROXIES` auf dessen Subnetz setzen, sonst wirkt der Brute-Force-Schutz auf den Proxy.

## Ressourcen

Im Leerlauf unter 400 MB RAM. Unter Last sind 1 bis 1,5 GB für `app` realistisch. Richtwert: 2 vCPU, 4 GB RAM und 40 GB
Platte für einen Nutzer. Mail-Anhänge liegen nicht lokal, der Cache liegt in der Datenbank.

## Lizenz und Quellcode

- Mail-App und diese Konfiguration: AGPL-3.0-or-later. Quellcode: https://github.com/muka-dev/muka-mail-plus (Tag `v$V-slim`).
- Basis-Image: Nextcloud (Marke der Nextcloud GmbH). Dieses Image ist ein unabhängiges Projekt und wird von der Nextcloud GmbH nicht geprüft oder unterstützt.
- Lizenztexte liegen im Image unter `custom_apps/mail/COPYING` und `custom_apps/mail/LICENSES`.

<!-- Optional: Kontakt für Support und Hosting hier eintragen, sobald vorhanden. -->
