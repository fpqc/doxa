# Turn Lab

[Resident viewport](viewport.md) compares direct compositor transforms to ordinary Android View rendering on timer commands.

[Stationary frame controls](stationary.md) tests skipping the first View redraw and issuing one Compose redraw on DOWN or UP.

[Animated hints and View controls](animated-hints.md) compares first motion, opening skips and render submission order.

[CPU hint experiment](hints.md) compares DOWN, UP and both against the stock instant pager with timed taps.

[Root cause analysis](root-cause.md) separates the first movement from sustained fling jank and tests the overview geometry explanation.

[Earlier presentation and eight-page commands](timelines.md) tests Android timeline selection, immediate buffer submission and Compose behavior across consecutive steps.

[Animation Off and the Android presentation pipeline](pipeline.md) explains the CPU and display timings. Replay the scheduling experiment with **python pipeline.py --evidence**.

[Retained pager](retained.md) covers the custom Compose pager, optimized measurements, stress test and visual checks.

[Instant turns and the 17 ms layout](staging.md) compares both pager APIs with direct SubcomposeLayout and partitions the Perfetto traces.

A standalone single-module Android app, package `lab.turn`. No Doxa code or build dependency. One activity, no controls drawn over the animation. The wrapper is pinned to Gradle 9.9.4. The shared portable SDK and Gradle cache live beside the Doxa checkout.

## Review the optimized comparison

