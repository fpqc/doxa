# Doxa documentation

## Using Doxa on Android

| I want to… | Start here |
| --- | --- |
| Find a book, organize a shelf or copy a style | [Home and Library](library-compact-rows.md#using-the-library) |
| Adjust type, margins or colors, or move a reader control | [Settings and reader controls](settings-guide.md) |
| Browse pages without moving the narrator | [Read Aloud and Sync](voice-and-speech.md#browsing-while-listening) |
| Keep books on my own server or remove a download safely | [Cloud Library](cloud-library.md) |
| Set up my server login or add another phone | [SSH keys and device enrollment](ssh-access.md) |
| See where my books, voice requests and credentials go | [Privacy and backups](../PRIVACY.md) |

A local import works offline. A linked folder can keep reading data beside your files. Cloud Library connects Doxa to a dedicated SSH folder. An OPDS catalog is a separate place to find and download books.

## Building and checking Doxa

- [Android builds and signing](../README.md#building-from-source) · [Shared WSL build guide](../BUILDING-WSL.md) · [Contributing](../CONTRIBUTING.md)
- [Reader host and validation record](epub-reader-refactor.md) · [Compose Content integration](compose-content.md) · [In-book search specification](in-book-search.md)
- [Pixel measurements](../benchmarks.md) · [Performance investigations](performance-wins.md) · [Native dependencies](native-dependency-audit.md) · [Android minimum SDK audit](android-min-sdk-audit.md)
- [Cloud Library v3 contract](specs/doxa-remote.md) · [Catalog measurements and adopted layout](specs/doxa-remote-flat-k5.md#adopted-k5-implementation) · [Helper build](../tools/doxa-remote/README.md) · [Recovery tests](../tools/doxa-remote/STAGE-4.md)

## Release plans

[Road to 1.0 and 1.1](roadmap.md) tracks release scope. [Cloud Library v4](specs/doxa-remote-v4.md) describes the proposed protocol and its open decisions. A roadmap item does not imply support in the current app.

## Design history

These records preserve experiments and earlier designs. Follow the guides above for the current controls and storage format.

- [Library mockups and implementation stages](library-compact-rows.md#implementation-stages) · [Settings proposals](settings-unification.md) · [Quick settings design](quick-settings/README.md) · [Pixel editor study](quick-settings/Pixel-editor-study.md)
- [Retired v1/v2 formats, provider trials and transfer measurements](library-synchronization.md) · [Doxa Server proposal](doxa-server.md)
