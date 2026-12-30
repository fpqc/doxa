# Stage 3d review · K6

The SSH entry point now authenticates a pinned session for v3 only. Removed the v1/v2 catalog, migration, compaction, fallback, bulk tar and pack paths, Zstandard JNI dependency, preference-backed legacy catalog, settings, old device benchmarks and fixture generators. The in-memory Android rows use v3 verification evidence. Libre offers the helper and SFTP. The other online variant uses the same v3 SFTP path without bundled helper installation. No migration reads or deletes old preferences or remote data.

## Decision H audit

- Android FileInfoDialog and reader callbacks route Save and Restore through MainViewModel and provider or database overrides. Removed the file editor. Kept DAO persistence, extraction, cover reads and independent folder sidecars.
- Desktop Save and Restore use SharedLibraryEditor and queue metadata with content upload disabled. Removed the writable EPUB gate, rewrite predicate, writer, shared JVM editor and writer tests.
- Removed iOS metadata rewriting, OPF patching, backup creation and the managed-folder replacement bridge through Swift. ZIP fixture creation now lives in iosTest. Retained archive readers and BookMetadataMutations.
- Checked production sources for references to removed entry points and the Libre Debug APK for retired classes, settings keys, v1/v2 names and Zstandard JNI. Historical references in the specification describe the pre-removal checkout.

## Validation on Ubuntu-Calibre

Ran `:cloud-library:test :cloud-library:checkCatalogInterop :app:testLibreDebugUnitTest :shared:testAndroidHostTest :app:assembleLibreDebug` with one Gradle worker on ext4. The first run took 39m 04s including native builds. Shared Android compilation took 445.6s and app Kotlin compilation took 154.6s. The final run after tightening the loopback cases and removing the redundant refresh fallback took 9m 47s with 106 of 129 tasks up to date. Incremental app Kotlin compilation took 10.1s and app tests took 406.9s.

- 20 cloud, 1,902 app and 3,318 shared host tests passed with no skips. Four old-format or tar tests retired. The additional packaged-helper interop run also passed.
- Disposable SSHD tests cover host key refusal before credentials, password and private key login, same-length corruption and byte-for-byte rejection of v1, v2, mixed and future stores in both modes.
- CloudOriginalTest exercises opaque bytes across readable file types and both provider modes, including read-only access, metadata changes, restore and original export. These are host fixtures. They do not establish real-device or format parser coverage.
- Verified SHA-256 and length of all three helper assets, checked both ARM native library sets including the Office bridge and scanned 28 DEX files.

Only Libre Debug was built. No Pixel, live OPDS, desktop, iOS or physical second-device run. Earlier device and recovery gaps in [Stage 3c](STAGE-3C.md) remain open. See the [catalog checkpoint](STAGE-3C-CATALOG.md) for the superseding discovery policy. Stop for handler review before Stage 4.