Start with the [results and caveats](retained.md#final-results), [pager implementation](src/main/java/lab/turn/RetainedPager.kt) and [benchmark harness](src/main/java/lab/turn/Main.kt). The [evidence directory](evidence/) includes all nine final benchmark batches, covering 54 measured turns. Each numbered directory contains per-turn results, app events, Android frame statistics, app-specific Perfetto exports and the run configuration.

From the turnlab directory, replay these results with Python 3.11 or later using only the standard library.

~~~sh
python retained.py --evidence
~~~

This checks all per-turn metrics against the recorded CSVs. Output columns are sample count, median, nearest-rank p95, maximum and mean. The replay requires no device, Android SDK or Perfetto installation. For an independent Android build, set ANDROID_HOME to an SDK with platform 37 and run ./gradlew assembleDebug from this directory with JDK 21 or 24. Doxa does not include the lab in its Gradle build.

The PowerShell examples throughout these notes assume the shared Windows workspace with doxa and local-tools side by side. The device queue, historical capture archives, APKs and full system traces stay local. The earlier experiments are documented in [investigation.md](investigation.md), [framework.md](framework.md) and [staging.md](staging.md).

## First experiment

Pixel 8 Pro, Test 11, 1008 × 2244, 120 Hz active mode before and after, thermal status 0. No display or battery overrides. Debug matches the variant in Doxa's #2056 comparison. APK metadata confirmed Compose Foundation, Runtime, UI and Animation 1.11.4 and Activity Compose 1.13.0. Final APK SHA-256 `93729ad3e6142d0cf3bc78f748a9251fc2628fae504a3d2d2df50e6371a19188`.

Two warmups, 1600 ms idle after the second, six timer commands at 1500 ms cadence, 700 ms FastOutSlowIn. Pager moves forward three and back three. Rectangles alternate a half-screen translation with the same easing curve. Each row below is the median of six turns in one successful queue request. Times in ms from command except for CPU and draw gap.

| Run | Launch | Entry | First Compose clock | First nonzero position | Rounded pixel | UI CPU to pixel | Observer | Draw with pixel | Middle draw gap |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| #2068 stock pager | 3.49 | 8.37 | 15.91 | 42.59 | 42.62 | 36.62 | 47.09 | 43.20 | 8.34 |
| #2069 Animatable | 3.09 | 7.39 | 13.41 | 22.31 | 30.29 | 23.39 | 29.80 | 31.09 | 8.35 |
| #2067 View | — | 1.65 | — | 14.88 | 23.08 | 6.14 | — | 23.27 | 8.34 |

Doxa Debug #2056 reported 42.05 ms to observed offset. The first isolated pager run #2065 gave 38.89 ms and the repeat #2068 gave 47.09 ms. The initial rectangle #2066 gave 27.71 ms. The initial build lacked the separate subpixel marker and scheduled the next command after launching the coroutine. The repeat scheduled relative to issuance. Historical Doxa and these short runs are descriptive, with no paired comparison or p99 estimate.

The pager reached a rounded pixel on clock three in all six #2068 turns. Median UI CPU in callbacks 1–4 including the position read was 0.93, 9.15, 8.06 and 0.49 ms. For Animatable it was 0.44, 1.56, 0.31 and 0.41 ms. The pager's second callback still yielded zero pixels. Its median cumulative wait-to-clock wall time through movement was 8.85 ms, including 5.15 ms of UI CPU during those windows. The UI thread was doing substantial work. The clock alone cannot account for the delay.

Android's framestats ring retained the last moving turn's startup in each batch. Command to frame completion / display present for that turn was 48.66 / 67.75 ms for pager, 33.70 / 61.35 for Animatable and 24.97 / 55.85 for View. These are individual frames matched by traversal time. No optical verification. #2070 used injected taps solely to verify dispatch and destinations. No human-touch data collected.

[Follow-up results](#why-the-first-two-scroll-requests-are-expensive) cover the exact Foundation path, slope control, tracing, optimized execution and direct scroll deltas.

## Run from the workspace root in PowerShell

```powershell
.\doxa\turnlab\build.ps1
python .\local-tools\adb_session.py probe
python .\local-tools\adb_session.py run turnlab .\doxa\turnlab\run.py pager --install
python .\doxa\turnlab\analyze.py 2068
```

Use the actual successful request number in the last command. Only analyze zero-exit SUCCESSFUL requests. Start on the unlocked Test launcher. Use the shared queue for every interaction. The runner closes the app after export. Subsequent runs can omit --install. Use rect or view in place of pager. Change --ms, --idle, --cadence or --count without rebuilding. Leave room for completion between commands. Use --count 1 for the best chance of retaining presentation data. For another BOM edit gradle.properties, hydrate uncached dependencies by removing --offline from build.ps1, then check the versions packaged in the APK.

```powershell
python .\local-tools\adb_session.py run lab-taps .\doxa\turnlab\run.py pager --tap --count 3
```

After the prompt, tap twice for warmup and three more times to measure. Let each animation finish. Use clean stationary taps. ACTION_UP issues the command at activity dispatch, before the pager handles release. There is no gesture classifier. Busy taps are ignored. The timer mode needs no touch.

## Reading the capture

Each build/<request> contains run.txt, events.csv and frames.txt. Records stay in fixed arrays until the batch ends. Keep batches short enough for 60,000 markers. The analyzer skips both warmups.

* ns is System.nanoTime and cpu is cumulative UI thread CPU in ns. Subtract within a turn. Wall minus CPU includes all off-CPU time. A scheduler trace is needed to split runnable delay from blocking or sleep.
* command carries uptime ms. downTime and up carry MotionEvent uptime ms. Compare these only with command's uptime value. launch is coroutine body start. entry immediately precedes the animation call.
* vsync is a one-shot Choreographer probe. clock is the actual wrapped Compose callback. Both carry the supplied frame timestamp separately from callback execution. wait → clock measures suspension until callback, offset → resume includes delivery back to the coroutine. CPU in those windows includes other main-thread work. View update can fire synchronously at zero.
* motion records the first nonzero sampled displacement as Float raw bits in pixels. offset and draw carry rounded pixels. observed is snapshotFlow delivery. draw is the window OnDraw listener sampling state during traversal. It cannot prove changed pixels reached the panel.
* done and present in the summary use FrameCompleted and DisplayPresentTime for a traversal containing the first changed rounded draw. A dash means unavailable. The ring is limited. gap and maxGap use draw timestamps 100–600 ms after command. Raw callbacks, draws and retained frame deadlines are available for further analysis.

## Why the first two scroll requests are expensive

Measured in the independent lab on the Pixel 8 Pro Test profile at 120 Hz, thermal status 0. Six turns per successful batch after two warmups, 700 ms at 1500 ms cadence unless noted. No user input during measurement. All pager endpoints checked against ±1008 px. Times below are medians in milliseconds. Do not subtract these runs from Doxa measurements to estimate application overhead.

### The boundary case in Foundation 1.11.4

Inspected the actual resolved Android AAR with `javap -c -p` on `PagerState`, `PagerStateKt` and `PagerMeasureResult`. The extracted classes.jar SHA-256 is `d046555d433f34de022e0048112669b5aac025d8279695ab08d3d5ab62a6abfa`. Disassembly retained locally in build/pager.txt.

1. `animateScrollToPage` waits for layout, resolves the target and enters a scroll mutation. The lazy scroll scope computes distance. Its animation lambda passes animated position minus consumed distance to `scrollBy` and adds the consumed float back. Tick one sets time zero.
2. `performScroll` adds the fractional accumulator, rounds to a long and retains the remainder. The early return compares the **incoming float** to 0.0001 px. A 0.31 px request passes that guard even if it rounds to zero. The pager can report consumption of 0.31 px without a change in its public position.
3. `copyWithScrollDeltaWithoutRemeasure` requires strict clearance at both visible edges. With one full-width page exactly flush, minimum clearance is zero. For the zero integer delta the test becomes 0 > 0 and fails. The fallback applies the integer scroll delta and calls `forceRemeasure`. The next whole pixel also changes which pages intersect the viewport. This can require lazy composition. Farther inside, a small delta can copy the layout result, apply it and invalidate placement without a new measurement.
4. This is an explanation for this geometry. A blanket early return could affect accumulated input, direction state, cache updates or other layouts. No Foundation defect or safe general patch is established.

### Easing and probes

| Run | CPU tick 2 / 3 | First rounded tick | First rounded position | Observer | Moving draw |
|---|---:|---:|---:|---:|---:|
| Debug default #2072 | 6.61 / 11.34 | 3 | 41.87 | 46.96 | 42.32 |
| Same APK linear #2073 | 14.62 / 0.47 | 2 | 35.97 | 40.93 | 36.88 |
| Debug default repeat #2079 | 9.27 / 6.52 | 3 | 39.77 | 45.53 | 40.20 |
| Same APK below 0.5 px held at zero #2078 | 0.55 / 15.57 | 3 | 44.07 | 49.50 | 44.96 |
| R8 default #2081 | 3.18 / 4.75 | 3 | 27.26 | 33.00 | 28.23 |
| Same R8 APK below 0.5 px held at zero #2085 | 0.33 / 5.78 | 3 | 32.03 | 35.94 | 32.66 |

Linear moved on tick two on all six turns. It removed the *second* costly pass, changing the feel of the animation. The threshold control preserved the later easing and removed the early zero-pixel pass. It did not improve median moving draw. Neither is a recommended product change.

In Debug, disabling snapshotFlow alone (#2077) gave 37.70 ms to moving draw and 7.33 / 8.16 ms callback CPU. Removing the observer and callback position reads (#2075) gave 37.39 and 7.21 / 5.66 ms. Removing the wrapper and one-shot Choreographer probe too (#2076) gave 38.44 ms to draw. Probing can cost several ms, especially before entry. The early CPU spike survives removing the reads. The bare run still samples position in OnDraw. These small batches cannot separate a sub-millisecond wrapper effect from variance.

### Trace evidence

In Debug #2074 and R8 #2082 every second tick requested 0.305–0.336 px, reported zero movement and nested AndroidOwner:measureAndLayout. Every third tick moved and nested layout again. Neither tick one nor four needed layout inside the callback. In R8 the median nested layout wall times were 2.58 and 4.44 ms. There was no nested Compose:recompose on tick two. On tick three only turns 3 and 6 showed nested composition and apply work, with 11.53 and 9.52 ms total layout. These were the first turns in each direction. Cache keep-around slices on tick two were at most 0.13 ms. No named lazy prefetch slice completed inside the command-to-draw windows. Snapshot observer delivery is later and not a timestamp for motion. Trace sections do not separately price every snapshot read/write.

R8 #2082 tick two ran on CPUs 0–2 at reported 610–820 MHz, 0.87–1.42 ms since their last idle exit, with no scheduler switch out during the callback. Tick three had up to 0.87 ms runnable delay and no observed blocking. JIT compilation overlapped some command-to-draw windows but none on turns 4–7, including the costly reversal. The scheduler and ART can amplify timings. Trace overhead and frequency changes preclude assigning precise causal shares. In untraced #2081 the cumulative waits for the clock through movement took 11.24 ms wall, including 2.65 ms main CPU. The clock does contribute latency. The synchronous layout work is distinct.

### Isolating scroll consumption

R8 #2087 called scrollBy directly in a pager scroll mutation. The final fractional delta left a remainder, so two of six subsequent boundary requests moved a pixel. In #2088 the sequence cancels that residual. All six trials agreed, including reverse movement. No animation, frame-clock callback, observer or draw between these synchronous operations. Read this as a mechanism test only. The operations are ordered and frequencies change, so the timing ratio is not an isolated speedup.

| Absolute request, in order | Absolute position | Median scrollBy CPU ms | Nested layout |
|---|---:|---:|---|
| 0 | 0 | 0.187 | none |
| 0.31 | 0 | 3.078 | 6/6 |
| 0.69 | 1 | 7.891 | 6/6 |
| 1 | 2 | 0.200 | none |
| 0.31 | 2 | 0.044 | none |
| Undo last 0.31 | 2 | 0.041 | none |

The position stays fixed during the first 0.31 even though consumption is nonzero. The later 0.69 crosses the boundary. Here composition was nested on that crossing in all six cases. This isolates the zero-pixel layout to a fractional scroll at a settled edge. A full animation or Doxa renderer is unnecessary. Debug magnifies the cost, and a second pass to admit a neighbor still remains when the first is avoided.

### Process, idle, pacing and presentation

R8 used a non-debuggable, shell-profileable build signed locally with the lab debug key. R8 mapping and the packaged manifest were checked. The dependency versions in the APK match the original study. Changing build mode also changes debuggability, ART behavior and code generation. These comparisons cannot isolate R8 alone.

* Cold launch is separate from a cold turn. In #2088 Android reported a COLD launch taking 123 ms. The first turn begins roughly one second after content setup. The first turns of fresh processes in #2079 and #2081 drew at 55.52 and 28.85 ms respectively. They are individual observations excluded from the warmed summaries.
* In R8 #2083 with 100 ms initial idle and 850 ms cadence, callbacks two and three cost 2.88 and 4.32 ms, first draw 29.32 ms. In #2084 with 8000 ms initial idle and 8700 ms cadence, the same values were 3.46, 4.97 and 30.18 ms. CPU through draw was 15.06 vs 19.23 ms. The work persists after warmup. Longer idle may amplify CPU cost, but neither condition eliminates the layout or shows a large median draw difference.
* Median middle draw intervals were 8.36 ms Debug #2079 and 8.33 ms R8 #2081. The last retained moving frame completed / presented at 50.50 / 72.13 ms in Debug and 38.71 / 62.05 ms in R8. Each is one frame. In traced R8 #2082 the last moving frame queued sync at 35.78 ms, RenderThread DrawFrames lasted 1.78 ms, GPU and frame completion were 43.75 ms, and DisplayPresentTime was 60.69 ms. These are Android frame timestamps. They do not isolate SurfaceFlinger processing, panel latency or the full distribution.
* No p99, human-touch or overview conclusion. There is no calibrated estimate of Doxa's incremental overhead. The application controls easing, how it issues scroll requests and its own page work. No tested change to easing preserved the original curve and reliably improved startup. The [next comparison](#incoming-page-already-composed-and-measured) isolates the first pixel with the incoming neighbor ready.

### Reproduce

Use the shared runner and unlocked Pixel Test launcher as above. Install when switching APKs. Build release only when needed. The default build remains incremental Debug. Release exports compressed timing rows to a dedicated log tag after measurement. The runner verifies the installed APK hash, record integrity, profile, final pager positions, thermal status and display mode. The original callback and direct-delta captures through #2089 used no refresh override. Discard failed requests, including #2080 (export parsing) and #2086 (60 Hz at exit).

```powershell
.\doxa\turnlab\build.ps1
python .\local-tools\adb_session.py run lab-base .\doxa\turnlab\run.py pager --install
python .\local-tools\adb_session.py run lab-linear .\doxa\turnlab\run.py pager --curve linear
.\doxa\turnlab\build.ps1 assembleRelease
python .\local-tools\adb_session.py run lab-r8 .\doxa\turnlab\run.py pager --install --release
python .\local-tools\adb_session.py run lab-path .\doxa\turnlab\run.py pager --release --trace
python .\local-tools\adb_session.py run lab-direct .\doxa\turnlab\run.py pager --release --direct --trace
python .\doxa\turnlab\analyze.py 2079 2081 2088
python .\doxa\turnlab\ticks.py 2082
```

Use --probe noObserver, clock or bare for the three controls and --curve threshold for the half-pixel gate. Use --warmups on analyze.py to include turns 1 and 2 in its output and summary. Only run ticks.py on traced pager captures. Trace markers cost extra, so compare latency using the untraced runs. The first requested marker in a clock interval is the magnitude of the easing target in pixels. Additional evaluations can be for velocity. This is not a direct read of scrollBy input. Direct runs log signed delta and consumed float bits instead. Trace scheduling windows approximate command and draw by aligning the first tick with its app timestamp. Runnable time uses wake and context-switch events. JIT overlap is compiler slice wall time, not main-thread execution. CPU frequency events are reported values, not instruction counts. Nested timings overlap.

The final Debug confirmation #2089 measured 8.99 / 7.06 ms on ticks two and three, with a 38.90 ms moving draw. The Debug lab remains installed. The Test launcher was restored.

## Incoming page already composed and measured

Pixel 8 Pro Test, 120 Hz, thermal status 0, Foundation 1.11.4. In each untraced comparison the same APK and process ran two warmups, then four six-turn blocks in stock / prepared / prepared / stock order. Each block went three pages forward and three back at 1500 ms cadence. The first turn reverses the last warmup. We measured 12 turns per condition. For the paired runs the runner held the Test minimum refresh rate at 120 Hz and restored its original value on exit. The first Debug readiness trace #2092 passed at 120 Hz without an override. Failed requests #2091 (starting activity) and #2093 (60 Hz at exit) were excluded.

**What was prepared.** The pager window stayed at its default in both conditions. After the previous turn finished, the lab waited 100 ms, then asked Foundation's internal prefetch state to precompose and premeasure exactly the next target using its pager constraints. The lab knows the future direction. This is a mechanism test, not a suggested reader API. Both conditions have identical page probes. A remembered token identifies a particular page instance. Its measurement marker follows full-size measurement. Its placement marker verifies that the same instance entered the viewport inside the crossing call. A prefetch completion callback alone does not establish reuse.

### Isolated first pixel

The direct sequence is unchanged from #2088. The 0.31 px step rounds to zero and the following 0.69 px completes the first pixel. Median UI CPU in ms inside scrollBy, excluding the subsequent position read.

| Build | 0.31 stock / prepared | First pixel stock / prepared | Next pixel stock / prepared |
|---|---:|---:|---:|
| Debug #2094 | 8.35 / 9.37 | 11.54 / 4.77 | 0.38 / 0.42 |
| R8 #2096 | 2.86 / 2.83 | 7.69 / 3.32 | 0.15 / 0.29 |

In both builds, all 12 stock crossings measured the destination during the call and all 12 prepared crossings placed the previously measured instance with no new page measurement. No unrelated page measurements occurred in those calls. Preparation completed a median 1.36–1.38 seconds before the direct command. The UI thread used a median 10.40 ms Debug and 3.60 ms R8 between the preparation request and completion, including any other work on the thread. Moving work off the critical path does not imply less total work.

The separate prepared-only traces #2092 Debug and #2098 R8 showed layout on both steps in all six trials per build, with no nested Compose:recompose or applyChanges. In R8 the median nested measureAndLayout wall time for the first whole pixel was 3.96 ms. The pager still has to update the visible layout and place the new page even when the child can reuse its measurement. That residual includes pager bookkeeping and instrumentation and cannot be assigned entirely to placement.

### Consecutive 700 ms animations

| Build and route | Stock already measured | First moving callback CPU, stock / prepared | First moving draw from command, stock / prepared |
|---|---:|---:|---:|
| Debug #2095, all | 8/12 | 7.81 / 6.17 | 41.12 / 37.52 |
| Debug, reversal | 0/4 | 10.79 / 6.65 | 44.05 / 35.84 |
| Debug, continuing | 8/8 | 6.83 / 6.07 | 39.67 / 38.24 |
| R8 #2097, all | 8/12 | 4.51 / 4.42 | 33.80 / 31.97 |
| R8, reversal | 0/4 | 10.17 / 4.65 | 38.81 / 31.66 |
| R8, continuing | 8/8 | 3.95 / 3.90 | 33.37 / 31.97 |

These medians in ms use the callback containing the first rounded movement, including its position read. Draw is the first traversal sampling that movement. All prepared turns reused the measured destination. Stock had already prepared every continuing destination, but needed a new measurement on every reversal. Idle preparation on reversals cost a median 14.33 ms Debug and 8.44 ms R8 of UI thread CPU over the request window. Only four reversals per condition, so the timing differences are descriptive.

The median middle draw gaps stayed about 8.3 ms in all conditions. No matched presentation or tail-jank conclusion follows from this sample. Anticipating reversal is the only case here with clear new work to avoid. These results do not establish whether retaining a second neighbor helps an application with real pages. No Doxa changes.

### Repeat the comparison

From the workspace root, use the shared runner with Test active and unlocked. The runner accepts the Test launcher or Chrome and verifies the same foreground activity after cleanup. Use the actual successful request IDs for analysis.

```powershell
.\doxa\turnlab\build.ps1 assembleRelease
python .\local-tools\adb_session.py run lab-cross-debug .\doxa\turnlab\run.py pager --neighbor paired --direct --count 24 --install
python .\local-tools\adb_session.py run lab-turn-debug .\doxa\turnlab\run.py pager --neighbor paired --count 24
python .\local-tools\adb_session.py run lab-cross-r8 .\doxa\turnlab\run.py pager --neighbor paired --direct --count 24 --release --install
python .\local-tools\adb_session.py run lab-turn-r8 .\doxa\turnlab\run.py pager --neighbor paired --count 24 --release
python .\local-tools\adb_session.py run lab-ready-r8 .\doxa\turnlab\run.py pager --neighbor ready --direct --trace --release
python .\doxa\turnlab\neighbors.py 2094 2095 2096 2097
python .\doxa\turnlab\ticks.py 2098
```

Use --neighbor stock or ready for one condition. The paired sequence needs --count 24 for balance. The default off keeps the usual solid-color pages. In neighbors.py, old means a previous measurement of the exact token subsequently placed. fresh counts target measurements inside the crossing, extra counts other page measurements and placedInside checks the placement timing. Use --detail for individual rows.

## Moving prepared pages without scrolling the pager (#2101–2117)

The practical candidate is a draw-only turn with a clock tied to expected display time. Premeasuring alone left work at the visibility boundary. Keeping three page slots fixed avoids asking the lazy pager to cross that boundary during motion. Starting the curve at the command also avoids spending initial frames at or near zero progress.

### Pixel 8 Pro injected taps

Test user 11, 1008 × 2244, 120 Hz, thermal status 0 at setup. Two warmups followed by 12 turns per run, three forward and three backward twice. The optimized build uses R8 and is non-debuggable and profileable. Its order was pager, strip, strip, pager with a separate visual check between pairs. Debug ran strip then pager. Each comparison uses the same APK within a build type.

Values in ms are pooled per-turn medians except for the p90 column and deadline counts. Time starts at the injected ACTION_UP timestamp. The activity issues the command before child dispatch, so this bypasses any reader gesture recognition. Thresholds refer to the first Android-reported presentation with at least that many pixels of travel. CPU is main-thread time from command to the first moving traversal sample.

| Build and path | Requests | 1 px | 1 px p90 | 8 px | 100 px | CPU | Late first moving frames |
|---|---|---:|---:|---:|---:|---:|---:|
| R8 stock | 2111, 2115 | 66.83 | 73.74 | 90.67 | 175.33 | 13.68 | 8/24 |
| R8 strip | 2112, 2114 | 46.19 | 50.11 | 52.98 | 136.29 | 2.98 | 0/24 |
| Debug stock | 2117 | 73.08 | 82.47 | 95.83 | 179.08 | 24.36 | 5/12 |
| Debug strip | 2116 | 51.59 | 56.58 | 55.92 | 139.94 | 4.93 | 0/12 |

From command alone, first movement took 57.52 vs 38.11 ms in R8 and 58.82 vs 39.67 ms in Debug. Median middle presentation gaps stayed 8.33–8.34 ms with no gaps over 12 ms in the sampled middle windows of these tap runs. All 72 turns reached the signed full-width endpoint in the app. One unmatched traversal in #2117 was at 633 ms and 1001 px, after all thresholds. These small samples cannot characterize rare hitches or physical touch latency.

### What changed the result

Programmatic controls used the same 700 ms FastOutSlowIn full-width motion, two warmups, 1600 ms idle and 1500 ms cadence. Times below start at the command. Compare within each group of builds. The initial Debug stock capture lost two starts to the frame ring and polling was tightened for subsequent runs.

| Request | Build and path | 1 px | 8 px | 100 px | Late first moving frames |
|---|---|---:|---:|---:|---:|
| 2101 | Debug stock | 62.08 | 82.32 | 165.69 | 7/10 |
| 2102 | Debug fixed slots, Animatable | 56.61 | 81.53 | 164.87 | 0/12 |
| 2103 | R8 stock | 62.40 | 86.54 | 169.57 | 9/12 |
| 2104 | R8 fixed slots, Animatable | 54.10 | 79.19 | 162.44 | 0/12 |
| 2105 | R8 fixed slots, frame start clock | 56.23 | 88.66 | 172.91 | 0/12 |
| 2108 | R8 stock | 59.43 | 84.06 | 167.16 | 8/12 |
| 2107 | R8 pager scrollBy, predicted | 46.51 | 54.91 | 129.74 | 10/12 |
| 2106 | R8 fixed slots, predicted | 47.03 | 54.96 | 138.74 | 0/12 |
| 2110 | R8 stock | 62.83 | 87.83 | 171.16 | 9/12 |
| 2109 | R8 strip, predicted | 42.10 | 42.23 | 125.68 | 2/12 |

Fixed slots removed most deadline pressure but only modestly advanced onset. Driving the pager with expected display time advanced progress while leaving first-frame misses and 16 middle gaps over 12 ms in #2107. Combining prepared layers with direct draw invalidation gave the best observed onset. The final timer pair each had two middle gaps over 12 ms. Changes include dispatch, clock and drawing strategy, so differences between builds cannot be attributed exclusively to one operation.

Main.timeline samples Android 13+ preferred expected presentation time relative to the command. It clamps progress monotonically and applies the same easing. Strip.kt translates recorded Compose layers together at integer pixel offsets and invalidates only drawing during movement. The distant slot is rebound after settling. The first R8 step is typically 7 px versus 1 px for stock. Median R8 app-side completion was 673 vs 707 ms because the last frame is prepared ahead of display. Some of the latency gain comes from shifting the animation timeline. The choreography differs even with identical nominal duration and easing.

In #2113 the slowed strip showed exactly one color boundary on every sampled middle row and the expected solid destination in four settled captures, excluding 180 px at top and bottom. This cannot rule out transient artifacts between samples. The lab has no curl, text or interactive pages.

### Reproduction

From the workspace root, use the shared queue with Test unlocked. Accept only successful requests with zero exit. Replace example IDs with the successful capture numbers.

~~~powershell
.\doxa\turnlab\build.ps1 assembleRelease
python .\local-tools\adb_session.py run pager-r8 .\doxa\turnlab\run.py pager --frames --inject --probe bare --count 12 --release --install
python .\local-tools\adb_session.py run strip-r8 .\doxa\turnlab\run.py strip --predict --frames --inject --probe bare --count 12 --release
python .\local-tools\adb_session.py run strip-debug .\doxa\turnlab\run.py strip --predict --frames --inject --probe bare --count 12 --install
python .\local-tools\adb_session.py run pager-debug .\doxa\turnlab\run.py pager --frames --inject --probe bare --count 12
python .\doxa\turnlab\present.py 2111 2112 2114 2115 2116 2117
Set-Location doxa/turnlab
python build/compare.py 2111,2115 2112,2114 2116 2117
~~~

Omit --inject for timer turns. The bare probe omits the snapshot observer and wrapped frame clock. present.py joins draw samples within PerformTraversalsStart through SyncQueued to Android frame statistics deduplicated by vsync ID. It uses layer offsets where recorded and requires a plausible DisplayPresentTime. Late means FrameCompleted exceeded FrameDeadline. The middle window covers draws 100–600 ms from command. Release-to-command has millisecond resolution. These are Android timestamps, without optical verification.

### Reader proposal

Prototype only recognized edge taps in Debug. Keep live pager state stable during motion, draw the prepared pages through the existing visual transforms and commit the destination once at a verified handoff. Fall back when layers are stale or missing. Respect animation scale, disabled motion and older Android versions. Test reversals, cancellation, rapid input, memory, RTL, two-page mode, accessibility, drag, zoom, selection, annotations, links and overview. Compare real pages and handoff frames in every existing animation mode before considering production or upstream changes.

## Instant turns and 400 ms handoff

See [the controlled investigation](investigation.md) for the no-animation controls, Perfetto SQL, paired input test, presentation results and reproduction commands. The 700 ms studies above remain separate.

[Compose version and caching study](framework.md) compares instant turns on Foundation 1.11.4 and 1.13.1 using a private SDK and the same lab source.
