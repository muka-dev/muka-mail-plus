<!--
  - SPDX-FileCopyrightText: 2016-2024 Nextcloud GmbH and Nextcloud contributors
  - SPDX-FileCopyrightText: 2013-2016 ownCloud, Inc.
  - SPDX-License-Identifier: AGPL-3.0-only
-->
# muka Mail Plus

**Faster, extended, AI-supported drop-in replacement for Nextcloud Mail.** Open source (AGPL-3.0), unofficial fork.

![](screenshots/mail.png)

muka Mail Plus is a community-driven fork of [Nextcloud Mail](https://github.com/nextcloud/mail) that tracks upstream `main` and adds reviewed changes that upstream has not merged yet. The focus is performance in large installations (many accounts, hundreds of folders, 100k+ messages). It is the first app of the muka family of Nextcloud apps; more will follow.

> **Not affiliated with Nextcloud GmbH.** "Nextcloud" is a trademark of its owner and is used here only to describe what the app works with. The fork carries no warranty and no support promise.

Project page: [m-ko.de/muka-mail-plus](https://m-ko.de/muka-mail-plus/) · [List of merged changes](https://m-ko.de/muka-mail-plus/aenderungen/)

## What it adds

All open upstream pull requests were reviewed; the useful ones are merged here, one merge commit each (`Merge upstream PR #N`), so every change can be traced to its source:

* **Performance and database:** chunked flag changes in large folders, fewer deadlocks when writing previews, correct search pagination beyond 1,000 hits, shorter favicon timeouts, less prefetch work.
* **Stability and folder handling** for accounts with very many folders.
* **HTML, attachments and security** fixes.
* **Usability** improvements.

Planned: incremental threading, token-based sync, and account groups for large setups ([issues](https://github.com/muka-dev/muka-mail-plus/issues)). There are no speed measurements yet, so no performance numbers are promised.

## AI features

Inherited from Nextcloud Mail and opt-in: priority inbox (a classifier trained on-premises on the user's own data), thread summaries and follow-up detection through the configured Nextcloud text processing backend. Nothing leaves the server unless the admin configures an external backend.

## Drop-in installation

The app ID stays `mail` and the namespace stays `OCA\Mail`. The fork reads and writes the same database tables and settings as Nextcloud Mail, so accounts, mailboxes and settings carry over. That also means **the fork and the original cannot be installed side by side**, and going back later depends on the schema versions.

The current version is an alpha for Nextcloud 33 to 36 (PHP 8.2 to 8.6). There are no release tarballs yet; install from source:

1. **Back up** the database and the `apps/mail` directory.
2. Disable the original: `occ app:disable mail`
3. Replace `apps/mail` with a checkout of this repository and build it (needs Node.js and composer): `make dev-setup && npm run build`
4. Enable it and migrate: `occ app:enable mail && occ upgrade`

Try it on a test instance first.

## What it inherits from Nextcloud Mail

* **🚀 Integration with other Nextcloud apps!** Currently Contacts, Calendar, Files & Tasks – more to come.
* **📥 Multiple mail accounts!** Personal and company account? No problem, and a nice unified inbox. Connect any IMAP account.
* **🔒 Send & receive encrypted mails!** Using the great [Mailvelope](https://mailvelope.com) browser extension or the built-in support for S/MIME encryption and signatures.
* **📑 Message threads!** Now we have proper grouping of message threads.
* **🗄️ Mailbox management!** You can edit, delete, add submailboxes and more.
* **🙈 We’re not reinventing the wheel!** Based on the great [Horde](https://www.horde.org) libraries.
* **📬 Want to host your own mail server?** We don’t have to reimplement this as you could set up [Mail-in-a-Box](https://mailinabox.email), [Stalwart](https://stalw.art) or [Dovecot](https://www.dovecot.org)!

## Contributing

Bug reports, feature wishes and questions: [fork issue tracker](https://github.com/muka-dev/muka-mail-plus/issues). Fixes that apply to Nextcloud Mail in general are better proposed to [upstream](https://github.com/nextcloud/mail) first. See [AGENTS.md](AGENTS.md) and [.github/CONTRIBUTING.md](.github/CONTRIBUTING.md) for conventions.

## Ethical AI Rating

### Priority Inbox

**Rating:** 🟢

Positive:
* The software for training and inferencing of this model is open source.
* The model is created and trained on-premises based on the user's own data.
* The training data is accessible to the user, making it possible to check or correct for bias or optimise the performance and CO2 usage.

### Thread Summaries (opt-in)

**Rating:** 🟢/🟡/🟡/🔴

The rating depends on the installed text processing backend. See [the rating overview](https://docs.nextcloud.com/server/latest/admin_manual/ai/index.html) for details.

Learn more about the Nextcloud Ethical AI Rating [in our blog](https://nextcloud.com/blog/nextcloud-ethical-ai-rating/).

## Upstream maintainers

Nextcloud Mail is developed by [@ChristophWurst](https://github.com/ChristophWurst), [@GretaD](https://github.com/GretaD) and [@kesselb](https://github.com/kesselb) and many contributors. See [AUTHORS.md](AUTHORS.md).

## Development setup

Just clone this repo into your apps directory ([Nextcloud server](https://github.com/nextcloud/server#running-master-checkouts) installation needed). Additionally, [npm](https://www.npmjs.com/) to fetch [Node.js](https://nodejs.org/en/download/package-manager/) is needed for installing JavaScript dependencies
and [composer](https://getcomposer.org/download/) is needed for dependency management in PHP.

Once npm and Node.js are installed, PHP and JavaScript dependencies can be installed by running:
```bash
make dev-setup
```

## Documentation

* [Developer documentation](doc/developer.md)
* [Admin documentation of Nextcloud Mail](https://docs.nextcloud.com/server/stable/admin_manual/groupware/mail.html) and [user documentation](https://docs.nextcloud.com/server/stable/user_manual/en/groupware/mail.html) (apply as long as the fork is a drop-in)

## Credits

This project uses [CKEditor](https://ckeditor.com), which is licensed under the [GPLv2](https://www.gnu.org/licenses/old-licenses/gpl-2.0.html).
