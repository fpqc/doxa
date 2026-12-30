# Shared Doxa development checkout

Use **one persistent ext4 checkout** in the Y-drive `Ubuntu-Calibre` WSL 2 instance. All agents edit, test and commit in `~/src/doxa` on the existing `Doxa` branch. The sibling renderer is `~/src/compose-content`. Windows follows completed commits. Agents share the same checkout and build caches.

## Start a session

Read the Windows workspace `AGENTS.md` and `local-tools/doxa-handoff.md` for current machine rules and coordination. Then read the canonical tracked instructions and build guide inside WSL. Use PowerShell from `Y:\gpt\episteme-mod\doxa` for the Windows launchers.

```powershell
wsl.exe -d Ubuntu-Calibre -- bash -lc 'cd ~/src/doxa && git status -sb && git -C ../compose-content status -sb && cat AGENTS.md README.md'
```

Keep machine instructions, active assignments and frequently changing notes in the two Windows files outside Git. Project rules live in the tracked WSL `AGENTS.md`. Update them by ordinary scoped commit. Read both sets again after a handoff. Avoid relying on the downstream copy for work in progress.

Coordinate files before editing. Inspect the latest diff before committing and commit only your own paths. Share the index carefully. Avoid broad staging, reset, stash, branch changes, discard commands and overwriting another agent’s edits. If a file is shared, agree on ownership and review the individual hunks. The build lock serializes builds only. It cannot prevent a concurrent source change.

## Build

Use PowerShell 7. The following examples check prerequisites, run the cloud tests, or assemble the selected Debug variant. Use a different label for each concurrent agent and reuse it for successive runs. The runner also derives a default label from the Codex thread ID when available.

```powershell
./tools/wsl/Invoke-DoxaBuild.ps1 -Label reader
./tools/wsl/Invoke-DoxaBuild.ps1 -Label reader -Tasks :cloud-library:test
./tools/wsl/Invoke-DoxaBuild.ps1 -Label reader -Tasks :app:assembleLibreDebug
./tools/wsl/Invoke-DoxaBuild.ps1 -Label reader -Tasks :app:assembleLibreDebug -Offline
```

The visible monitor tails the agent’s Windows log. Closing it leaves the build running. Use the process exit code. The Linux runner waits for the shared advisory lock in `~/src` and compares source revisions and working changes before and after Gradle. Discard results if inputs changed. Let Gradle fetch missing pinned dependencies before using offline mode. Use the [Android build guide](BUILDING.md) and [device rules](../AGENTS.md#android-testing). Run helper checks with the Windows `tools/doxa-remote/Check-Remote.ps1` launcher.

Check Windows RAM, C and Y space and guest free space before heavy jobs. Keep Linux caches, SDKs, native builds, temporary files and module outputs on ext4. Use the checked-in wrapper, one worker and in-process Kotlin on this 16 GB host. Avoid IDE indexing services, persistent compiler daemons and global memory changes. Leave the default WSL distro and Calibre service data alone.

The local runner uses Linux JDK 21, `~/Android/sdk`, `~/.gradle`, `~/.cargo` and `~/.rustup`. The existing `~/.doxa-2a` provides the rustup launcher and host compiler. The helper package task selects its own frozen toolchain. Preflight checks prerequisites only. Validate each requested variant by assembly, including Office bridge staging, ARM libraries and Libre helper assets where applicable.

Copy only requested artifacts and test evidence to Windows. Compare SHA-256, variant, package and signing certificate before installation. Linux may generate a different debug key. Preserve device data if identities differ. Keep approved release artifacts outside Gradle outputs. All device work stays on the shared Windows ADB queue. Never start ADB inside WSL.

## Dependency canary

The [canary workflow](../.github/workflows/dependency-canary.yml) checks the dependency groups listed in [the resolver](../tools/scripts/dependency_canary.py) on Tuesdays. Stable and preview candidates run independently in disposable checkouts. Preview includes alpha, beta and release candidates. Failures remain visible in Actions without cancelling the other run or blocking commits and pushes. The canary only runs on a schedule or by request. Use **Run workflow** to select one group and channel. With no newer pins, it skips the Android build. The run summary shows the exact diff. The job cannot push changes or publish builds.

From the repository root, run `python3 tools/scripts/dependency_canary.py --group compose --preview` with Python 3.11 or newer to print a candidate patch without editing files. Review the changes and rerun the WSL tests and affected device checks before adopting any pins. Gradle wrapper, SDK, NDK, Rust and other toolchain installations remain manual.

## Finish a session

After committing in WSL, run the following from the Windows Doxa checkout. Use the second command only if you also committed renderer changes.

```powershell
./tools/wsl/Update-Windows.ps1
./tools/wsl/Update-Windows.ps1 -Project compose-content
```

The script checks ancestry, exports only missing commits via a temporary Git bundle, fetches into Windows and fast-forwards the existing branch. It leaves uncommitted Linux edits there. The Windows workspace instructions and handoff are outside either repository. Preserve unrelated Windows edits. If Git reports divergence, an overlapping edit or a branch mismatch, stop and coordinate. Never force a reset or automatically stash. Report both HEADs and any remaining changes. The coordinating agent pushes the reviewed Doxa commits at the end of the turn unless the user asks to hold them. Check the outgoing range, push any required renderer revision first and verify the remote SHA. Record the matching Doxa checks link and artifact status in the local handoff. A running build is pending.

## CI artifacts

Each push to `Doxa` builds Libre debug and instrumentation APKs and an unsigned, optimized Libre APK. The emulator downloads the debug pair. The optimized job downloads its own upload and checks the bytes and revisions. Pull requests skip the optimized job. Manual runs can opt out.

For a requested optimized build, first check for a verified local signed APK at that exact revision. Otherwise open **Actions → Doxa checks** on `fpqc/doxa`, select the trusted push run for the full commit SHA and download `libre-unsigned-<sha>` from the run's artifacts while signed in. With an authenticated GitHub CLI use `gh run download <run-id> -R fpqc/doxa -n libre-unsigned-<sha> -D <empty-directory>`. Optimized artifacts expire after seven days. Debug artifacts expire after three days.

Before signing, check the job result and source revision, extract to an empty directory, run `sha256sum -c SHA256SUMS` there and match `REVISION` and `RENDERER` to the requested Doxa commit and pinned renderer. Check the actual APK package, version, Libre release variant and `output-metadata.json`. A missing, expired or mismatched artifact requires a fresh verified build. Sign locally only when requested, verify the official certificate and keep the signed APK, hash and revision metadata in the workspace releases folder. Never upload signing credentials or publish a release automatically.

For public Libre releases, [compare against the independent F-Droid build](reference/fdroid.md) before signing. Use `--alignment-preserved true` with Build Tools 37 and check that F-Droid can reproduce the signed APK before publication.
