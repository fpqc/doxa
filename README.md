<div align="center">
  <h1><img src="tools/app-icon/png/branding/icon-128.png" width="48" height="48" align="absmiddle" alt=""/> Doxa</h1>
  <p>An opinionated reader.</p>
</div>

## Doxa? What's that?
A configurable Android ebook reader for people who like to keep reading on the treadmill or the can. That's what text-to-speech is for.

<div align="center">
  <img src="docs/doxa-concept.png" alt="Doxa concept sheet with the open-book delta emblem and Doxa-tan reading in a library."/>
</div>

Current builds require Android 15 (API 35) or later.

[Doxa website](https://fpqc.github.io/) · [Reader guides](docs/README.md) · [Cloud Library](docs/cloud-library.md) · [Roadmap to 1.0 and 1.1](docs/roadmap.md) · [Privacy policy](docs/PRIVACY.md)

## A Fork? How bold.
[Aryan Raj](https://github.com/Aryan-Raj3112) created [Episteme Reader](https://github.com/Aryan-Raj3112/episteme), the app Doxa is built on. The reading engine, library, and most of the features below are his and the upstream contributors’ work.

Doxa takes its own approach to navigation, page turns and Read Aloud. We follow Episteme’s work on the rendering engines and bring over improvements that fit Doxa.

The name Doxa refers to the opinions and beliefs of the unsophisticated masses dismissed by Plato. He liked Episteme, that is to say, true knowledge, a lot better. Frankly though, we think Plato was useless and don't care about his terrible books.

## Doxa in motion

Both demos were recorded on a Pixel 8 Pro running [Doxa 0.9.1 Alpha](https://github.com/fpqc/doxa/releases/tag/v0.9.1-alpha) with *Notes from the Bindery*, a short EPUB written for the recordings.

| Paginated EPUB overview | Rolling Curl page turn |
| --- | --- |
| ![Page overview with neighboring previews](docs/demos/page-overview.webp) | ![A page curling under the reader’s finger](docs/demos/play-books-page-turn.webp) |
| Tap the middle of the page, swipe through the previews, then tap a preview to read there. | Choose **Rolling Curl** in **Visual Options → Page turn style**, then drag from the side to roll the page over. |

See the [Pixel 8 Pro benchmarks](docs/benchmarks.md) for opening large books, Read Aloud startup, page turns, scrolling and overview flings.

## Like what you hear? It can match what you see!

Doxa also adds Read Aloud Sync. Turn it on to resume speech at the first visible words after a manual page turn.

[![Read Aloud Sync in Alice’s Adventures in Wonderland](docs/demos/read-aloud-sync.jpg)](docs/demos/read-aloud-sync.mp4?raw=1)

In this [16-second demo with sound](docs/demos/read-aloud-sync.mp4?raw=1), a long press starts Alice’s opening paragraph. A tap on the right edge turns the page, and the narrator picks up mid-sentence at “either a waistcoat-pocket.” The gold circles show both touches.

## Cloud Library

Read locally without a Doxa account. To use your own SSH server, [set up a personal SFTP library](docs/ssh-access.md#use-personal-sftp-instead) or use Libre to [install Cloud Librarian](docs/ssh-access.md#how-to-enroll-the-owners-first-device). Android uses schema 4. Older test libraries need a separate folder.

With Cloud Librarian you can [link your other devices by QR code](docs/ssh-access.md#how-to-enroll-another-device). Linked devices share one reading history and follow the permissions of that user. The owner, Friends and Managers can each link more devices to the same profile. To enable QR linking, [allow Doxa to manage a marked section](docs/ssh-server.md#enable-qr-invitations-on-the-server) of `~/.ssh/authorized_keys`. If OpenSSH already reads that file, no root access or sshd changes are needed.

To give another linked owner phone its own SSH login for server administration, [add an Owner key](docs/ssh-management.md#add-an-owner-key). Ordinary reading and syncing use the restricted device key.

## Core Features from upstream

* **Formats:** PDF, EPUB, MOBI/AZW3, FB2, DOCX, ODT/FODT, TXT, Markdown, HTML, and comic archives.
* **Reading modes:** Paginated reading, vertical scroll, PDF multi-tab reading, PDF reflow, auto-scroll, and musician mode.
* **PDF tools:** Ink annotations, highlighting, erasing, text annotations, and reading-focused PDF controls.
* **Customization:** App themes, reader themes, custom local fonts, typography controls, spacing, margins, and layout tuning.
* **Library tools:** Local folder sync, library organization, bookmarks, progress tracking, and file management.
* **Accessibility:** System text-to-speech, app language selection, and reader settings that adapt to different reading preferences.

## Installing Doxa on Android

See [published releases](https://github.com/fpqc/doxa/releases) for downloads. Source builds currently use the 0.9.9-rc0 version line. Choose the same edition and signing identity when updating an existing installation.

| Edition | Android package | Use |
| --- | --- | --- |
| Libre | `io.github.fpqc.doxa.libre` | F-Droid candidate with the optional Cloud Library helper |
| OSS | `io.github.fpqc.doxa` | Existing Doxa package without the bundled installer |

Android keeps the two libraries separate. Back up your book files and reading data before removing an installation. Uninstalling erases private app data.

The official signing certificate's SHA-256 fingerprint is
`93824c7ae883f7ddbf5ad059da4399fb5888db9de382d237431cfe29bb33857d`.

## Building from Source

The fork now lives at [fpqc/doxa](https://github.com/fpqc/doxa). Cloning it checks out `Doxa`, the default branch.

```bash
git clone https://github.com/fpqc/doxa.git
cd doxa
```

Android lives in [app](app/). The [modules](modules/) directory contains shared code, Cloud Library, HeuriSplit, the Office bridge and the archived desktop and iOS targets. See [tools](tools/) for Cloud Librarian, scripts, artwork and TurnLab. The [root build script](gradle/root.gradle.kts) defines the project checks.

### Compose Content renderer

Doxa develops its Android renderer in the Apache-2.0 [Compose Content repository](https://github.com/fpqc/compose-content). Check it out at `../compose-content` (tested revision `cd50619`). Local Android builds use this sibling module directly. CI uses the same tested revision under `third_party/compose-content`, which takes precedence if present. Desktop-only builds do not require it.

Fast and Libre Release use retained pages for full-size paginated EPUB reading by default, with your saved curl style. Overview uses the standard pager with momentum between quick swipes in these builds. Other builds start with the standard pager. Quickly tap the Home profile picture ten times to open Agent δ. Under **Preview**, try **One Thousand and One Books** or watch **Bookbinder Doxa-tan** for three seconds. Toggle **Compose Content** or choose Slide, Classic curl or Rolling curl for this session. Continuous reading and PDF keep their usual paths. See the [integration record](docs/compose-content.md).

### Android release

For a clean build on Linux, use a JDK 21 toolchain, the Android SDK with platforms 36 and 37.2, Build Tools `37.0.0`, NDK `30.0.16248370` and CMake `4.4.5`. Set `ANDROID_HOME` to the SDK directory. Install a host C compiler and Rust through `rustup`, with `cargo` on your path. Gradle builds the native Office bridge using the [pinned Rust toolchain and targets](modules/office-oxide-bridge/rust-toolchain.toml).

For Libre on x86-64 Linux, also install Python 3.11 or later and binutils (`readelf`). The [bundled SSH helper](tools/doxa-remote/README.md) builds with a frozen Cargo cache. From the repository root, prepare the compiler, targets and locked crates before starting Gradle.

```bash
export RUSTUP_HOME="${RUSTUP_HOME:-$HOME/.rustup}"
export CARGO_HOME="${CARGO_HOME:-$HOME/.cargo}"
export RUSTUP_TOOLCHAIN=1.101.0
rustup toolchain install "$RUSTUP_TOOLCHAIN" --profile minimal \
  --target x86_64-unknown-linux-musl,aarch64-unknown-linux-musl,armv7-unknown-linux-musleabihf \
  --target aarch64-linux-android,armv7-linux-androideabi,i686-linux-android,x86_64-linux-android
cargo fetch --locked --manifest-path tools/doxa-remote/Cargo.toml
cargo fetch --locked --manifest-path modules/office-oxide-bridge/Cargo.toml
```

Build either optimized release from the repository root. Both use R8 and resource shrinking and package the ARM64 and ARMv7 native libraries.

| Android variant | Gradle command | APK directory |
| --- | --- | --- |
| Libre release | `./gradlew :app:assembleLibreRelease` | `app/build/outputs/renamed-apk/libreRelease/` |
| Libre debug | `./gradlew :app:assembleLibreDebug` | `app/build/outputs/renamed-apk/libreDebug/` |
| OSS release | `./gradlew :app:assembleOssRelease` | `app/build/outputs/renamed-apk/ossRelease/` |
| OSS offline release | `./gradlew :app:assembleOssReleaseOffline` | `app/build/outputs/renamed-apk/ossReleaseOffline/` |
| OSS debug | `./gradlew :app:assembleOssDebug` | `app/build/outputs/renamed-apk/ossDebug/` |
| OSS Fast (local only) | `./gradlew :app:assembleOssFastRelease -x :app:lintVitalOssFastRelease` | `app/build/outputs/renamed-apk/ossFastRelease/` |

Doxa Debug (`io.github.fpqc.doxa.debug`) uses a red DEBUG launcher badge and a separate library. It installs alongside Doxa.

Use Debug for functional checks and debugger sessions. Use **Doxa Fast** (`io.github.fpqc.doxa.fast`, blue FAST badge) for interactive checks of page turns, overview and other gestures. Fast has its own library, uses the local debug signing key and supports shell profiling. It keeps the release ARM libraries and disables debugging, R8 and resource shrinking. The command above skips only Fast's release lint. Never publish either development APK. Verify performance, optimized code and release checks on signed production before shipping.

On the shared Windows host, follow the [WSL build guide](docs/BUILDING-WSL.md) for the shared development checkout, Android builds, live monitoring and Windows handoff. For a standalone Windows Fast build with enough free memory, the following PowerShell example uses two workers and in-process Kotlin for this invocation.

```powershell
.\gradlew.bat :app:assembleOssFastRelease --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' -x :app:lintVitalOssFastRelease
```

On the shared Pixel, use the queued Test installation procedure in [AGENTS.md](AGENTS.md). Check the package before each interaction. See the [Fast comparison](docs/benchmarks.md#fast-development-build) for the measured limits.

The [Rolling Curl spline model](modules/shared/src/buildTools/java/GenerateRollingPageSamples.java) is the source of truth for its geometry. Gradle samples the model into `shared/build/generated/rollingPageSamples/` for the reader and shader. Edit the model when changing the curl.

**Signing.** By default the release APK is unsigned. To produce an installable release, put the following entries in the root `local.properties`, substitute your own values, and run the release command above. Keep this file and your keystore private. Use the same signing key for future updates to that installation.

```properties
MYAPP_RELEASE_STORE_FILE=/absolute/path/to/your-release.jks
MYAPP_RELEASE_STORE_PASSWORD=your-store-password
MYAPP_RELEASE_KEY_ALIAS=your-key-alias
MYAPP_RELEASE_KEY_PASSWORD=your-key-password
```

Verify the APK with `apksigner verify --print-certs <signed.apk>` from Android SDK Build Tools. Install it on your test device and open an EPUB to check the optimized reader. Use the [queued test procedure](AGENTS.md) on the shared Pixel.

### Moving from the original Doxa Android install

Android installs `io.github.fpqc.doxa` beside `com.oss.doxa`. Keep the old installation until you have checked the new library.

1. In the old app, run **Sync metadata** for each linked local folder and wait for it to finish. Keep a copy of the book files and their `DoxaSyncData` or existing `EpistemeSyncData` directory together. The per-book metadata includes chapter, position, progress and bookmarks.
2. In the new app, grant access to the copied folder using the system folder picker and let Doxa scan it. Check a known bookmark and the last-read passage before editing either library. Using a copy keeps later metadata writes independent.
3. For books added individually, re-import the original files. Importing a book alone restores its text. Progress and bookmarks require the matching metadata, or manual recreation from the old reader.
4. Reapply global settings from the old app, including toolbar layout, speech settings and page-turn style. Reimport custom fonts. Folder sync does not export these private preferences.

## Open Source Libraries

Doxa uses these open source libraries.

* **Core and UI:** Kotlin Multiplatform, Compose Multiplatform, AndroidX, Jetpack Compose, Kotlinx Serialization
* **Document engines:** PdfiumAndroidKt, PDFium, libmobi
* **Parsers:** Jsoup, Flexmark, Apache Commons Compress
* **Media and image loading:** Coil, Media3
* **Utilities:** Room, Timber, JNA

## Upstream contributors

| Contributor | Contribution |
|---|---|
| [Aryan Raj](https://github.com/Aryan-Raj3112) | Creator and maintainer of Episteme Reader |
| <img src="https://github.com/CCerrer.png?size=48" width="24" height="24" valign="middle" alt="CCerrer avatar"> [CCerrer](https://github.com/CCerrer) | Testing and QA |
| <img src="https://github.com/ottozumkeller.png?size=48" width="24" height="24" valign="middle" alt="ottozumkeller avatar"> [ottozumkeller](https://github.com/ottozumkeller) | German translation |
| <img src="https://github.com/TURBOKANTR.png?size=48" width="24" height="24" valign="middle" alt="TURBOKANTR avatar"> [TURBOKANTR](https://github.com/TURBOKANTR) | Turkish translation |
| <img src="https://github.com/eyadalkordy24.png?size=48" width="24" height="24" valign="middle" alt="eyadalkordy24 avatar"> [eyadalkordy24](https://github.com/eyadalkordy24) | Arabic translation |
| <img src="https://github.com/berebara.png?size=48" width="24" height="24" valign="middle" alt="berebara avatar"> [berebara](https://github.com/berebara) | Russian translation |
| <img src="https://github.com/mh4ckt3mh4ckt1c4s.png?size=48" width="24" height="24" valign="middle" alt="mh4ckt3mh4ckt1c4s avatar"> [mh4ckt3mh4ckt1c4s](https://github.com/mh4ckt3mh4ckt1c4s) | French translation |

## License

Licensed under the GNU Affero General Public License v3.0 only (AGPL-3.0-only). See the [LICENSE](docs/licensing/LICENSE) file.

### Doxa-specific contributions

To the extent that I (fpqc) hold any copyright or related rights in my original contributions to Doxa, I dedicate those contributions to the public domain under [CC0 1.0 Universal](docs/licensing/LICENSE-CC0).

No attribution, acknowledgment, or permission is requested.

That said, if you find anything here worth stealing, I’d be chuffed to hear about it. Let me know if you feel like it.

This dedication does not affect the rights of upstream authors or third parties. Doxa as a combined work remains licensed under AGPL-3.0-only.

We require the same CC0 dedication for new contributors’ original work. See the [contribution terms](.github/CONTRIBUTING.md#contribution-terms) before submitting a patch or pull request. There’s no separate CLA to sign.
