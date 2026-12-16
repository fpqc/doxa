# Working on Doxa

[Doxa](https://github.com/fpqc/doxa) is an independent fork of [Episteme](https://github.com/Aryan-Raj3112/episteme). Work on the existing Doxa branch by default. Respect any work already in the checkout.

## Git workflow

Keep `main` aligned with `upstream/main` by fast-forward only. Make Doxa-specific changes on `Doxa`. Review upstream renderer fixes and their tests individually before integrating them.

Ask the user before creating any branch, including temporary branches and branches created with a worktree. Explain the benefit and wait for approval. Keep changes small and independently reviewable. Get explicit approval before publishing rewritten history, force-pushing or deleting remote branches.

## Reader development

Follow Doxa’s own interaction design and architecture. Keep useful upstream HTML, CSS, layout, pagination and renderer improvements practical to adapt. Review related tests when bringing over a fix. Preserve attribution, licensing and Git ancestry.

See the [reader architecture and validation record](docs/epub-reader-refactor.md) for the completed host refactor. Validate reader changes against the same settled workload. Keep cold pagination measurements separate.

- Preserve the book-keyed composition, UI thread position writes and same-chapter CFI rule. Exact saves can refine a fallback. Tab changes await capture and pending writes.
- Keep hot pager and thumb reads local. Preserve cached preview lookups, page identity and the separate render callback outside Scaffold. An optimized build once failed ART verification on EPUB open.
- Preserve request, view and chapter checks across speech suspension and disposal. The Sync controller decides playback policy. Renderer adapters resolve visible text.

## Shared ADB queue

On the shared Windows host, use the canonical workspace wrapper for every ADB session, including status probes, installs, screenshots, profiling and scripts that call ADB. All checkouts use the same path. Run this in PowerShell.

```powershell
$workspace = 'Y:\gpt\episteme-mod'
$session = Join-Path $workspace 'local-tools\Invoke-AdbSession.ps1'
& $session -Status
& $session -Label reader-check -TimeoutSeconds 900 -Action {
    $adb = Join-Path $workspace '.portable-android\sdk\platform-tools\adb.exe'
    & $adb devices -l
    $serial = '38150DLJG001B5'
    if (!((& $adb -s $serial shell pm list users) -match 'UserInfo\{11:Test:') -or
        (& $adb -s $serial shell am get-current-user) -ne '11' -or
        (& $adb -s $serial shell am get-started-user-state 11) -ne 'RUNNING_UNLOCKED') {
        throw 'Pixel 8 Pro Test profile unavailable'
    }
    # Run the entire interaction and restore state here. Check native command exit codes.
}
```

Choose a short unique label such as `reader-memory` or `books-search`. Status lists tickets in order by number, process ID and label. The first ticket has priority. The timeout limits waiting only. A running session keeps exclusive access until its block exits. Retry later after a timeout. Never delete tickets, stop the ADB server, nest sessions or bypass the queue.

Prepare builds and analyze results outside the lock. Keep one uninterrupted measurement and its cleanup in the same block. Await all child processes, stop recording, restore settings and position, and leave Test active. Release between independent runs so queued agents get a turn. Raw ADB calls bypass this cooperative lock.

## Android testing

On the Pixel 8 Pro, run every test in the secondary Test profile. Confirm its ID with `adb shell pm list users` and verify it is active with `adb shell am get-current-user` before any test interaction. Use explicit user targeting where supported. If the profile is unavailable, stop device testing. Keep the primary profile untouched. Restore the test profile’s reader preferences and reading position afterward. Leave Test active between sessions without signing out or returning to the primary profile.

Follow the [build guide](README.md#android-release). Validate optimized releases by opening an actual EPUB. Check affected interactions on hardware as well as running relevant automated tests.
