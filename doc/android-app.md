<!--
  - SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
  - SPDX-License-Identifier: AGPL-3.0-or-later
-->
# Android app: system design

## Requirements

- Sign in once with a Nextcloud user, then see every account set up in Nextcloud Mail.
- IMAP and SMTP passwords stay on the server. The app never asks for or receives them.
- Mail that was loaded before stays readable without a network.
- Scope: accounts, folders, unified inbox, reading, marking as read, composing, drafts, attachments.
- Not included yet: search.

## Overview

```
 Android app                                     Nextcloud
+------------------------------+               +--------------------------+
| :app   Compose UI, ViewModel |               | Login Flow v2            |
|        Keystore-backed store |               |                          |
|              |               |  HTTPS, JSON  | Mail app                 |
| :core  MailRepository        | ------------> |  /apps/mail/api/...      | --> IMAP
|        MailApi, LoginFlow    | app password  |  accounts, passwords, DB |
+------------------------------+               +--------------------------+
```

- `:core` is plain Kotlin without Android classes, so its tests run on any JVM in seconds.
- `:app` holds only UI, state and secure storage.

## Sign-in

1. `POST /index.php/login/v2` returns a login URL, a poll endpoint and a token.
2. The browser opens the login URL. Two-factor and SSO work because Nextcloud renders the page.
3. The app polls the endpoint (404 means "not yet") and receives server, login name and app password.
4. The app password is encrypted with an Android Keystore key and excluded from backups.
5. Signing out revokes it with `DELETE /ocs/v2.php/core/apppassword`.

Only HTTPS servers are accepted. A server behind a TLS proxy may report `http://` URLs for itself;
the app upgrades those to HTTPS.

## API mapping

All calls use basic auth with the app password and the `OCS-APIRequest: true` header, which replaces
the CSRF token. No cookies are stored.

| Purpose | Request (below `/index.php/apps/mail`) |
|---|---|
| Accounts | `GET /api/accounts` |
| Folders | `GET /api/mailboxes?accountId=` |
| Message list | `GET /api/messages?mailboxId=&limit=&cursor=&view=singleton` |
| Refresh from IMAP, get changes | `POST /api/mailboxes/{id}/sync` with `init: true`, known `ids`, `changedSince` |
| Message body | `GET /api/messages/{id}/body` |
| Mark as read or unread | `PUT /api/messages/{id}/flags` |
| Move to trash, or delete for good from there | `DELETE /api/messages/{id}` |
| Download attachment | `GET /api/messages/{id}/attachment/{attachmentId}` |
| Save attachment in Nextcloud | `POST /api/messages/{id}/attachment/{attachmentId}` with `targetPath` |
| Upload attachment | `POST /api/attachments` (multipart field `attachment`) |
| Save draft | `POST /api/drafts`, later `PUT /api/drafts/{id}` |
| Move draft to the Drafts folder | `POST /api/drafts/move/{id}` |
| Suggest recipients | `GET /api/autoComplete?term=` |
| Send | `POST /api/outbox/from-draft/{id}`, then `POST /api/outbox/{id}` |

Folders and files come from WebDAV: `PROPFIND /remote.php/dav/files/{user}/`, one folder at a time. The
server itself copies files between mail and Nextcloud, so they do not pass through the phone.

These are the web client's internal routes, not a stable public API. The parser ignores unknown
fields, and a change in these routes needs a matching change in `:core`.

## Errors

- 401: the app password was revoked, so the app returns to sign-in.
- One failing account must not hide the others: errors are kept per account.
- A failing refresh still shows the messages the server has already cached.

## Offline reading

- `MailCache` (`:core`) is the only access to stored mail, `RoomMailCache` (`:app`) keeps it in a Room database.
- The app shows the cache first, then asks the server only for new, changed and removed messages.
- Limits: 200 messages per folder, 500,000 characters per message, 20 million characters for all message
  bodies. The least recently read bodies go first.
- On unmetered networks a refresh also loads the 20 newest messages of each inbox. Each one is requested
  once, even if it turns out too large or is dropped for space.
