# Doxa builds on the shared Windows host

Use the Y-drive WSL 2 distribution `Ubuntu-Calibre` for Linux builds. Move Android Gradle, Kotlin, KSP, CMake and Cargo work to its **ext4 filesystem** as the Linux toolchain becomes available. Running Linux Gradle in `/mnt/y` still puts thousands of small files on NTFS.

**Current readiness.** The remote helper has built here. The Linux Android toolchain was absent at the last check. Until the Linux Android checks below pass, use the portable Windows environment in the workspace `AGENTS.md` for Android and report which environment you used. A successful helper build alone does not validate the Android toolchain.

## Source and build directories

1. Edit, review and commit in `Y:\gpt\episteme-mod\doxa` on the current branch. Read both Windows instruction files and the local handoff there before starting. Keep handoff updates in Windows. The Linux copy is disposable. Never pull changes back from it, create a branch for it or push from it.
2. From PowerShell check `Get-PSDrive C,Y` and run the following preflight. Check both Y and the guest volume since the virtual disk can report more space than its host. Use an explicit distro every time. Keep SDKs, caches, temporary files and build outputs off the default distro and C drive. Leave the Calibre service, its data and other agents’ directories alone.

```powershell
wsl.exe -d Ubuntu-Calibre -- bash -lc 'cd ~ && df -h . /mnt/y && free -h && command -v java javac cargo rustup'
```

3. Use a stable, agent-specific directory under `$HOME/doxa-builds/<label>/` with sibling `doxa/` and `compose-content/` source directories. Check `findmnt -T "$PWD"` in the build tree. Keep all project and module build directories, Kotlin state and native intermediates on ext4. Reuse the same paths for incremental builds. Never run concurrent builds in the same tree.
4. Refresh **before each build** from the Windows working files, including tracked edits, additions, removals and renames. For clean trees, a Git archive of each exact revision works. For dirty trees, use an explicit file list of existing tracked paths plus reviewed new inputs, preserving executable bits and LF scripts. Include tracked files even under ignored directories. Remove stale inputs only inside your own verified disposable snapshot. Keep generated outputs separate from the source list. Exclude Windows `local.properties`, secrets, signing material, caches, generated binaries and Git administration. No temporary commit required.
5. Follow `settings.gradle.kts` for renderer precedence. Include `third_party/compose-content/renderer` when selected, otherwise refresh the sibling renderer from its own checkout. Record both source revisions and compare input paths and hashes with the snapshot. Recheck after the build. If inputs changed, repeat with fresh inputs before attributing a result to HEAD.

## Android readiness and execution

Use the [Android prerequisites and variant table](README.md#android-release). Provision **Linux** JDK 21, SDK platform 37, build tools, NDK 28.2.13676358, CMake 3.22.1, host compiler and Rust targets from the Office bridge toolchain file. Use Linux paths for `JAVA_HOME`, `ANDROID_HOME`, `GRADLE_USER_HOME`, Cargo and rustup. Keep the helper's pinned tools in their own environment. Libre assets also require the [helper packaging inputs](tools/doxa-remote/STAGE-3A.md). Use the checked-in wrapper. Hydrate missing pinned dependencies before switching to offline builds.

On this 16 GB host, check available Windows RAM as well as guest memory. Start with one worker and in-process Kotlin. Use two workers only when memory permits. Serialize heavy jobs across agents. Avoid launching IDE indexing services, Kotlin language servers or persistent build daemons. The in-process setting controls the compiler only. Keep limits per invocation and leave global settings alone.

Example from the refreshed Linux Doxa directory, with the [live monitor](AGENTS.md#build-progress) already attached to the caller’s log. Use the task appropriate to the approved checkpoint.

```bash
./gradlew :app:assembleOssDebug --offline --console=plain \
  --no-daemon --no-watch-fs --no-configuration-cache --max-workers=1 \
  -Pkotlin.compiler.execution.strategy=in-process \
  '-Dorg.gradle.jvmargs=-Xmx2048m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -Dfile.encoding=UTF-8'
```

Use `:app:assembleLibreDebug` for Libre work. Run relevant tests and validate a complete Debug assembly before treating that variant as ready. Check Office bridge build and staging, the packaged ARM libraries and Libre helper digests where applicable. Verify package and signing certificate against the intended installation. Linux may generate a different debug key. Preserve installed data and use the established signing environment if identities differ. Never uninstall to bypass a mismatch.

## Monitor and handoff

Launch the build from PowerShell with `wsl.exe -d Ubuntu-Calibre`. Append combined output to the agent’s ignored Windows `doxa/build/monitor-<label>.log` with a run header, phases and final status. Keep the build independent of the visible `monitor` window. Capture the WSL process exit code immediately and propagate failures. Use a separate log and viewer per concurrent agent.

Copy only requested artifacts and test evidence back to Windows. Verify SHA-256 after transfer and record variant, input revisions, dirty state and tasks. Keep signed release artifacts in the workspace releases directory. Run device work through the Windows shared ADB queue only. Never start ADB in WSL. Keep build work outside the queue.
