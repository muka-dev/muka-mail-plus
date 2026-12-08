# Upgrade von Nextcloud Mail auf den Fork

Der Fork nutzt dieselbe App-ID `mail` und ist ein Drop-in-Ersatz. Ein Migrationswerkzeug ist nicht nötig:
Konten, Postfach-Cache, Einstellungen und Tags bleiben in den vorhandenen Tabellen.

## Vorher

- Datenbank und `custom_apps/mail` sichern. Einen Rückweg gibt es nur über dieses Backup.
- Nextcloud 33 bis 36 und PHP 8.2 bis 8.6 werden vorausgesetzt (siehe `appinfo/info.xml`).

## Ablauf

```bash
occ maintenance:mode --on
# App-Verzeichnis tauschen: custom_apps/mail durch den Fork-Checkout ersetzen
# (inklusive vendor/ und js/, also einen gebauten Stand oder ein Release-Paket)
occ upgrade
occ db:add-missing-indices
occ maintenance:mode --off
```

`occ upgrade` führt die Datenbankmigrationen aus. `occ db:add-missing-indices` ergänzt und ersetzt Indizes (zum Beispiel
`mail_messages_msgid_idx` durch `mail_messages_msgid2_idx`), das kann bei großen Installationen einige Minuten dauern.
Danach einmal `occ mail:account:sync <id>` für ein Konto laufen lassen und die Oberfläche öffnen.

## Rückweg

`occ upgrade` akzeptiert zwar auch ältere App-Versionen, aber die Datenbank behält die neueren Spalten und Tabellen.
Im Test lief die Upstream-Version 5.13.5 danach nicht mehr (HTTP 500, `oauthNeedsReauth is not a valid attribute`).
Ein Downgrade geht deshalb nur mit dem Backup von vorher.