- Each folder holds an unbroken run of its newest messages, so a cached page never hides a gap.
- Rows hold JSON. A new schema version starts empty, because everything can be loaded again.
- Reading offline does not mark a message as read. That happens when it is opened with a network.
- The database lies in the private app storage, is not part of backups and is emptied on sign-out.

## Message rendering

The server sanitizes the HTML. The app still renders it in a WebView without JavaScript, file access
or network access, so remote images cannot track the reader.

## Invitations

- The mail already carries the calendar file, so showing an invitation needs no further request and works offline.
- Times appear in the time zone of the phone. A zone name the phone does not know is shown next to the time as written.
- The last edited event of the file is shown, because a mail can carry a whole series with exceptions.
- Accept, maybe and decline write the event into the user's Nextcloud calendar through CalDAV. Nextcloud
  then sends the reply to the organizer, so the app never writes that mail itself.
- Answers appear only when the invitation names one of the user's calendar addresses. Opening such a mail asks
  for these addresses, the calendars and the event with this id, nothing else.
- Left out: a comment with the answer, choosing the calendar, forwarded invitations.

## New mail notifications

- A background job asks every inbox for changes, at most every 15 minutes (the shortest interval
  Android allows) and only with a network connection.
- It sends the ids it knows and the time of the last check, so the answer holds only new messages.
- The phone talks to Nextcloud only. No push relay or Google service learns about new mail.
- The lock screen shows "New mail" without sender and subject.
- Turning the notifications off in the Android settings also stops the requests.
- A revoked app password stops the job, so it cannot trigger the server's brute force protection.

Faster delivery is possible with web push in the Notifications app of Nextcloud 34 and a UnifiedPush
distributor on the phone. It needs an opt-in in the Mail app that creates a notification per new
message. The server itself only finds new mail when its own background job syncs, so web push alone
does not make delivery instant.

## Sending

A message is saved as a server draft, moved to the outbox and then sent. All steps use the same id, so
a retry after a lost answer cannot send it twice: the server answers 404 once the draft is gone, and the
app asks the user to check first. Once in the outbox, the server retries delivery by itself.

Text is edited as plain text. The quoted original stays HTML and can only be kept or removed as a whole.
Recipients are suggested from the Nextcloud contacts and earlier correspondents. The app sends what is
typed to Nextcloud only, from the second character on, and needs no access to the phone's contacts.

A file from Nextcloud is attached by its path. The server skips files it cannot read without an error, so
the app compares the saved draft with what was picked and does not send if one is missing.

Not supported: rich text, aliases, S/MIME, sensitivity labels, scheduled sending.

## Zugkraft

Zugkraft is the CRM of the app's owner. Connecting it is optional and separate from the Nextcloud sign-in.

- The app signs in once and stores only a token, encrypted with its own Keystore key. The token opens
  nothing in Zugkraft except the calls below.
- Opening a mail sends the sender's address, nothing else, and shows customer, prospect or open inquiry.
- "Add as inquiry" sends sender, subject and preview after the user has seen and edited them. The full
  mail and its attachments stay in Nextcloud.
- Reading mail never depends on Zugkraft: a failed lookup only hides the hint.

## Interface

- The inbox opens with one sentence: how much is unread and who wrote last. The phone builds it from
  the message list. No AI service is involved and no mail content leaves the device.
- Colour means new: unread mail shows its account colour, read mail is grey. The account name is also
  written out, so colour is never the only hint.
- Accounts are chips at the top, all other folders are in a sheet opened from the bar at the bottom.
- Swipe right toggles read, swipe left deletes. The delete request waits five seconds so it can be
  undone; if the app is closed before that, the message stays. Screen readers get both as actions.
- HTML mail stays on a white page because senders design for it. Plain text follows the dark theme.

## Trade-offs

| Decision | Gain | Cost |
|---|---|---|
| Mail API instead of IMAP on the phone | No mail passwords on the device, one sync state | Needs the server, internal API |
| OkHttp and kotlinx.serialization, no Retrofit | Smaller APK, six calls only | Request code written by hand |
| Room cache stores JSON rows | New API fields need no migration | No SQL queries on message content |
| Unified inbox merged in the app | No server change | One request per account |

## Revisit later

- Web push through UnifiedPush, see above.
- A server-side unified inbox endpoint for users with many accounts.
