#!/usr/bin/env bash
# Disposable GitHub runner only. The Windows workstation uses the shared device queue.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${RUNNER_ENVIRONMENT:-} == github-hosted && ${RUNNER_OS:-} == Linux ]] || {
    echo "This fixture requires a GitHub-hosted Linux runner." >&2
    exit 1
}
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
export ANDROID_AVD_HOME="$RUNNER_TEMP/doxa-avd"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
logs="$PWD/build/ci-logs"
mkdir -p "$logs" "$ANDROID_AVD_HOME"
cd build/libre-debug
sha256sum --check SHA256SUMS
image='system-images;android-35;default;x86_64'
sdkmanager --install 'platform-tools' 'emulator' "$image"
# Grant only this job's user access to hardware acceleration on the fresh VM.
sudo chown "$(id -u)" /dev/kvm
emulator -accel-check
avdmanager create avd --name DoxaCI --package "$image" <<<no
emulator -avd DoxaCI -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim \
    -gpu swiftshader -accel on -cores 2 -memory 3072 >"$logs/emulator.log" 2>&1 &
pid=$!
device() { timeout 180 adb -s emulator-5554 "$@"; }
finish() {
    if [[ $1 != 0 ]]; then
        tail -60 "$logs/emulator.log"
        timeout 10 adb -s emulator-5554 logcat -b crash -d >"$logs/crash.log" || true
    fi
    kill "$pid" 2>/dev/null || true
}
trap 'finish $?' EXIT
deadline=$((SECONDS+300))
until [[ $(adb -s emulator-5554 shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; do
    kill -0 "$pid"
    (( SECONDS < deadline )) || { echo "Emulator boot timeout"; exit 1; }
    sleep 2
done
[[ $(device shell getprop ro.boot.qemu | tr -d '\r') == 1 ]]
[[ $(device shell getprop ro.build.version.sdk | tr -d '\r') == 35 ]]
[[ $(device shell am get-current-user | tr -d '\r') == 0 ]]
device shell settings put system screen_off_timeout 1800000
device install -t app-libre-debug.apk
device install -t app-libre-debug-androidTest.apk
pkg=io.github.fpqc.doxa
runner=$pkg.libre.debug.test/androidx.test.runner.AndroidJUnitRunner
vault="$pkg.CloudVaultStorageTest#generatedKeySurvivesDirectoryMoveAndRejectsLegacyImports"
run_tests() {
    local name=$1 count=$2 classes=$3 secure=$4
    device shell am instrument --user 0 -w -e expectedSecure "$secure" -e class "$classes" "$runner" \
        | tr -d '\r' | tee "$logs/$name.log"
    # am instrument can return zero on failure or a crashed instrumentation process.
    grep -Fxq "OK ($count tests)" "$logs/$name.log"
}
# The navigation and transfer check uses a private fixture without a real SSH account.
run_tests enrollment 10 "$pkg.AdministratorDialogTest,$pkg.AdministratorStorageTest,$pkg.ReaderCredentialsStorageTest,$vault,$pkg.CloudVaultStorageTest#oneTimeKeyLoginDoesNotSaveOrModifyTheSetupKey,$pkg.CloudStageFourTest#transferSheet,$pkg.CloudLibraryPreviewTest#refreshKeepsOnlyPreviouslyVisibleIcons,$pkg.CloudLibraryPreviewTest#reconnectKeepsCloudActionsInPlace" false
run_tests reader 7 "$pkg.paginatedreader.EpubOverviewPagerTest#countingKeepsTheReservedEdgeOnThePaper,$pkg.paginatedreader.EpubOverviewPagerTest#countingSlidesTheTrackAndKeepsTheStatusInsetCovered,$pkg.paginatedreader.EpubOverviewPagerTest#countingUsesOnlyTheSliderMarkerSpace,$pkg.paginatedreader.EpubOverviewPagerTest#captionClearsControlsWithAndWithoutBottomToolbar,$pkg.paginatedreader.EpubOverviewPagerTest#readoutCyclesAcrossTheEntireStripIncludingWhenHidden,$pkg.paginatedreader.EpubOverviewPagerTest#readoutSharesThePageTransform,$pkg.paginatedreader.EpubOverviewPagerTest#gutterOnlyHandlesStationaryReadingTaps" false
run_tests mobi 2 "$pkg.MobiImportTest" false
run_tests pdf 6 "$pkg.pdf.PdfiumReaderIntegrationTest,$pkg.pdf.PdfExportRoundTripTest,$pkg.pdf.PdfOverlayInsetsTest" false
# Configure a screen lock only on this throwaway AVD. Never capture its value in reports.
pin=$(shuf -i 10000000-99999999 -n 1)
device shell locksettings set-pin --user 0 "$pin" | grep -iq 'set to'
unset pin
run_tests secure 2 "$pkg.AdministratorStorageTest,$vault" true
