<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# muka Mail Store

A minimal, self-contained mail store: Nextcloud with the mail app from muka Mail Plus, as a Docker stack. No package to
install and no upgrade script. The app is part of the image.

Deutsch: [README.md](README.md)

## Components

| Service | Purpose |
|---|---|
| `app` | Nextcloud with the mail app (image `ghcr.io/muka-dev/muka-mail-store`) |
| `cron` | Background jobs every 5 minutes |
| `db` | PostgreSQL 17 |
| `redis` | File locking and cache, 64 MB |
| `caddy` | TLS (automatic Let's Encrypt), HSTS |

## Setup

Requirements: Linux server with Docker and Compose, a DNS A record for your domain, ports 80 and 443 open.

```bash
V=6.0.0-alpha.8
B=https://github.com/muka-dev/muka-mail-plus/releases/download/v$V-slim
curl -fLO $B/docker-compose.yml -fLO $B/Caddyfile
curl -fLo .env $B/env.example
```

In `.env`, set `NC_DOMAIN`, `NC_ADMIN_PASSWORD`, `DB_PASSWORD` and `REDIS_PASSWORD`. Random values:

```bash
openssl rand -base64 24
```

Start (the first start takes 1 to 2 minutes):

```bash
docker compose up -d
```

Then open `https://<NC_DOMAIN>`, log in with `NC_ADMIN_USER`, and open the mail app.

## Sign-in

A local account with password and TOTP is the simplest option. Enable TOTP under Personal settings, Security.
To enforce it:

```bash
docker compose exec -u www-data app php occ twofactorauth:enforce --on
```

Further accounts only via `occ user:add`. No self-registration.

## Update

Set the new version in `MAIL_STORE_IMAGE` in `.env`, then:

```bash
docker compose pull && docker compose up -d
```

Do not skip Nextcloud major versions. A jump to a new major version comes with a new image tag.

## Backup

Run before each update:

```bash
docker compose exec -T -u www-data app php occ maintenance:mode --on
docker compose exec -T db pg_dump -U nextcloud -Fc nextcloud > "db-$(date +%F).dump"
tar czf "files-$(date +%F).tar.gz" --exclude='*/preview' data/html
docker compose exec -T -u www-data app php occ maintenance:mode --off
```

Backups stay on the server. Copy them off-site as well. Restore is not tested: restore the dump with `pg_restore` into
the database and put `data/html` back.

## Own reverse proxy

If a TLS proxy already runs on the server, remove the `caddy` service from `docker-compose.yml`. Attach `app` to the
proxy's network and set `TRUSTED_PROXIES` to that subnet, otherwise brute-force protection applies to the proxy.

## Resources

Under 400 MB RAM when idle. Under load, 1 to 1.5 GB for `app` is realistic. Guideline: 2 vCPU, 4 GB RAM and 40 GB disk
for one user. Mail attachments are not stored locally; the cache lives in the database.

## License and source

- Mail app and this configuration: AGPL-3.0-or-later. Source: https://github.com/muka-dev/muka-mail-plus (tag `v$V-slim`).
- Base image: Nextcloud (trademark of Nextcloud GmbH). This image is an independent project and is not reviewed or supported by Nextcloud GmbH.
- License texts are in the image at `custom_apps/mail/COPYING` and `custom_apps/mail/LICENSES`.

<!-- Optional: add a support and hosting contact here once available. -->
