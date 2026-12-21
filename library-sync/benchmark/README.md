# SFTP batch benchmark

Run the same opt-in Android instrumentation test on the baseline and candidate. Use a dedicated empty fixture directory on a disk with room for a copy of the sample. Keep it outside version control. No WSL or remote shell is needed.

1. From the repository root run `python library-sync/benchmark/fixture.py <epub-directory> build/seek/batch500`. Source names must match `pg*.epub`. The script sorts by size and filename and takes the midpoint of each of 500 equal population bins. Record the source count, total bytes and digest of the ordered ID file. Reuse this fixture for both measurements.
2. Use JDK 21+ with Apache SSHD SFTP 2.19.0 and its runtime dependencies from the module's test classpath. Run `java -cp "<classpath>" library-sync/benchmark/BatchServer.java build/seek/batch500`. Only the loopback interface is bound. Only the `books` directory is exposed over SFTP. The proxy timestamps chunks as they arrive and forwards them in order after 50 ms each way. Its 11-sample echo median excludes USB and the phone. There is no configured bandwidth cap or packet loss.
3. Build `:app:assembleLibreDebug :app:assembleLibreDebugAndroidTest` for each revision. Use the shared Pixel queue with `--reverse-port` set to the generated `port`. Confirm the unlocked Test profile and starting screen, then verify the installed APK digests. In a foreground harness stage `ids` and `password` as private Libre Debug cache files `usb-sftp.ids` and `usb-sftp.password`. Never put the password in arguments or logs.
4. Run `io.github.fpqc.doxa.LibrarySftpBenchmark` with AndroidJUnitRunner in Test. Pass `sftpBatchPort` and `sftpFingerprint` from the server's `port` and `fingerprint` files. Allow up to 3600 seconds for the baseline. Record the change in `logins` after allowing a second for the server counter to flush. Require one passing test, verified count 500, matching byte count, successful queue status and exit zero. Discard interrupted runs.
5. Remove both cache inputs in the harness's cleanup and verify the starting screen. The test removes its own temporary library. After both runs create the `stop` marker inside the fixture directory, wait for server exit, then remove the staged book copies. Keep the ordered manifest with the results.

The phone measures cold connection through catalog persistence, then the ordered selection through completion of all downloads. These timings include normal verification and per-book local writes using an isolated in-memory Room database and disk-backed preferences. Completion is sampled every 25 ms. A separate untimed pass rehashes the saved files and checks the file count and catalog bindings. This exercises the Android controller without UI rendering.

## Indexed catalog measurements

Use `python library-sync/benchmark/catalog.py <reader-corpus> build/seek/v2bench <zstd-jni.jar> <java>` with JDK 21+ and the module's JVM Zstandard test dependency. The input directory contains `epub/pg*.epub` and Gutenberg's `catalog.gz` CSV. This setup reads the corpus once, then stages three independent server roots. Use the server and queue procedure above with the new fixture directory. For each run supply the corresponding `<name>.ids` as `usb-sftp.ids` and check its SHA-256 against the generator output.

| catalogFixture | catalogCount | Contents |
| --- | ---: | --- |
| batch | 500 | Same midpoint sample, file names and order as v1, with the actual objects |
| full | Number of local EPUBs | Discovery only, hashes and sizes from every local EPUB |
| scale | 20000 | Discovery only, padded with additional Gutenberg titles using placeholder digest and size |

For discovery-only fixtures stage metadata only. Require both a cold connection and an unchanged refresh, exact ID set equality, no downloads and a successful queue release. Read `catalogMs` and `refreshMs` separately. Run each measurement with a fresh private test library. Snapshot UUIDs vary per generation. The sorted content manifests stay stable for the same inputs.
