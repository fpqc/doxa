<div align="center">
  <h1><img src="tools/app-icon/png/branding/icon-128.png" width="48" height="48" align="absmiddle" alt=""/> Doxa</h1>
  <p>An opinionated reader.</p>
  <p>
    <a href="https://github.com/fpqc/doxa/releases">Downloads</a> ·
    <a href="https://fpqc.github.io/">Website</a> ·
    <a href="docs/README.md">Guides</a> ·
    <a href="docs/roadmap.md">Roadmap</a> ·
    <a href="docs/PRIVACY.md">Privacy</a>
  </p>
</div>

Doxa is an open-source reader for **Android 15 and up**. Read ebooks, PDFs and comics offline, listen to audiobooks, or let [Read Aloud](docs/guides/voice-and-speech.md) narrate a book. Keep your library on your phone or host it on your own server. Doxa has no accounts or hosted service.

<div align="center">
  <a href="docs/art/doxa-concept.png"><img src="docs/art/doxa-concept.png" width="480" alt="Doxa-tan and the open-book emblem. Open the full character sheet."/></a>
</div>

## Doxa in motion

| Page overview | Rolling Curl | Quick settings | Edit controls | Cloud transfers |
| :---: | :---: | :---: | :---: | :---: |
| ![Fling through page previews and open the selected page](docs/demos/page-overview.png) | ![Drag the page edge to turn two pages](docs/demos/page-turn.png) | ![Drag the brightness slider and return to System](docs/demos/quick-settings.png) | ![Drag icons into the top bar, Quick settings and bottom bar](docs/demos/control-editor.png) | ![Simulated upload and download in a library of sample books](docs/demos/cloud-transfers.png) |

Tap the middle of a page to open overview. In the first clip, two flicks take us from page 3,346 to 3,370 of *The Long River*, a million-word test book. The last clip uses transfer demo mode. [Pixel 8 Pro performance results](docs/guides/reader-performance.md)

## Make the reader yours

Put the controls you use within thumb’s reach. Drag the rest out of the way.

* [Arrange your controls](docs/guides/settings-guide.md), load your own fonts and choose how pages turn or scroll.
* [Organize books on shelves](docs/guides/library.md#using-the-library), link a folder or browse an OPDS catalog.
* Open PDFs in tabs, reflow text and annotate with ink or text.
* Play local audiobooks with chapter controls, bookmarks and a sleep timer.

**EPUB and PDF** get the most testing. Doxa also opens DRM-free MOBI and AZW3 books, FB2, DOCX, ODT/FODT, plain text, Markdown, HTML and comic archives. If a MOBI or AZW3 book looks wrong, try the original EPUB if you have it.

We also think Read Aloud ought to get through “Dr. Watson” without taking a dramatic pause after “Dr.” We built [HeuriSplit](https://github.com/fpqc/heurisplit) for that.

## Cloud Library

Upload a book once and download the original file on demand. **Cloud Librarian** runs over SSH on your Linux machine when needed. It verifies uploads and keeps the catalog up to date.

[Set up your first phone](docs/guides/ssh-access.md), then scan a QR code to [link another device](docs/guides/ssh-access.md#how-to-enroll-another-device) or [invite another reader](docs/guides/ssh-access.md#someone-else). Share the books and keep separate notes, bookmarks and reading positions.

[Watch the 19-second demo](https://fpqc.github.io/Doxa-Cloud-Librarian.mp4) · [Host on your home PC](docs/hosting/home-pc.md) · [Other hosts](docs/hosting/README.md) · [Cloud Library guide](docs/guides/cloud-library.md)

## Installing Doxa on Android

Download the **Libre** APK from [GitHub Releases](https://github.com/fpqc/doxa/releases). Libre is the edition we’re preparing for F-Droid. It includes Cloud Librarian and a [personal SFTP fallback](docs/guides/ssh-access.md#use-personal-sftp-instead) for file-only servers.

**Doxa OSS** (`doxa-oss`) is not available yet. It will be Libre plus Google Drive support.

To update Libre, install the newer APK over your existing copy. Uninstalling first can erase your reading data.

[Verify a download](docs/BUILDING.md#verify-a-project-download) · [Build Doxa from source](docs/BUILDING.md) · [Contribute](.github/CONTRIBUTING.md)

## Why Doxa?

Doxa began as a fork of [Episteme Reader](https://github.com/Aryan-Raj3112/episteme).

Plato loved to talk up what the ancient Greeks called **Epistēmē**, justified true belief, that is to say knowledge, while doing down what the ancients called **Doxa**, conventional wisdom and popular belief, in other words, the opinions of the ordinary people.  Frankly though, we think Plato was useless and don't care about his terrible ideas, whence came the name of our humble software. Current builds require Android 15 (API 35) or later.

---

[Credits and notices](docs/licensing/README.md) · [AGPL-3.0-only for Doxa as a whole](docs/licensing/LICENSE) · [CC0 for original Doxa contributions](docs/licensing/credits.md#doxa-specific-contributions)
