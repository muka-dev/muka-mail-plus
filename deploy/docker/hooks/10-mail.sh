#!/bin/sh
# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
# Läuft bei jedem Start des app-Containers nach Installation/Upgrade von Nextcloud.
# Der cron-Container startet ohne Entrypoint und führt diesen Hook nicht aus.
set -eu
occ="php /var/www/html/occ"
src=/usr/src/nextcloud/custom_apps/mail
dst=/var/www/html/custom_apps/mail

rm -rf "$dst"
cp -a "$src" "$dst"
chown -R www-data:www-data "$dst"

for app in activity circles comments contactsinteraction dashboard federation \
    files_downloadlimit files_pdfviewer files_reminders files_sharing files_trashbin \
    files_versions firstrunwizard nextcloud_announcements photos privacy recommendations \
    related_resources sharebymail support survey_client text user_status weather_status \
    workflowengine updatenotification app_api files_lock webhook_listeners office; do
    $occ app:disable "$app" >/dev/null 2>&1 || true
done

$occ app:enable mail || echo "WARNUNG: Mail-App konnte nicht aktiviert werden"
$occ upgrade
$occ app:install twofactor_totp >/dev/null 2>&1 || true
$occ app:enable twofactor_totp >/dev/null 2>&1 || true

$occ config:system:set skeletondirectory --value="" >/dev/null
$occ config:system:set default_phone_region --value="${NC_PHONE_REGION:-DE}" >/dev/null
$occ config:system:set maintenance_window_start --type=integer --value=2 >/dev/null
$occ config:system:set check_for_working_wellknown_setup --type=boolean --value=false >/dev/null
$occ background:cron >/dev/null
