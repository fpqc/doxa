# Doxa documentation

## Using Doxa on Android

| I want to… | Start here |
| --- | --- |
| Find a book, organize a shelf or copy a style | [Home and Library](library-compact-rows.md#using-the-library) |
| Adjust type, margins or colors, or move a reader control | [Settings and reader controls](settings-guide.md) |
| Browse pages without moving the narrator | [Read Aloud and Sync](voice-and-speech.md#browsing-while-listening) |
| Keep books on my own server or remove a download safely | [Cloud Library](cloud-library.md) |
| Connect a first phone or invite another device | [Enroll a device](ssh-access.md) |
| Use my Windows or Linux PC as the server | [How to host on your own PC at home](hosting/home-pc.md) |
| Set up a server and a first login | [Hosting guides](hosting/README.md) · [Server prerequisites](ssh-server.md) |
| Restore access, manage keys or revoke a lost device | [Access and recovery](ssh-management.md) |
| See where my books, voice requests and credentials go | [Privacy and backups](PRIVACY.md) |

A local import works offline. A linked folder can keep reading data beside your files. Cloud Library connects Doxa to a dedicated SSH folder. An OPDS catalog is a separate place to find and download books.

## Cloud Library reference

[Glossary](glossary.md) · [Owner enrollment trace](owner-enrollment-audit.md) · [Reader enrollment trace](reader-enrollment-audit.md)

## Building and checking Doxa

- [Android builds and signing](BUILDING.md) · [Shared WSL build guide](BUILDING-WSL.md) · [Contributing](../.github/CONTRIBUTING.md)
- [Reader host and validation record](epub-reader-refactor.md) · [Compose Content integration](compose-content.md) · [In-book search specification](in-book-search.md)
- [Pixel 8 Pro results](reader-performance.md) · [Reader experiment log](benchmarks.md) · [Performance investigations](performance-wins.md) · [Native dependencies](native-dependency-audit.md) · [Android minimum SDK audit](android-min-sdk-audit.md)
- [Cloud Library v3 contract](specs/doxa-remote.md) · [Catalog measurements and adopted layout](specs/doxa-remote-flat-k5.md#adopted-k5-implementation) · [Helper build](../tools/doxa-remote/README.md) · [Recovery tests](../tools/doxa-remote/STAGE-4.md)
- [Leviathan sample book and sources](examples/Leviathan/README.md) · [TurnLab experiments](../tools/turnlab/)

## Release plans

[Road to 1.0 and 1.1](roadmap.md) tracks release scope. [Cloud Library v4](specs/doxa-remote-v4.md) describes the proposed protocol and its open decisions. A roadmap item does not imply support in the current app.

## Design history

These records preserve experiments and earlier designs. Follow the guides above for the current controls and storage format.

- [Original README before the documentation cleanup](https://github.com/fpqc/doxa/blob/48ab9527d0b6804ad563eee92d11f2eb95a06531/README.md) · Historical build and migration notes
- [Library mockups and implementation stages](library-compact-rows.md#implementation-stages) · [Settings proposals](settings-unification.md) · [Quick settings design](quick-settings/README.md) · [Pixel editor study](quick-settings/Pixel-editor-study.md)
- [Retired v1/v2 formats, provider trials and transfer measurements](library-synchronization.md) · [Doxa Server proposal](doxa-server.md)

## Licenses and notices

[Credits and licensing](credits.md) · [Doxa license](licensing/LICENSE) · [CC0 dedication](licensing/LICENSE-CC0) · [Unicode license](licensing/LICENSE-UNICODE)

The [original Episteme contributor agreement](licensing/episteme-cla.md) is archived here for reference. For Doxa submissions, see the [contribution terms](../.github/CONTRIBUTING.md#contribution-terms).
