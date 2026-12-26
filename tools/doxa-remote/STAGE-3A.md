# Stage 3a review

Baseline `ff6a9bab`. [K1](../../docs/specs/doxa-remote.md#stage-3a--transport-installation-and-provider) covers the Libre transport boundary. No real account, device or library is required.

## Scope

* Libre assets carry the three pinned helper binaries, notices and manifest. Windows uses Ubuntu-Calibre for the frozen Rust build. Linux runs the same package script directly. Both require the pinned compiler, linkers, targets and prefetched dependencies from Stage 2. The accepted digest set and source revision must be reviewed together when changing the helper.
* Choose an existing absolute subdirectory dedicated to Doxa. Empty directories require approval to initialize. The adapter checks the pinned login and v3 identity separately. SSH secrets stay in the session. The restricted-key path needs the library UUID from the handler and never opens an SFTP channel or runs CPU detection.
* The setup proposal binds the target, library and action. Uninstall removes one verified version at a time. SSH key provisioning and removal stay with the server owner. Forgetting a connection only clears the local binding. Uninstall first if the helper is no longer wanted.
* A single queue persists identifiers and uncertain outcomes. The same transport can reconnect to inspect status. A mode change requires quiescence and reconciliation. SFTP-only relies on one writer across both modes. A position replacement requires atomic rename support.
* Shell frames commands for the Stage 2 helper. SFTP-only implements initialization, revision, inventory, staging, ordinary publication, receipt lookup, verified reads and current positions. Its publication path refuses ambiguous or dirty transactions. It cannot provide helper locking or fsync guarantees.
* The common command interface includes segment and destructive operations. SFTP-only rejects those operations pending the client event validation and exact-scope confirmation flows. No automatic cleanup or repair. The Libre connection preview keeps legacy catalogs and transfer paths isolated. Book interactions, recovery UI and queue execution are pending Stage 3c. No reader model changes, old-code removal or deployment.

## Verification

Ran these wrapper tasks with the portable SDK and JDK, offline, with a single-use build JVM. Checked disk space and available RAM before each run.

* `:app:wireLibreDebugRemoteAssets` built all three static targets in Ubuntu-Calibre. The first source-set wiring attempt failed during Gradle configuration. The variant-generated assets task replaced that approach.
* `:cloud-library:test :app:mergeLibreDebugAssets` passed. PowerShell `Get-FileHash` and file lengths matched the three manifest entries in the merged output.
* `:app:compileLibreDebugKotlin` passed with a 2 GiB heap and two visible processors. The shared module and app compiled in the same build. No APK was installed.
* `:cloud-library:test` passed all 13 tests, including seven new tests. The loopback test initializes an empty store, stages a book and record, checks the staged hash, publishes, reads the receipt and inventory, downloads the bytes and writes a position without changing the global revision. Unsupported stores are compared before and after rejection.
* Inspected Git status and diffs, Gradle logs, test XML, JVM process sizes and garbage collection counters. This was a functional check, without a worker-count benchmark.

PowerShell in the canonical checkout, offline Gradle with one worker and in-process Kotlin. Build output went to the separate remote-3a monitor. All SSHD tests use disposable temporary directories. Shell setup fixtures simulate framing, ownership and failure responses. Real OpenSSH execution, forced keys, noexec, kill tests, restore drills and device transfers remain Stage 4 work.

Read the specification, repository instructions and build guide, existing SSH authentication and catalog paths, Android settings, helper wire, disk, lifecycle and event logic and the Stage 2 build records. Reading these sources provides no runtime compatibility or durability evidence.
