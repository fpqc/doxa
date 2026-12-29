#!/usr/bin/env bash
# Invoked from the Windows monitor runner. One build at a time per shared checkout.
set -euo pipefail
cd "$HOME/src/doxa"
test "$(findmnt -no FSTYPE -T .)" = ext4
exec 9>"$HOME/src/.doxa-build.lock"
echo "Waiting for shared build lock"
flock 9
df -h . /mnt/y
free -h
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME="$HOME/Android/sdk" GRADLE_USER_HOME="$HOME/.gradle"
export CARGO_HOME="$HOME/.cargo" RUSTUP_HOME="$HOME/.rustup"
export PATH="$JAVA_HOME/bin:$HOME/.doxa-2a/cargo/bin:$HOME/src/host-tools/bin:$HOME/.doxa-2a/local/usr/bin:/usr/local/bin:/usr/bin:/bin"
export LD_LIBRARY_PATH="$HOME/.doxa-2a/local/usr/lib/x86_64-linux-gnu"
export LIBRARY_PATH="$LD_LIBRARY_PATH"
export CARGO_BUILD_JOBS=2
export JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=2"
mode=$1
shift
case "$mode" in
  offline) flags=(--offline) ;;
  normal) flags=() ;;
  *) exit 2 ;;
esac
renderer=../compose-content
if [[ -d third_party/compose-content/renderer ]]; then renderer=third_party/compose-content; fi
inputs() {
    for repo in . "$renderer"; do
        git -C "$repo" rev-parse HEAD
        git -C "$repo" diff --no-ext-diff --binary HEAD | sha256sum
        git -C "$repo" ls-files -z --others --exclude-standard |
            (cd "$repo" && xargs -0 -r sha256sum --) | sha256sum
    done
}
before=$(inputs)
echo "$before"
git status -sb
git -C "$renderer" status -sb
java -version
(cd modules/office-oxide-bridge && cargo --version)
source tools/scripts/android_tool_versions.sh
for f in platforms/android-37.2/android.jar "build-tools/$build_tools_version/aapt2" "cmake/$cmake_version/bin/cmake" "ndk/$ndk_version/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"; do
    test -f "$ANDROID_HOME/$f" || { echo "Missing $f"; exit 1; }
done
if (($#)); then
    ./gradlew "$@" "${flags[@]}" --console=plain --no-daemon --no-watch-fs \
        --no-configuration-cache --max-workers=1 -Pkotlin.compiler.execution.strategy=in-process \
        '-Dorg.gradle.jvmargs=-Xmx2048m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -Dfile.encoding=UTF-8'
    after=$(inputs)
    [[ "$before" == "$after" ]] || { echo "Sources changed during build. Discard result and rerun."; exit 1; }
fi
