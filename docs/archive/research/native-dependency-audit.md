# Doxa native dependency audit · 27 December 2026

## Implementation and verification

The original findings below describe `c4bd0724`. The following changes supersede the upgrade recommendations for Android.

| Component | Adopted change | Verification |
| --- | --- | --- |
| Embedded fonts | [WOFF2 1.0.3](../../../app/src/main/cpp/woff2/UPSTREAM.md) and [Brotli 1.2.1](../../../app/src/main/cpp/woff2/brotli/UPSTREAM.md), static decoder targets and bounded JNI output | Decoder round trips and truncated streams. An EPUB fixture uses the OFL font from Leviathan revision 7. Android checks cover conversion, weight, cache reuse and recovery after an invalid font. |
| Office | Rust 1.101.0, locked Cargo builds, refreshed yanked pins, office_oxide 0.1.17, ZIP 9.10.1 with deflate, quick-xml 0.42.0 and CFB 0.17.0 | 14 Rust tests for each dependency change, including DOC pictures and charts. Android tests include a floating DOCX image. Retain the compatibility shims. |
| Markdown | [MD4C 0.6.0](https://github.com/mity/md4c/tree/7fc1815a5eeba2af7d6120a76202bf59f3b6e6e4) parser and header with Doxa’s HTML renderer | 986 upstream cases and native Android tests for footnotes, tables and email links. The upstream parser limits footnote labels to 76 UTF-8 bytes. Longer labels can differ from the Kotlin fallback. |
| Debug comic detection | LiteRT 1.4.2 with a common version check in the canary | Pixel CPU and GPU smoke tests use a synthetic model. Check panel accuracy separately with a real model. |
| Android native tools | NDK r30, CMake 4.4.5 and Build Tools 37.0.0, read from [the app pins](../../../app/build.gradle.kts) by [the SDK setup script](../../../tools/scripts/android_tool_versions.sh) | Verified the SDK revisions, CMake configuration for all four ABIs and static font linkage. Checked ELF load segment alignment on both 64-bit targets and APK alignment with zipalign. |

The final Android run passed 23 checks on a Pixel 8 Pro with OSS Debug, including PDFium and libarchive regressions. Repeat packaging, alignment and device checks on the signed release before shipping. Apple target libraries were installed for Rust. This review did not build Apple binaries or change the separately pinned remote helper.

## Original findings at `c4bd0724`

### 1. Update the Android WOFF2 decoder before release

`FontLoader.kt:119` sends EPUB font bytes through `Woff2Converter.cpp` into the statically linked WOFF2 decoder. **All 77 vendored Brotli C sources and headers under `woff2/brotli/c` match v1.0.3 byte for byte.** The published affected range for CVE-2026-111497 starts at that version. The review confirms the affected version. It did not test exploitability in Doxa. [CVE record](https://github.com/CVEProject/cvelistV5/blob/main/cves/2026/111xxx/CVE-2026-111497.json) · [Brotli release](https://github.com/google/brotli/releases/tag/v1.2.1)

- Prefer [WOFF2 v1.0.3](https://github.com/google/woff2/releases/tag/v1.0.3) with its pinned Brotli **1.2.1**. Bring the submodule contents into the vendored tree explicitly. Preserve license files and review the 14 of 30 WOFF2 C/C++ sources and headers that differ from tag 1.0.2. The JNI functions still exist upstream.
- In `app/src/main/cpp/CMakeLists.txt:67–79`, use the static targets `brotlidec` and `brotlienc` with `BUILD_SHARED_LIBS=OFF`. Disable `BROTLI_BUILD_TOOLS`, leave package mode off, and preserve explicit Android linkage without host package discovery. The old `-static` target names belong to package mode now. [Brotli CMake](https://github.com/google/brotli/blob/v1.2.1/CMakeLists.txt) · [WOFF2 CMake](https://github.com/google/woff2/blob/v1.0.3/CMakeLists.txt)
- If the full integration blocks shipping, [Brotli 1.0.10](https://github.com/google/brotli/blob/v1.0.10/CMakeLists.txt) is the fixed 1.0 line with the old target names. Validate actual JNI font conversion, invalid-font fallback and a real embedded-font EPUB. Check both release ARM libraries for accidental dynamic Brotli dependencies.

### 2. Separate low-risk pin maintenance from Office behavior changes

- Update **only** the Office lockfile's yanked [serde](https://index.crates.io/se/rd/serde), [serde_core](https://index.crates.io/se/rd/serde_core) and [serde_derive](https://index.crates.io/se/rd/serde_derive) 1.0.229 family to 1.0.230 and [pin-project-lite](https://index.crates.io/pi/n-/pin-project-lite) 0.2.17 to 0.2.19 first. Review the resolved diff. Yanking alone does not establish a defect.
- Move `modules/office-oxide-bridge/rust-toolchain.toml` and its README from 1.99.0 to [stable Rust 1.101.0](https://static.rust-lang.org/dist/channel-rust-stable.toml) in a separate change. Preserve unwind support, registry path remapping and all seven cross-compilation targets. Add `--locked` to Office Cargo builds in `app/build.gradle.kts` and `modules/shared/build.gradle.kts` to match CI's locked host test.
- Upgrade [office_oxide 0.1.13 → 0.1.17](https://index.crates.io/of/fi/office_oxide) with [zip 8.6.0 → 9.10.1](https://index.crates.io/3/z/zip). The new Office manifest requires ZIP ^9.1 with only deflate and [quick-xml ^0.42](https://index.crates.io/qu/ic/quick-xml). Keep 0.42.0 to avoid a second XML parser at 0.43.0. Retain ZIP defaults off. Update `src/lib.rs:735` and `src/tests.rs:198` together for the hardcoded diagnostic version. Test [cfb 0.10.0 → 0.17](https://index.crates.io/3/c/cfb) separately. Gate on `cargo test --locked`, all four Android ABIs, `OfficeOxideBridgeInstrumentedTest`, DOC pictures/charts and DOCX floating images. Check for duplicate output before removing any shim.

### 3. Upgrade Android tools in order

1. Use [NDK r30 LTS](https://github.com/android/ndk/releases/tag/r30) `30.0.16248370` after fixing Office linker selection. Gradle pins 28.2.13676358 for CMake but `resolveNdkDir` accepts arbitrary environment paths or the lexicographically highest installed NDK for Cargo. Select the pinned directory and check `source.properties`. Update the WSL preflight, README and standalone `tools/turnlab/hint-build.ps1`. CI already extracts the NDK pin. Verify 16 KiB ELF segment alignment on 64-bit Android and APK alignment separately, including the Cargo-built shared object.
2. CMake 3.22.1 can move to SDK 3.31.6 first. SDK **4.4.5** becomes a candidate after both vendor updates because the current WOFF2 and Brotli files require 2.8.6 and [CMake 4 removes pre-3.5 compatibility](https://cmake.org/cmake/help/latest/command/cmake_minimum_required.html). Coordinate app Gradle, `tools/scripts/ci_android.sh`, release image setup, WSL and README. SDK Build Tools 37.0.0 is stable. The WSL check for 36.0.0/aapt2 alone does not identify AGP's resolved version. [Android SDK package manifest](https://dl.google.com/android/repository/repository2-3.xml)

### 4. Retain or isolate

- **doxa-remote** already checks the stable compiler commit `4fe83d837`. All four direct pins are current. Only proc-macro2 1.0.108 → 1.0.113 and syn 3.0.10 → 3.0.11 lag in the locked graph. Defer these until the next helper release. Every lock change alters the source identity in `tools/doxa-remote/reproduce.py`. Repeat frozen license and checksum checks, two clean builds, three static musl targets, QEMU/fault tests, digest pinning, source revision and Libre packaging. [proc-macro2](https://index.crates.io/pr/oc/proc-macro2) · [syn](https://index.crates.io/3/s/syn)
- [libmobi 0.12](https://github.com/bfabiszewski/libmobi/releases/tag/v0.12) is current. Retain Android shared and iOS static builds. Android defaults to zlib. [MD4C v0.6.0](https://github.com/mity/md4c/tree/v0.6.0) is the latest tag. The local parser differs, so reconcile `md4c.c` separately and preserve Doxa's note roles in `md4c-html.c`.
- Debug comic detection uses four [TensorFlow Lite relocation POMs](https://repo.maven.apache.org/maven2/org/tensorflow/tensorflow-lite/2.17.0/tensorflow-lite-2.17.0.pom) targeting LiteRT 1.0.1. Try direct [LiteRT](https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert/group-index.xml) 1.4.2 coordinates together. Core is at 2.5.0 but GPU API stops at 1.4.2. Check CPU and GPU paths separately.
