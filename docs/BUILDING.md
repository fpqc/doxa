# Building Doxa for Android

Use the **Libre** build for development and release testing. It includes the Cloud Librarian installer and targets Android 15 or newer. The planned OSS edition will add Google Drive to Libre. The existing `oss` Gradle tasks are development remnants and do not provide that edition.

These instructions follow the [Android checks](../.github/workflows/checks.yml) on x86-64 Linux. For the project's shared Windows machine, use the [WSL build runner](BUILDING-WSL.md) instead.

## Get the source and renderer

Install Git, Bash, JDK 21, Android SDK Command-line Tools, Python 3.11 or later, a host C compiler and linker, GNU binutils (including `readelf`), and Rust via `rustup`. Put `java`, `rustup` and `cargo` on your path. Set `JAVA_HOME` to the JDK and `ANDROID_HOME` to your SDK directory. Keep the checkout and temporary files on a Linux filesystem.

Use a fresh checkout. Doxa builds [Compose Content](https://github.com/fpqc/compose-content) from source. The commands below select the exact renderer commit tested with this checkout, even if the renderer's default branch has moved on.

```bash
git clone --branch Doxa https://github.com/fpqc/doxa.git
cd doxa
renderer=$(awk '/repository: fpqc\/compose-content$/ { getline; print $2; exit }' .github/workflows/checks.yml)
git clone --no-checkout https://github.com/fpqc/compose-content.git third_party/compose-content
git -C third_party/compose-content checkout --detach "$renderer"
```

Run the remaining commands in the same Bash session at the Doxa repository root. After updating Doxa, repeat the `renderer=` and `checkout --detach` commands to follow the pin. If you work on both projects, [Gradle](../settings.gradle.kts) uses `../compose-content/renderer` only when `third_party/compose-content/renderer` is absent.

## Prepare the toolchains

Check available space before downloading the SDK and compiling. The [version script](../tools/scripts/android_tool_versions.sh) reads the exact Build Tools, NDK and CMake versions from [the Android module](../app/build.gradle.kts).

```bash
df -h . /tmp "$HOME"
source tools/scripts/android_tool_versions.sh
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install \
  'platforms;android-36' 'platforms;android-37.2' "${native_packages[@]}"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$ndk_version"
```

The Office bridge targets Android. Cloud Librarian targets Linux servers. Both are built from source during assembly. Fetch the locked crates first because the helper packaging step runs Cargo offline and checks the resulting binaries against pinned hashes.

```bash
export RUSTUP_HOME="${RUSTUP_HOME:-$HOME/.rustup}"
export CARGO_HOME="${CARGO_HOME:-$HOME/.cargo}"
RUSTUP_TOOLCHAIN=$(python3 -c 'import tomllib; print(tomllib.load(open("modules/office-oxide-bridge/rust-toolchain.toml","rb"))["toolchain"]["channel"])')
export RUSTUP_TOOLCHAIN
rustup toolchain install "$RUSTUP_TOOLCHAIN" --profile minimal \
  --target x86_64-unknown-linux-musl,aarch64-unknown-linux-musl,armv7-unknown-linux-musleabihf \
  --target aarch64-linux-android,armv7-linux-androideabi,i686-linux-android,x86_64-linux-android
cargo fetch --locked --manifest-path tools/doxa-remote/Cargo.toml
cargo fetch --locked --manifest-path modules/office-oxide-bridge/Cargo.toml
```

If packaging reports missing crates, repeat both fetches with the same `CARGO_HOME` used by Gradle. For a digest mismatch, check the compiler pin and [helper build instructions](../tools/doxa-remote/README.md) before proceeding.

## Build and test

Use the repository's Gradle wrapper. The first build needs internet access for Gradle and the Android dependencies.

```bash
./gradlew :app:assembleLibreDebug
```

Install the debug-signed APK from `app/build/outputs/renamed-apk/libreDebug/` on an Android 15+ test device or emulator. Debug uses `io.github.fpqc.doxa.libre.debug` and has its own library. To run the main local tests without a device, use the following command.

```bash
./gradlew --max-workers=2 \
  :compose-content:testDebugUnitTest :shared:testAndroidHostTest \
  :app:testLibreDebugUnitTest :cloud-library:checkCatalogInterop :cloud-library:test
```

If memory is tight, try a single Gradle worker and run Kotlin in the Gradle process for this invocation.

```bash
./gradlew --max-workers=1 -Pkotlin.compiler.execution.strategy=in-process :app:assembleLibreDebug
```

## Android release

The optimized build uses R8 and resource shrinking and packages ARM64 and ARMv7 native libraries. With no release signing configuration it produces an unsigned APK. Run the same [APK checks](../tools/scripts/check_libre_apk.py) as CI on the original Gradle output.

```bash
./gradlew :app:assembleLibreRelease
python3 -B tools/scripts/check_libre_apk.py "$ANDROID_HOME/build-tools/$build_tools_version"
```

Find the APK and `output-metadata.json` in `app/build/outputs/apk/libre/release/`. Gradle also copies the APK to `app/build/outputs/renamed-apk/libreRelease/`. The release package is `io.github.fpqc.doxa.libre`. Android requires a signature before installation.

### Sign a personal build

If you have a release keystore, add these entries to `local.properties` at the repository root, replacing the placeholders. Keep both files private and keep a secure backup of your signing key. You need the same signing identity to update your installation.

```properties
MYAPP_RELEASE_STORE_FILE=/absolute/path/to/your-release.jks
MYAPP_RELEASE_STORE_PASSWORD=your-store-password
MYAPP_RELEASE_KEY_ALIAS=your-key-alias
MYAPP_RELEASE_KEY_PASSWORD=your-key-password
```

Run the release command again and verify the signed APK. Replace the example filename with the path to your APK.

```bash
"$ANDROID_HOME/build-tools/$build_tools_version/apksigner" verify --print-certs your-signed.apk
```

Check the certificate against your own signing key. Open an EPUB on a physical ARM device to check the optimized reader. For F-Droid packaging, use a clean unsigned checkout and the [separate F-Droid build check](../.github/workflows/android-libre-fdroid-check.yml).

## Verify a project download

For an APK signed by fpqc, run the `apksigner verify --print-certs` command above and compare the signer certificate’s SHA-256 digest with the following value.

```text
93824c7ae883f7ddbf5ad059da4399fb5888db9de382d237431cfe29bb33857d
```

The Libre release package is `io.github.fpqc.doxa.libre`. The certificate identifies the signing key. The `.sha256` file on [GitHub Releases](https://github.com/fpqc/doxa/releases) checks the individual APK download. A personal build will have your own certificate.
