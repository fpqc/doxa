#!/usr/bin/env bash
set -euo pipefail

# Hosted Ubuntu has Android command-line tools, a C compiler and rustup.
# As in the F-Droid build, resolve the linker before Gradle configures Cargo.
source tools/scripts/android_tool_versions.sh
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install \
  "platforms;android-36" "platforms;android-37.2" "${native_packages[@]}"
echo "ANDROID_NDK_HOME=$ANDROID_HOME/ndk/$ndk_version" >> "$GITHUB_ENV"
export PATH="$HOME/.cargo/bin:$PATH"
(cd modules/office-oxide-bridge && cargo --version)
