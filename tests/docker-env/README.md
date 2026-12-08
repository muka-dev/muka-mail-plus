# Testumgebung Nextcloud + Mail (Fork)

Nextcloud 34 (stable-apache) mit diesem Checkout als App `mail`, MariaDB und Dovecot (IMAP, Benutzer `test`/`test`).
Getestet wird immer der Code, der gerade ausgecheckt ist. Voraussetzung: Docker, `composer`, `python3`.

```bash
tests/docker-env/run.sh 20000      # baut alles neu, füllt 20.000 Mails, startet den Smoke-Test
```

Der Smoke-Test (`smoke.py`) prüft über die REST-API und verifiziert direkt auf dem IMAP-Server:
Initial-Sync, inkrementeller Sync, gelesen/ungelesen, Spam und Kein Spam, Papierkorb leeren, Entwürfe.
Die Oberfläche (Vue) wird nicht getestet. Nextcloud ist danach unter http://localhost:8080 erreichbar (admin/admin).
Die Mails liegen im Postfach `test`, das Konto `admin@example.org` zeigt darauf.

## Upgrade-Test

```bash
git worktree add /tmp/mail-upstream v5.13.5 && (cd /tmp/mail-upstream && composer install --no-dev -o)
OLD_DIR=/tmp/mail-upstream tests/docker-env/upgrade.sh 5000
```

Installiert zuerst die Upstream-Version, legt Konto und Mails an, tauscht dann das App-Verzeichnis gegen den Fork,
führt `occ upgrade` und `occ db:add-missing-indices` aus und vergleicht Datenbestand, Migrationsstand und Indizes.
