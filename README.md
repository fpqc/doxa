<div align="center">
  <h1><img src="tools/app-icon/png/branding/icon-128.png" width="48" height="48" align="absmiddle" alt=""/> Doxa</h1>
  <p>An opinionated reader.</p>
</div>

[Doxa website](https://fpqc.github.io/) · [Reader guides](docs/README.md) · [Cloud Library](docs/cloud-library.md) · [Roadmap to 1.0 and 1.1](docs/roadmap.md) · [Privacy policy](docs/PRIVACY.md)

## Doxa? What's that?

Doxa is a configurable ebook reader for **Android 15 and up**. Read offline, listen with Read Aloud, or keep your books on your own server. Cloud Library works over SSH without a Doxa account or a Doxa daemon.

Plato had a much higher opinion of **epistēmē** (knowledge) than of **doxa** (what ordinary people think). Frankly, we have a pretty low opinion of Plato. So we called our reader Doxa.

<div align="center">
  <img src="docs/doxa-concept.png" alt="Doxa concept sheet with the open-book delta emblem and Doxa-tan reading in a library."/>
</div>

## A fork? How bold.

We liked the reader we found under all the clutter in [Episteme Reader](https://github.com/Aryan-Raj3112/episteme). We wanted to put the controls we actually use within thumb’s reach and get everything else out of the way.

In Doxa you can [arrange the reader controls](docs/settings-guide.md), skim a chapter in page overview without losing your place, and switch between reading and listening. We also built [Cloud Library](#cloud-library) so you can share a collection without sharing a reading history.

One of our stronger opinions is that the narrator ought to get through “Dr. Watson” without taking a dramatic pause after “Dr.” We built [HeuriSplit](https://github.com/fpqc/heurisplit) to catch awkward sentence breaks like that before the text reaches your speech engine.

## Doxa in motion

| Page overview | Rolling Curl | Quick settings | Edit controls | Cloud transfers |
| :---: | :---: | :---: | :---: | :---: |
| ![Fling through page previews and open the selected page](docs/demos/page-overview.png) | ![Drag the page edge to turn two pages](docs/demos/page-turn.png) | ![Drag the brightness slider and return to System](docs/demos/quick-settings.png) | ![Drag icons into the top bar, Quick settings and bottom bar](docs/demos/control-editor.png) | ![Simulated upload and download in a library of sample books](docs/demos/cloud-transfers.png) |

Recorded on a Pixel 8 Pro. Two quick flicks take us from page 3,346 to 3,370 of *The Long River*, a million-word test book. Tap the middle of a page to try it. The last clip uses Doxa’s transfer demo mode.

[How fast is Doxa?](docs/reader-performance.md) See what we measured on a Pixel 8 Pro when opening books, turning pages and skimming a 1,586-page EPUB.

## Cloud Library

**Cloud Librarian** checks uploads and keeps your catalog up to date. Doxa starts it over SSH on your Linux machine when needed. Upload a book once and download the original file on demand.

[Watch how Cloud Librarian works (19 seconds)](https://fpqc.github.io/Doxa-Cloud-Librarian.mp4) · [Host on your home PC](docs/hosting/home-pc.md) · [Choose another host](docs/hosting/README.md)

[Set up your first phone](docs/ssh-access.md#how-to-enroll-the-owners-first-device), then [link another device](docs/ssh-access.md#how-to-enroll-another-device) by QR code to pick up where you left off. [Invite another reader](docs/ssh-access.md#someone-else) to share your books while keeping separate bookmarks, notes and reading positions.

QR invitations use a [marked section of the account’s SSH key file](docs/ssh-server.md#enable-qr-invitations-on-the-server). Everyday reading uses a restricted key. Only [give a device an Owner key](docs/ssh-management.md#add-an-owner-key) if you trust it with full access to the server account.

If your host only allows file transfers, [personal SFTP](docs/ssh-access.md#use-personal-sftp-instead) is the fallback. Use one writing device at a time. QR invitations require Cloud Librarian.

If you used an older test library, start with a separate folder for schema 4.

## Reader features

* **Read** EPUB, PDF, MOBI/AZW3, FB2, DOCX, ODT/FODT, plain text, Markdown, HTML and comic archives. Turn pages, scroll continuously or use auto-scroll.
* **Set up the page** with your own fonts, colors, spacing and margins. [Choose the controls](docs/settings-guide.md) that belong on your toolbars and in Quick settings.
* **Work with PDFs** in multiple tabs, reflow text, highlight passages and add ink or text annotations.
* **Listen** with [Read Aloud](docs/voice-and-speech.md) or play local audiobooks with chapter controls, bookmarks and a sleep timer.
* **Organize your library** with [shelves and linked folders](docs/library-compact-rows.md#using-the-library). Browse OPDS catalogs to find more books.

## Installing Doxa on Android

[GitHub Releases](https://github.com/fpqc/doxa/releases) lists published APKs. Check the release notes before installing. The features shown here reflect the current development branch and may be newer than the latest download.

**Doxa Libre** (`doxa-libre`) is the current Android edition, built for F-Droid. It includes Cloud Librarian and the personal SFTP fallback. It requires Android 15 or newer and uses the package `io.github.fpqc.doxa.libre`.

**Doxa OSS** (`doxa-oss`) is **not available yet**. It will include everything in Libre plus Google Drive support.

To update in place, use the same Android package and signing key. Back up your books and reading data before uninstalling. Android removes the app’s private data on uninstall.

<details>
<summary>Verify an APK signed by fpqc</summary>

The SHA-256 fingerprint of the signing certificate for these APKs is

```text
93824c7ae883f7ddbf5ad059da4399fb5888db9de382d237431cfe29bb33857d
```

This identifies the signing certificate. Each APK has its own file checksum.

</details>

## Building from source

[Build Doxa for Android](docs/BUILDING.md) covers the renderer checkout, SDK and Rust setup, tests, and signing an optimized Libre APK.

[Contributing](.github/CONTRIBUTING.md) · [Dependency versions](gradle/libs.versions.toml) · [Native libraries](docs/native-dependency-audit.md) · [Compose Content](docs/compose-content.md)

## Credits

Thanks to [Aryan Raj](https://github.com/Aryan-Raj3112) for creating Episteme Reader, [CCerrer](https://github.com/CCerrer) for testing, and the upstream translators [ottozumkeller](https://github.com/ottozumkeller) (German), [TURBOKANTR](https://github.com/TURBOKANTR) (Turkish), [eyadalkordy24](https://github.com/eyadalkordy24) (Arabic), [berebara](https://github.com/berebara) (Russian) and [mh4ckt3mh4ckt1c4s](https://github.com/mh4ckt3mh4ckt1c4s) (French).

## License

Licensed under the GNU Affero General Public License v3.0 only (AGPL-3.0-only). See the [LICENSE](docs/licensing/LICENSE) file.

### Doxa-specific contributions

To the extent that I (fpqc) hold any copyright or related rights in my original contributions to Doxa, I dedicate those contributions to the public domain under [CC0 1.0 Universal](docs/licensing/LICENSE-CC0).

No attribution, acknowledgment, or permission is requested.

That said, if you find anything here worth stealing, I’d be chuffed to hear about it. Let me know if you feel like it.

This dedication does not affect the rights of upstream authors or third parties. Doxa as a combined work remains licensed under AGPL-3.0-only.

We require the same CC0 dedication for new contributors’ original work. See the [contribution terms](.github/CONTRIBUTING.md#contribution-terms) before submitting a patch or pull request. There’s no separate CLA to sign.
