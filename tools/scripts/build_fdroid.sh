#!/usr/bin/env bash
# Run inside a disposable F-Droid buildserver after the recipe's sudo and prebuild steps.
set -euo pipefail
: "${ANDROID_HOME:?Source /etc/profile.d/bsenv.sh first}"
test -f third_party/compose-content/renderer/build.gradle.kts
if [[ -f local.properties ]] && grep -q MYAPP_RELEASE_STORE_FILE local.properties; then
    echo "Use a clean, unsigned F-Droid checkout without signing credentials." >&2
    exit 1
fi

# fdroidserver can set an empty timestamp before a new metadata file has
# any Git history. Gradle parses even the empty string as a number.
if [[ -z ${SOURCE_DATE_EPOCH:-} ]]; then
  SOURCE_DATE_EPOCH=$(git log -1 --format=%ct)
  [[ $SOURCE_DATE_EPOCH =~ ^[0-9]+$ ]]
  export SOURCE_DATE_EPOCH
fi

export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export PATH="$JAVA_HOME/bin:$PATH"
export RUSTUP_HOME="$HOME/.rustup" CARGO_HOME="$HOME/.cargo"
RUSTUP_TOOLCHAIN=$(python3 -c 'import tomllib; print(tomllib.load(open("modules/office-oxide-bridge/rust-toolchain.toml","rb"))["toolchain"]["channel"])')
export RUSTUP_TOOLCHAIN
rustup toolchain install "$RUSTUP_TOOLCHAIN" --profile minimal \
  --target x86_64-unknown-linux-musl,aarch64-unknown-linux-musl,armv7-unknown-linux-musleabihf \
  --target aarch64-linux-android,armv7-linux-androideabi,i686-linux-android,x86_64-linux-android
cargo fetch --locked --manifest-path tools/doxa-remote/Cargo.toml
cargo fetch --locked --manifest-path modules/office-oxide-bridge/Cargo.toml
export CARGO_NET_OFFLINE=true
source tools/scripts/android_tool_versions.sh
minor=$(sed -n 's/^composeSdkMinor=\([0-9]\+\)$/\1/p' gradle.properties)
[[ $minor =~ ^[0-9]+$ ]]
# The F-Droid SDK manager has a different CMake catalog from Google's SDK.
# Install and select the same pinned package without changing the standard build.
fdroid_cmake=4.1.2
sdkmanager 'platforms;android-36' "platforms;android-37.$minor" \
  "ndk;$ndk_version" "cmake;$fdroid_cmake" "build-tools;$build_tools_version"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$ndk_version"

# fdroidserver removes project wrapper launchers. The image ships gradlew-fdroid as gradle.
gradle :app:assembleLibreRelease --stacktrace --no-build-cache --no-daemon --max-workers=1 \
  "-Pdoxa.fdroidCmakeVersion=$fdroid_cmake" -Pkotlin.compiler.execution.strategy=in-process
python3 -B tools/scripts/check_libre_apk.py "$ANDROID_HOME/build-tools/$build_tools_version"
