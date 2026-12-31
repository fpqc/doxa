# Doxa licenses and acknowledgments

Doxa is free software under the [GNU Affero General Public License, version 3 only](LICENSE). Doxa grew out of [Episteme Reader](https://github.com/Aryan-Raj3112/episteme). See the [project credits](credits.md) for contributors and the scope of the [CC0 dedication](LICENSE-CC0) for original Doxa contributions. Upstream code, fonts and other third-party work retain their own licenses.

## Find the source for your version

Choose the matching version on [Doxa’s releases page](https://github.com/fpqc/doxa/releases) and download its source archive. The [build guide](../BUILDING.md) describes how to build the app. For development builds, use the corresponding commit. This page follows the development branch.

## Components

| Component | Source and notices |
| --- | --- |
| Android reader | [Android and JVM libraries](jvm/README.md) · [Dependency versions](../../gradle/libs.versions.toml) |
| Compose Content | [Renderer source](https://github.com/fpqc/compose-content) · [Apache License 2.0](APACHE-2.0.txt) |
| HeuriSplit | [Sentence segmentation](../../modules/heurisplit) · [CC0](../../modules/heurisplit/LICENSE) |
| Reader fonts | [Lato, Lexend, Lora, Merriweather and Roboto Mono](FONTS.txt) under the SIL Open Font License 1.1 |
| Unicode data | [Unicode license](LICENSE-UNICODE) |
| Native libraries | [libmobi, PDFium, libarchive, Markdown and embedded font decoders](native/README.md) |
| Office documents | [Office bridge source](../../modules/office-oxide-bridge) · [Rust dependencies and notices](office/NOTICES.txt) |
| Cloud Librarian | [Helper source](../../tools/doxa-remote) · [Locked dependencies](../../tools/doxa-remote/Cargo.lock) |

## Find notices offline

Open a copy of the APK as a ZIP archive. The app license, credits and third-party texts are in `assets/licensing/`. Cloud Librarian’s build generates its dependency notices in `assets/doxa-remote/NOTICES`. Some Android libraries also provide notices under `META-INF/`.
