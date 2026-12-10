# SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
# SPDX-License-Identifier: AGPL-3.0-or-later
ARG NC_VERSION=34
FROM nextcloud:${NC_VERSION}-apache

LABEL org.opencontainers.image.title="muka Mail Store" \
      org.opencontainers.image.description="Nextcloud with the muka Mail Plus app" \
      org.opencontainers.image.source="https://github.com/muka-dev/muka-mail-plus" \
      org.opencontainers.image.licenses="AGPL-3.0-or-later"

COPY mail /usr/src/nextcloud/custom_apps/mail
COPY hooks/ /docker-entrypoint-hooks.d/before-starting/
