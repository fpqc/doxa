#!/usr/bin/env bash
set -euo pipefail

# Hosted Ubuntu has Android command-line tools, a C compiler and rustup.
# As in the F-Droid build, resolve the linker before Gradle configures Cargo.
ndk_version=$(sed -n 's/^val androidNdkVersion = "\([0-9.]*\)".*/\1/p' app/build.gradle.kts)
test -n "$ndk_version"
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install \
  "platforms;android-36" "platforms;android-37.0" "cmake;3.22.1" "ndk;$ndk_version"
echo "ANDROID_NDK_HOME=$ANDROID_HOME/ndk/$ndk_version" >> "$GITHUB_ENV"
export PATH="$HOME/.cargo/bin:$PATH"
(cd rust/office-oxide-bridge && cargo --version)
