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
| `caddy` | `caddy:2-alpine` | TLS (Let's Encrypt automatisch), HSTS, Weiterleitung |

Beim Start deaktiviert `hooks/10-slim.sh` nicht benötigte Standard-Apps (Dashboard, Photos, Teilen, Papierkorb,
Versionen u. a.), aktiviert `mail` und `twofactor_totp`, stellt Cron ein und leert das Willkommens-Verzeichnis.

## Einrichtung

Voraussetzungen: Linux-Server mit Docker + Compose, DNS-A-Record für die Domain, Ports 80/443 offen.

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

## Hinter einem vorhandenen Proxy

Wenn auf dem Server schon ein Caddy läuft, der TLS übernimmt (z. B. der Platform-Caddy im Netz `proxy`), entfällt der
Caddy dieses Stacks. Die Instanz hängt dann nur im Netz `proxy` und wird von dort angesprochen.

`docker-compose.override.yml` neben die `docker-compose.yml` legen:

```yaml
services:
  caddy:
    profiles: [standalone]
  app:
    environment:
      TRUSTED_PROXIES: 172.21.0.0/16
    networks:
      internal: {}
      proxy:
        aliases: [mail-slim-app]
networks:
  proxy:
    external: true
```

Starten wie gewohnt mit `docker compose up -d`. Der Caddy dieses Stacks startet nicht mehr, weil das Profil
`standalone` nicht aktiv ist. `TRUSTED_PROXIES` muss das Subnetz des Netzes `proxy` enthalten, sonst zeigt Nextcloud
die Client-IPs des Proxys an und Brute-Force-Schutz wirkt auf den Proxy statt auf Nutzer. Das Subnetz steht mit
`docker network inspect proxy` unter `IPAM`.

Der passende Block für den Platform-Caddy steht in `muka-dev/service-provider-platform`, Datei `Caddyfile`, Eintrag
`mail.m-ko.de`: TLS, HSTS, CardDAV/CalDAV-Redirect, 512 MB Request-Limit und `reverse_proxy mail-slim-app:80`.
`NC_DOMAIN` in `.env` muss zur Domain dieses Blocks passen.

## Ressourcen

Gemessen im Leerlauf mit Mail-App: app ca. 280 MB, db ca. 50 MB, caddy ca. 15 MB, redis ca. 5 MB, cron ca. 2 MB, zusammen unter
400 MB. Unter Last (Synchronisation großer Postfächer) sind 1 bis 1,5 GB für `app` realistisch. Ein Server mit 2 vCPU und 4 GB RAM
(Hetzner CX22/CX23) reicht für einen Nutzer; 40 GB Platte genügen, solange Mail-Anhänge nicht lokal gespeichert werden
(der Cache liegt in der Datenbank).

## Sicherheit

- Alle Passwörter nur in `.env` (nicht im Git, steht in `.gitignore`).
- Nur Caddy öffnet Ports; Datenbank und Redis sind nur im internen Docker-Netz erreichbar.
- Keine Registrierung, Brute-Force-Schutz von Nextcloud ist aktiv, HSTS gesetzt.
- Server-Firewall: nur 22 (besser nur per Schlüssel), 80 und 443.

## Lokaler Test ohne Domain

In `.env` `NC_DOMAIN=localhost`, `HTTPS_BIND=127.0.0.1:8443`, `HTTP_BIND=127.0.0.1:8080` setzen. Caddy nutzt dann ein internes
Zertifikat, `curl -k https://localhost:8443` funktioniert.
