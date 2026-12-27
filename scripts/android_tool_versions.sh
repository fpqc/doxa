# Sourced from the repository root by CI, the release build and WSL preflight.
# Resolve the SDK packages before configuring Cargo or starting Gradle.
android_tool_version() {
    local value
    value=$(sed -n "s/^val $1 = \"\\([0-9.]*\\)\"$/\\1/p" app/build.gradle.kts)
    if [[ ! $value =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
        echo "Missing or ambiguous $1 in app/build.gradle.kts" >&2
        return 1
    fi
    printf '%s\n' "$value"
}
ndk_version=$(android_tool_version androidNdkVersion)
cmake_version=$(android_tool_version androidCmakeVersion)
build_tools_version=$(android_tool_version androidBuildToolsVersion)
native_packages=("ndk;$ndk_version" "cmake;$cmake_version" "build-tools;$build_tools_version")
