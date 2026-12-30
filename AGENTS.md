# Working on Doxa

[Doxa](https://github.com/fpqc/doxa) is an independent fork of [Episteme](https://github.com/Aryan-Raj3112/episteme). Work on the existing Doxa branch by default. Respect any work already in the checkout.

## Book-wide stream · Stage 3

Work on Doxa in small, independently tested commits. Update the tracker and report each completed step in chat. Schedule ordinary bugs at the relevant step and tell the owner where they fit. Interrupt for an explicit urgent request. Resolve regressions introduced by the current change before accepting it.

- 3.1 Replace chapter-based service transport. Keep the playback cursor independent of the viewport.
- 3.2 Connect continuous speech, play-time utterance assembly and reverse skip across files.
- 3.3 Fix [issue #1](https://github.com/fpqc/doxa/issues/1). With Sync off, follow speech even in overview until manual browsing detaches the view. Back to Read Aloud reattaches it without enabling Sync.
- 3.4 Verify Sync retargeting, silent illustrations in both directions and authored media overlays.
- 3.5 Move positions, persistence and progress to source coordinates.
- 3.6 Move search, selection and annotations to the same coordinates.
- 3.7 Finish TOC navigation, logical chapter labels and section boundaries.
- 3.8 Validate the complete flow in both modes with automated tests and queued Pixel Test interactions.
- 3.9 Run the first performance comparison on signed optimized production against the retained reference before deleting old infrastructure. Separate cold import and pagination from warm reopen. Include a large single file and hundreds of tiny files, peak memory and the repeated overview swipes. Confirm final page counts and an empty pagination queue, warm up and reset before measuring jank, p99 and PSS. Discard interrupted samples. Investigate repeatable regressions before Stage 4. Run a short confirmation after removal.

## Git workflow

When the user says “main” or “the main branch,” they mean `Doxa`. Use `Doxa` in Git commands. Treat explicit remote references such as `origin/main` and `upstream/main` literally.

Keep `episteme-upstream` aligned with `upstream/main` by fast-forward only. Make Doxa-specific changes on `Doxa`. Review upstream renderer fixes and their tests individually before integrating them.

Ask the user before creating any branch, including temporary branches and branches created with a worktree. Explain the benefit and wait for approval. Keep changes small and independently reviewable. Get explicit approval before publishing rewritten history, force-pushing or deleting remote branches.

## Shared Windows host and WSL

Use [one shared WSL checkout](docs/BUILDING-WSL.md) in Y-drive Ubuntu-Calibre at `~/src/doxa` for all source edits, Git commits and builds. Read the Windows workspace instructions and local handoff at session start. Keep machine rules and coordination there. Read and edit tracked project instructions in WSL. Coordinate changes with other agents and commit only owned paths. Windows is a downstream mirror. After committing, run `./tools/wsl/Update-Windows.ps1` in the Windows Doxa directory. Preserve divergent or overlapping edits for review. At the end of a turn with completed Doxa commits, the coordinating agent pushes the reviewed revision to GitHub `Doxa` unless the user asks to hold it. Check the outgoing range and use a fast-forward push. Publish any required reviewed renderer revision first. Confirm the exact remote SHA and matching Doxa checks run. Record the run link and APK status for the next turn. See [CI artifacts](docs/BUILDING-WSL.md#ci-artifacts). This instruction covers source and CI artifacts only. Keep signing, installation and release publication separate and subject to the user's request.

Check host and guest memory and disk first. Coordinate heavy jobs, start with one Gradle worker and in-process Kotlin on this 16 GB host, and keep overrides per invocation. Avoid IDE indexing and persistent language servers. Keep device access on the Windows shared queue.

## Build progress

For builds and long-running tests, including Gradle and Cargo, start a minimized terminal without taking focus, titled `monitor` with a short agent or task label. Reuse the log across runs. Close each job’s own viewer when it finishes, including on failure. Concurrent agents must use separate logs and windows so their output never interleaves. Give parallel jobs within one thread distinct labels.

Run the build independently of the viewer. Append output to an ignored log with a run divider, current phase, compiler or test output and final result. The monitor only tails that log. Closing it must leave the build running. Use the build process exit code to verify success. Keep credentials out of the log.

The [remote helper runner](tools/doxa-remote/Check-Remote.ps1) selects a monitor by Codex thread. Pass `-MonitorId <label>` for a separate job. Other builds can use [Watch-Build.ps1](tools/doxa-remote/Watch-Build.ps1) with `-Log <agent-specific log path> -StartMinimized`. Save the returned run ID and append `----- monitor closed <run ID> -----` to that log in a finally block.

## User-facing errors

Explain what went wrong or give a concrete recovery step whenever showing an error. Name the affected action. Reserve conflict messages for verified conflicts. Keep secrets, raw exception details and private file paths out of the UI.

## Localization

Use AI for translation and language quality checks. Run the [automated localization checks](.github/CONTRIBUTING.md#localization) and report concrete issues. Do not request human translation review, list it as pending work, or make it a condition of merging or releasing.

## Reader development

Follow Doxa’s own interaction design and architecture. Keep useful upstream HTML, CSS, layout, pagination and renderer improvements practical to adapt. Review related tests when bringing over a fix. Preserve attribution, licensing and Git ancestry.

See the [reader architecture and validation record](docs/epub-reader-refactor.md) for the current host refactor. For the book-wide stream conversion, defer all performance tests and optimization until Stage 3.9. Continue functional validation throughout. When profiling resumes, validate reader changes against the same settled workload. Keep cold pagination measurements separate. Before collecting frame times, verify that all page counts are final and the pagination queue has drained for the active layout. Warm up without recording frame data, reset frame statistics, then measure. A visible first page, elapsed delay or swipe count alone cannot establish readiness. Discard samples after layout changes, process restarts or interrupted sessions.

- Preserve the book-keyed composition, UI thread position writes and same-chapter CFI rule. Exact saves can refine a fallback. Tab changes await capture and pending writes.
- Keep hot pager and thumb reads local. Preserve cached preview lookups, page identity and the separate render callback outside Scaffold. An optimized build once failed ART verification on EPUB open.
- Keep both Android ebook modes on the native paginator. Preserve the independent MathMLRenderer WebView and the other platforms’ reading choices.
- Preserve request and chapter checks across speech suspension and disposal. The Sync controller decides playback policy. Renderer adapters resolve visible text.

## Shared ADB queue

Pixel 8 Pro queued runs wake the display automatically after verifying Test. The runner checks that the keyguard clears naturally before invoking the script. A sleeping display alone needs no user intervention. Stop on a real lock or wrong profile. Never dismiss the keyguard or change profiles. Probes leave display power alone.

On the shared Windows host every agent and worktree must use this one runner, including for setup, diagnostics and failure recovery. **Never call ADB directly**, start a separate server, run legacy recording helpers, copy the runner, delete queue files or override the device fence. Use 64-bit Python from PowerShell with permissions for localhost, Windows jobs and process identity checks.

```powershell
$q = 'Y:\gpt\episteme-mod\local-tools\adb_session.py'
python $q status
python $q probe
python $q run books-search .\my_measurement.py
```

Status shows the last observed connectivity with its timestamp, owner, heartbeat, FIFO and recent events. Probe queues a fresh check. The default serial is the Pixel 8 Pro. The runner verifies that Test is active and unlocked. Use a short label and a foreground Python script. See `Y:\gpt\episteme-mod\local-tools\ADB.md` for the API, timeouts and recovery.

Always establish and check the starting app, profile, UI and book before calling `phone.ready()`. Use only `phone.shell(...)` and `phone.screenshot()` for device access. Keep one measurement and its cleanup together. No detached processes or background commands. Restore state and leave Test active. Release between independent measurements. Build and analyze outside the queue.

Only accept a zero exit **and** a matching SUCCESSFUL request. Discard incomplete, FAILED or INTERRUPTED samples. An interrupted session leaves unknown device state. The supervisor fences expired jobs and checks for the intended device automatically. After an interruption, rerun from a verified starting state. Never bypass the queue to fix a timeout.

## Android testing

On the Pixel 8 Pro, run every test in the secondary Test profile. Use the runner’s profile preflight before any test interaction. Use explicit user targeting where supported. If the profile is unavailable, stop device testing. Keep the primary profile untouched. Restore the test profile’s reader preferences and reading position afterward. Leave Test active between sessions without signing out or returning to the primary profile.

Through Stage 3.8 use :app:assembleOssDebug for functional checkpoints. Install Doxa Debug (io.github.fpqc.doxa.debug, red DEBUG badge) with the debug key beside production in the queued Pixel 8 Pro Test profile. Check the package before each interaction. Its library and preferences are independent. Do not use reader-check.gradle. Defer performance testing and optimized builds until Stage 3.9 unless a release is requested. Use the current revision and official signing identity for production io.github.fpqc.doxa. Never publish a debug APK. Keep the signed APK, SHA-256, source revision and version metadata outside Gradle outputs. For an authorized release reuse those exact tested bytes if the version and sources match. Never publish automatically.

For permitted gesture and animation work, use [Doxa Fast](docs/benchmarks.md#fast-development-build) between functional Debug checks and final signed production measurements. Verify `io.github.fpqc.doxa.fast` (blue FAST badge) in the queued Test profile. It has a separate library. Never publish Fast. Report the measured variant and confirm performance claims on production.

Follow the [build guide](docs/BUILDING.md#android-release). Validate optimized releases by opening an actual EPUB. Check affected interactions on hardware as well as running relevant automated tests.
