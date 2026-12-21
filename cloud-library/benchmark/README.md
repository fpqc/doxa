# SFTP batch benchmark

Run the same opt-in Android instrumentation test on the baseline and candidate. Use a dedicated empty fixture directory on a disk with room for a copy of the sample. Keep it outside version control. No WSL or remote shell is needed.

1. From the repository root run `python cloud-library/benchmark/fixture.py <epub-directory> build/seek/batch500`. Source names must match `pg*.epub`. The script sorts by size and filename and takes the midpoint of each of 500 equal population bins. Record the source count, total bytes and digest of the ordered ID file. Reuse this fixture for both measurements.
2. Use JDK 21+ with Apache SSHD SFTP 2.19.0 and its runtime dependencies from the module's test classpath. Run `java -cp "<classpath>" cloud-library/benchmark/BatchServer.java build/seek/batch500`. Only the loopback interface is bound. Only the `books` directory is exposed over SFTP. The proxy timestamps chunks as they arrive and forwards them in order after 50 ms each way. Its 11-sample echo median excludes USB and the phone. There is no configured bandwidth cap or packet loss.
3. Build `:app:assembleLibreDebug :app:assembleLibreDebugAndroidTest` for each revision. Use the shared Pixel queue with `--reverse-port` set to the generated `port`. Confirm the unlocked Test profile and starting screen, then verify the installed APK digests. In a foreground harness stage `ids` and `password` as private Libre Debug cache files `usb-sftp.ids` and `usb-sftp.password`. Never put the password in arguments or logs.
4. Run `io.github.fpqc.doxa.LibrarySftpBenchmark` with AndroidJUnitRunner in Test. Pass `sftpBatchPort` and `sftpFingerprint` from the server's `port` and `fingerprint` files. Allow up to 3600 seconds for the baseline. Record the change in `logins` after allowing a second for the server counter to flush. Require one passing test, verified count 500, matching byte count, successful queue status and exit zero. Discard interrupted runs.
5. Remove both cache inputs in the harness's cleanup and verify the starting screen. The test removes its own temporary library. After both runs create the `stop` marker inside the fixture directory, wait for server exit, then remove the staged book copies. Keep the ordered manifest with the results.

The phone measures cold connection through catalog persistence, then the ordered selection through completion of all downloads. These timings include normal verification and per-book local writes using an isolated in-memory Room database and disk-backed preferences. Completion is sampled every 25 ms. A separate untimed pass rehashes the saved files and checks the file count and catalog bindings. This exercises the Android controller without UI rendering.

## Indexed catalog measurements

Use `python cloud-library/benchmark/catalog.py <reader-corpus> build/seek/v2bench <zstd-jni.jar> <java>` with JDK 21+ and the module's JVM Zstandard test dependency. The input directory contains `epub/pg*.epub` and Gutenberg's `catalog.gz` CSV. This setup reads the corpus once, then stages three independent server roots. Use the server and queue procedure above with the new fixture directory. For each run supply the corresponding `<name>.ids` as `usb-sftp.ids` and check its SHA-256 against the generator output.

| catalogFixture | catalogCount | Contents |
| --- | ---: | --- |
| batch | 500 | Same midpoint sample, file names and order as v1, with the actual objects |
| full | Number of local EPUBs | Discovery only, hashes and sizes from every local EPUB |
| scale | 20000 | Discovery only, padded with additional Gutenberg titles using placeholder digest and size |

For discovery-only fixtures stage metadata only. Require both a cold connection and an unchanged refresh, exact ID set equality, no downloads and a successful queue release. Read `catalogMs` and `refreshMs` separately. Run each measurement with a fresh private test library. Snapshot UUIDs vary per generation. The sorted content manifests stay stable for the same inputs.

## SSH bulk transfer comparison

1. Append `--batch-only` to the catalog fixture command. For the indexed read experiment run `python cloud-library/benchmark/pack.py build/seek/v2bench` once. This writes one immutable raw concatenation and its index to the batch library. Local warm-read medians use five repetitions after a warmup. They exclude construction, hashing and writes. Keep both files together.
2. Pass the absolute path of a trusted GNU tar executable as the second argument to BatchServer after the fixture directory. Without this argument the server refuses SSH exec. With it the server recognizes only Doxa's two probes and tar commands for /batch, validates the full ordered manifest, maps the virtual folder to the fixture and invokes the executable directly. It never interprets incoming commands through a shell. Use GNU tar with gzip available on PATH. This measures the SSH exec stream and archive production. The test server does not exercise a remote user's shell startup files.
3. Omit pacing for latency only. To compare at 2,000,000 bytes/s per direction add the JVM option `-Dbenchmark.nanosPerByte=500`. Use 200 for 5,000,000 bytes/s. Pacing is per connection and cumulative, with the same 50 ms each way. Run all comparison modes with identical settings. Log the host echo median, successful logins, archive bytes and queue status.
4. Use the indexed benchmark with `catalogFixture=batch`, `catalogCount=500` and instrumentation argument `transferMode` set to `SFTP`, `TAR`, `TAR_GZIP` or `PACK`. Require an explicit mode match and 500 verified files. The pack is available only in this experiment. Each run uses fresh preferences and Room. The transfer timer includes capability probing and local commits. The final independent hash pass is untimed.
5. Stop the server, preserve the manifests with the results and remove the staged objects and pack. A clean run requires no fallback, one login and a successful queue release.

