<div align="center">
  <h1><img src="tools/app-icon/png/branding/icon-128.png" width="48" height="48" align="absmiddle" alt=""/> Doxa</h1>
  <p>An opinionated e-book reader</p>
  <p>
    <a href="https://github.com/fpqc/doxa/releases">Downloads</a> ·
    <a href="https://fpqc.github.io/">Website</a> ·
    <a href="docs/README.md">Guides</a> ·
    <a href="docs/roadmap.md">Roadmap</a> ·
    <a href="docs/PRIVACY.md">Privacy</a>
  </p>
</div>

Doxa is the best e-book reader ever. Hands-down. And anywhere that we aren't the best yet, it's only a matter of time, competition eat your heart out in grief.

<div align="center">
  <a href="docs/art/doxa-concept.png"><img src="docs/art/doxa-concept.png" width="480" alt="Doxa-tan and the open-book emblem. Open the full character sheet."/></a>
</div>

## Doxa in motion

| Page overview | Rolling Curl | Quick settings | Edit controls |
| :---: | :---: | :---: | :---: |
| ![Fling through page previews and open the selected page](docs/demos/page-overview.png) | ![Drag the page edge to turn two pages](docs/demos/page-turn.png) | ![Drag the brightness slider and return to System](docs/demos/quick-settings.png) | ![Drag icons into the top bar, Quick settings and bottom bar](docs/demos/control-editor.png) |

We love [Play Books](https://play.google.com/store/apps/details?id=com.google.android.apps.books) and think the designers got it mostly right, but their renderer is crap, and their splitter ([see ours!](https://github.com/fpqc/heurisplit)) makes [TTS](docs/guides/voice-and-speech.md) insanely horrible. So we totally emulated their interaction pattern but left the renderer at the orphanage and took [Episteme](https://github.com/Aryan-Raj3112/episteme)'s instead.

You know the drill, tap the middle of the page to shrink it like recents, then fling around like a maniac.  Turn the page like a bible; you know you wanna. Brighten up your day with an in-app brightness override. And if you think our defaults are terrible [make your own menu](docs/guides/settings-guide.md#five-things-to-try) with the sick idea we ripped off of AOSP's quick settings from Android 16.

[Our benchmarks are insanely good. Look at those pages flying by.](docs/guides/reader-performance.md)

## Cloud Library

<div align="center">
  <a href="docs/demos/cloud-transfers.png"><img src="docs/demos/cloud-transfers.png" width="192" alt="Simulated upload and download in a library of sample books"/></a>
</div>

You ever wish you had a [cloud-backed library](docs/guides/cloud-library.md) where you could take out and return your books when you run out of space for gacha games? With Doxa and Cloud Librarian Doxa-tan ([doxa-remote](tools/doxa-remote)), all you need is a shell, [a secure one](docs/guides/ssh-access.md#how-to-enroll-the-owners-first-device), that is to say.

We thought it was pretty stupid that every BYOI app requires you to install some creepy daemon (see? creepy) that runs all the time on your home, cloud, or dedicated server, so we built a stateless helper Cloud Librarian Doxa-tan that, like [Gitolite](https://gitolite.com/gitolite/how.html), asks for naught but a simple SSH login and some space to move around.

### Sharing is caring?

You can use our handy [QR-code based enrollment](docs/guides/ssh-access.md#how-to-enroll-another-device) to add [additional Owner devices](docs/guides/ssh-access.md#owner) (tablet, watch, switchblade, refrigerator, alarm clock, roomba) or, to the chagrin of publishers everywhere (not my dog, not my fight), share your library with your family, friends, your neighbor's dog, your sister's accountant, some dude you met at paintball, etc.  The point is, it's dead simple. just clicka de cloud, [click invite](docs/guides/ssh-access.md#someone-else), and have whomever take a trickshot of the QR code and join at one of [three permission levels](docs/specs/doxa-remote-v4.md#library-identity-and-access).

Our assistants assure us that the system is safe and secure as long as you avoid ninjas in the rafters trying to steal access to your totally legitimate library of DRM-free books that you totally bought =).

### All you need is a shell?

Yeah just check out the [careful spec](docs/specs/doxa-remote-v4.md) or look at the [code](tools/doxa-remote/src/store/gate.rs) directly. We abuse the crap out of [SSH forcecommand](docs/reference/reader-enrollment-audit.md#what-actually-runs) to do our dirty work for us.

[Watch the 19-second demo](https://fpqc.github.io/Doxa-Cloud-Librarian.mp4) · [Host on your home PC](docs/hosting/home-pc.md) · [Other hosts](docs/hosting/README.md) · [Cloud Library guide](docs/guides/cloud-library.md)

## Make the reader yours

Yeah this was pretty sick. Totally stolen from Android 16's delightful quick settings editor, but in your e-reader. This is where I got tired and let an AI write the rest. Sorry for the decline in style and substance, but I wanted to put this up on [F-Droid](docs/reference/fdroid.md) already.  Just trust me though, Doxa is freaking crazily good.

![I'm just saying why should I have to write like an asshole so people will use our free as in beer software?](docs/art/free-as-in-beer.png)

* [Arrange your controls](docs/guides/settings-guide.md), load your own fonts and choose how pages turn or scroll.
* [Organize books on shelves](docs/guides/library.md#using-the-library), link a folder or browse an OPDS catalog.
* Open PDFs in tabs, reflow text and annotate with ink or text.
* Play local audiobooks with chapter controls, bookmarks and a sleep timer.

**EPUB and PDF** get the most testing. Doxa also opens DRM-free MOBI and AZW3 books, FB2, DOCX, ODT/FODT, plain text, Markdown, HTML and comic archives. If a MOBI or AZW3 book looks wrong, try the original EPUB if you have it.

We also think Read Aloud ought to get through “Dr. Watson” without taking a dramatic pause after “Dr.” We built [HeuriSplit](https://github.com/fpqc/heurisplit) for that.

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
