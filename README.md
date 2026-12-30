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

Doxa is an ebook reader for **Android 15 and up**. Read offline, listen aloud, or keep your library on your own server. No Doxa account required.

<div align="center">
  <a href="docs/art/doxa-concept.png"><img src="docs/art/doxa-concept.png" width="480" alt="Doxa-tan and the open-book emblem. Open the full character sheet."/></a>
</div>

## Doxa in motion

| Page overview | Rolling Curl | Quick settings | Edit controls | Cloud transfers |
| :---: | :---: | :---: | :---: | :---: |
| ![Fling through page previews and open the selected page](docs/demos/page-overview.png) | ![Drag the page edge to turn two pages](docs/demos/page-turn.png) | ![Drag the brightness slider and return to System](docs/demos/quick-settings.png) | ![Drag icons into the top bar, Quick settings and bottom bar](docs/demos/control-editor.png) | ![Simulated upload and download in a library of sample books](docs/demos/cloud-transfers.png) |

Tap the middle of a page to open overview. In the first clip, two flicks take us from page 3,346 to 3,370 of *The Long River*, a million-word test book. The last clip uses transfer demo mode. [Pixel 8 Pro performance results](docs/guides/reader-performance.md)

## A fork? How bold.

We liked the reader we found under all the clutter in [Episteme Reader](https://github.com/Aryan-Raj3112/episteme). We wanted the controls we actually use within thumb’s reach and everything else out of the way.

* [Arrange your controls](docs/guides/settings-guide.md), load your own fonts and choose how pages turn or scroll.
* [Organize books on shelves](docs/guides/library.md#using-the-library), link a folder or browse an OPDS catalog.
* Open PDFs in tabs, reflow text and annotate with ink or text.
* Play local audiobooks with chapter controls, bookmarks and a sleep timer.

**Formats** include EPUB, PDF, MOBI/AZW3, FB2, DOCX, ODT/FODT, plain text, Markdown, HTML and comic archives.

We also think [Read Aloud](docs/guides/voice-and-speech.md) ought to get through “Dr. Watson” without taking a dramatic pause after “Dr.” We built [HeuriSplit](https://github.com/fpqc/heurisplit) for that.

## Cloud Library

Upload a book once and download the original file on demand. **Cloud Librarian** runs over SSH on your Linux machine when needed. It verifies uploads and keeps the catalog up to date.

[Set up your first phone](docs/guides/ssh-access.md), then scan a QR code to [link another device](docs/guides/ssh-access.md#how-to-enroll-another-device) or [invite another reader](docs/guides/ssh-access.md#someone-else). Share the books and keep separate notes, bookmarks and reading positions.

[Watch the 19-second demo](https://fpqc.github.io/Doxa-Cloud-Librarian.mp4) · [Host on your home PC](docs/hosting/home-pc.md) · [Other hosts](docs/hosting/README.md) · [Cloud Library guide](docs/guides/cloud-library.md)

## Installing Doxa on Android

**Doxa Libre** (`doxa-libre`) is the current edition, built for F-Droid. It includes Cloud Librarian and a [personal SFTP fallback](docs/guides/ssh-access.md#use-personal-sftp-instead) for file-only servers.

**Doxa OSS** (`doxa-oss`) is not available yet. It will be Libre plus Google Drive support.

Check [GitHub Releases](https://github.com/fpqc/doxa/releases) for published APKs. The demos show the development branch, which may be ahead of the latest download. To update in place, use the same package and signing key. Back up your books and reading data before uninstalling.

[Verify a download](docs/BUILDING.md#verify-a-project-download) · [Build Doxa from source](docs/BUILDING.md) · [Contribute](.github/CONTRIBUTING.md)

## Why Doxa?

Plato had a much higher opinion of **epistēmē** (knowledge) than of **doxa** (what ordinary people think). Frankly, we have a pretty low opinion of Plato. So we called our reader Doxa.

---

[Credits](docs/licensing/credits.md) · [AGPL-3.0-only for Doxa as a whole](docs/licensing/LICENSE) · [CC0 for original Doxa contributions](docs/licensing/credits.md#doxa-specific-contributions)