Use the server's `direct` port instead of `port` for the no-proxy control. For standalone throughput add `-Dbenchmark.throughput=true` and the trusted tar path. Run `io.github.fpqc.doxa.UsbThroughputBenchmark` with `usbTransport=TCP` using the `tcp` port, then `usbTransport=SSH` using `direct`. Supply the corresponding `sftpBatchPort`, the server fingerprint, `usbDigest` from the generated `digest` file, and the same private credential staging for SSH. These controls use a deterministic memory payload the same length as the 500 EPUBs. Only the SSH test authenticates. The TCP listener serves synthetic bytes exclusively on loopback. Compare payload and total durations separately. Require a matching digest and successful queue release.

The Android batch test samples thermal status every second on API 29+ and reports the time from opening the catalog editor through commit, the commit subset and library database call durations. Do not add overlapping worker durations together for parallel transfers.

## Diagnosing stalled transfers

Use `-Dbenchmark.trace=true` before the Java class or source path to report cumulative bytes read, completed writes and waiting packets once a second per direction. Match port numbers to the direct SSH port. A full queue can be normal during bursts. Look for sustained flat write counts with waiting packets. Keep the relay on dedicated platform threads for both directions.

During a transfer the Pixel test reports thread stacks and UID traffic when the verified count stays unchanged for eight seconds on API 29+. A large book or slow batch can also trigger this diagnostic. Correlate the SSH socket and consumer states with the host relay before attributing a stall. Record failed attempts and separate reconnects from clean single-login runs.

## Single-file protocol comparison

Place one ordinary file at `books/fixture.epub` under the private benchmark root. Pass `-Dbenchmark.scp=<absolute path to OpenSSH scp>` before BatchServer and supply the usual tar argument to enable the command handler. The allowlist runs only the fixed SCP source command in that directory. Nothing is extracted or saved on the phone.

Use the shared queue with the latency proxy's `port` for all runs. Follow the USB control procedure above with `UsbThroughputBenchmark`. Pass `usbBytes` (decimal file length), `usbDigest` (Base64 SHA-256 of the file), the server port and fingerprint, and one of these values for `usbTransport`.

* `SCP` runs the original SCP protocol with a default 2 MiB receive window. The client checks the single-file header, length, end status and command exit.
* `SFTP` uses JSch with four outstanding reads, as in Doxa.
* `SFTP64` changes the SFTP read queue to 64.
* `SFTP256` allows 256 outstanding reads.
* `SSH_FILE` streams the same fixture directly through an SSH exec channel into the digest sink. Enable the fixed command on the server with `-Dbenchmark.file=true`. This control reads the staged file, unlike the synthetic `SSH` control.

All file modes default to 2 MiB. Set `usbWindowMiB` to override the receive window before connecting the channel. The test checks the configured window and SFTP queue depth after connecting. For the wide-window comparison use `usbWindowMiB=16` with `SSH_FILE`, `SCP` and `SFTP256` through the same proxy.

Each session authenticates independently. Report first-to-last payload time separately from the full elapsed time including SSH connection setup. These are transport controls and do not include Doxa catalog discovery, file publication or database writes. Verify one login, exact byte count and digest, successful test and queue release, then stop the server and remove the temporary copy.

## Tap to readable on Pixel 8 Pro

Build `:app:assembleLibreDebug :app:assembleLibreDebugAndroidTest` with `-PdoxaTapBenchmark=true`. Check that both APK metadata files identify the disposable `io.github.fpqc.doxa.libre.tapbench.debug` package and its test APK. Use this flavor only for instrumentation. The fixture assumes a 1008 × 2244 portrait display and default small rows.

1. Run the indexed fixture command with `--tap small.epub medium.epub large.epub arc.epub` after the Java executable. It creates one v2 catalog under `/tap` with four rows named Small, Medium, Large and Arc. Use the same files and order on both builds.
2. Start BatchServer with the normal 50 ms each-way relay. Use one queued Pixel Test session per sample and fresh data for the disposable package only. Verify Home and the active Test user, install and verify both APKs, and stage the private password as for the batch benchmark.
3. Launch `io.github.fpqc.doxa.LibraryTapBenchmark` with `tapPort`, `sftpFingerprint`, `tapTitle` and `cold` (true or false). Both paths first discover the catalog. Cold explicitly closes the authenticated connection before tapping, preserving catalog and credentials as after idle expiry. Expect two total server logins for cold and one for warm.
4. Check the pass result, SHA-256, login count and queue outcome. Collect `library.png`, `first.png` and `page.png` from the disposable package cache and inspect the reached page. Clear that package's data and restore Home. Discard any wrong page or failed sample.
5. Time starts on touch release. The test polls for verified storage and a selected EPUB, then samples the app window for five seconds. It reports the first sample matching at least 95% of the settled page's contrasting interior pixels. A cover counts as page one. This measures first visible content, with sampling uncertainty, independently of full pagination.
