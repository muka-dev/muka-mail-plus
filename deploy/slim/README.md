<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Schlanke Nextcloud nur für muka Mail Plus

Eigene, kleine Nextcloud-Instanz, in der nur die Mail-App des Forks läuft. Gedacht für Fälle, in denen die Haupt-Nextcloud
(z. B. gemanagt, nur `occ`) den Fork nicht installieren kann.

## Bestandteile

| Dienst | Image | Zweck |
|---|---|---|
| `app` | `nextcloud:34-apache` | Nextcloud (33 bis 36 laut `appinfo/info.xml`) |
| `cron` | wie `app` | Hintergrundjobs alle 5 Minuten (Mail-Sync, Aufräumen) |
| `db` | `postgres:17-alpine` | Datenbank. PostgreSQL statt SQLite (Mail schreibt viel und parallel) und statt MariaDB (geringerer Speicherbedarf bei gleicher Robustheit, saubere Transaktionen) |
| `redis` | `redis:7-alpine` | Datei-Locking und Cache, auf 64 MB begrenzt |

TLS, HSTS und Weiterleitungen übernimmt ein vorhandener Reverse Proxy (siehe unten), der Stack öffnet selbst keine Ports.

Beim Start deaktiviert `hooks/10-slim.sh` nicht benötigte Standard-Apps (Dashboard, Photos, Teilen, Papierkorb,
Versionen u. a.), aktiviert `mail` und `twofactor_totp`, stellt Cron ein und leert das Willkommens-Verzeichnis.

## Einrichtung

Voraussetzungen: Linux-Server mit Docker + Compose, DNS-A-Record für die Domain, ein Reverse Proxy mit TLS
(z. B. der Platform-Caddy).

```bash
cd deploy/slim
cp .env.example .env
```

In `.env` Domain und Passwörter setzen (zufällige Werte erzeugen):

```bash
openssl rand -base64 24
```

Release-Paket installieren (Prüfsumme wird kontrolliert):

```bash
./install-mail.sh mail-6.0.0-alpha.8.tar.gz mail-6.0.0-alpha.8.tar.gz.sha256
```

Starten (erster Start dauert 1 bis 2 Minuten, Nextcloud installiert sich selbst):

```bash
docker compose up -d
```

Danach `https://<Domain>` öffnen, mit `NC_ADMIN_USER` anmelden und die Mail-App öffnen.

## Anmeldung

Empfehlung: eigener lokaler Account in dieser Instanz (Passwort plus TOTP). Single Sign-on gegen die Haupt-Nextcloud wäre nur
möglich, wenn dort ein OIDC-Provider läuft und hier `user_oidc` installiert wird. Das erfordert Apps auf der gemanagten
Instanz und bringt für ein Ein-Personen-Setup keinen Nutzen. Es gibt keine Selbstregistrierung; weitere Konten nur per
`occ user:add`.

TOTP aktivieren: unter Persönliche Einstellungen, Sicherheit, "TOTP". Danach optional erzwingen:

```bash
docker compose exec -u www-data app php occ twofactorauth:enforce --on
```

## Betrieb

Update der Mail-App (neues Release-Paket):

```bash
./backup.sh && ./install-mail.sh <neues-paket.tar.gz> <sha256-Datei> && docker compose exec -u www-data app php occ upgrade
```

`install-mail.sh` legt den leeren Ordner `apps/mail/.git` an. Er muss bleiben: Ohne ihn ersetzt `occ upgrade` den Fork durch
das originale Mail aus dem App-Store, sobald dort eine höhere Version steht.

Update von Nextcloud: `NC_VERSION` in `.env` um jeweils eine Hauptversion erhöhen (keine Version überspringen), dann:

```bash
docker compose pull && docker compose up -d
```

Backup (Datenbank, `config/` und `data/`; Wartungsmodus währenddessen an, Aufbewahrung 14 Tage):

```bash
./backup.sh
```

Täglich per Cron, z. B. `30 3 * * * cd /opt/slim && ./backup.sh /var/backups/nc`. Backups sollten zusätzlich außerhalb des
Servers liegen. Das Mail-Paket wird nicht gesichert, es kommt aus dem Release.

Wiederherstellung: Container stoppen, `data/html/config` und `data/html/data` aus dem Archiv zurückspielen, DB mit
`docker compose exec -T db pg_restore -U nextcloud -d nextcloud --clean --if-exists < db-….dump` einspielen, starten.
(Dieser Weg ist nicht getestet, nur die Erzeugung der Sicherung.)

## Reverse Proxy

Der Proxy hängt sich in das Netz `slim_internal` dieses Stacks und spricht die Instanz über `slim-app-1:80` an. Dieser
Stack muss deshalb zuerst laufen. `TRUSTED_PROXIES` enthält das Subnetz von `slim_internal` bereits.
Ist das Subnetz auf dem Server schon belegt, in `.env` ein anderes als `NC_SUBNET` setzen, nicht in der Compose-Datei.

Für den Platform-Caddy steht der Block in `muka-dev/service-provider-platform`, Datei `caddy/Caddyfile`, Eintrag
`mail.m-ko.de`: TLS, HSTS, CardDAV/CalDAV-Redirect, 512 MB Request-Limit und `reverse_proxy slim-app-1:80`.
`NC_DOMAIN` in `.env` muss zur Domain dieses Blocks passen.

## Ressourcen

Gemessen im Leerlauf mit Mail-App: app ca. 280 MB, db ca. 50 MB, redis ca. 5 MB, cron ca. 2 MB, zusammen unter
400 MB. Unter Last (Synchronisation großer Postfächer) sind 1 bis 1,5 GB für `app` realistisch. Ein Server mit 2 vCPU und 4 GB RAM
(Hetzner CX22/CX23) reicht für einen Nutzer; 40 GB Platte genügen, solange Mail-Anhänge nicht lokal gespeichert werden
(der Cache liegt in der Datenbank).

## Sicherheit

- Alle Passwörter nur in `.env` (nicht im Git, steht in `.gitignore`).
- Der Stack öffnet keine Ports; Nextcloud, Datenbank und Redis sind nur im Docker-Netz `slim_internal` erreichbar.
- Keine Registrierung, Brute-Force-Schutz von Nextcloud ist aktiv, HSTS setzt der Proxy.
- Server-Firewall: nur 22 (besser nur per Schlüssel), 80 und 443.
