# Instant replacement and the last moving frame

Pixel 8 Pro Test 11, 1008 × 2244, 120 Hz, thermal 0 at both checks, standalone Debug throughout. Only the lab package was installed. Each request checked the installed hash, UI, process, destinations and Test profile and restored the previous refresh minimum and launcher. Results below are zero-exit SUCCESSFUL requests. Six measured commands per run after two warmups unless specified, three forward then three back, same blue and gold pages. Separate processes. Descriptive medians in ms. A command is issued at Activity UP before child UP dispatch or by a timer. There is no reader gesture recognizer.

## What the historical Off result means

Replaying the saved frame dumps with history.py gives 31.54 ms and 24/24 late for Doxa Fast #1958 and 31.11 ms and 24/24 for Episteme #1974. See ../build/fast/{edge.py,edge1958-*.txt,trace1959.log,cleanScreen.kt,baseTurn.kt} and ../doxa/benchmarks.md. Doxa used War and Peace p172/2097, six warmups, four reset batches of alternating taps with .95 s sleeps, dumps after pairs. Split on gaps over 100 ms and take the last two starts per pair. This measures intended vsync to completion of the first recorded frame. It does not locate input, the first changed draw or display. The saved reader source uses scrollToPage under the disabled-motion branch inside the browse/speech turn logic. Enabled motion takes a different path. #1959 reported 12–15 ms layout on three jumps with real text. No claim of byte identity between that later source snapshot and the historical APK.

## 1. Can a single change be expensive without touch or animation?

Timer, 1500 ms cadence, 1600 ms after the second warmup. No trace. A View invalidates and paints a solid color, a Compose drawBehind reads a state value only at draw, or a pager jumps one page with one neighbor on either side.

| Request | Change CPU | CPU to draw | Draw | GPU complete | Late |
|---|---:|---:|---:|---:|---:|
| 2174 View | 0.97 | 4.18 | 7.37 | 16.23 | 0/6 |
| 2175 Compose draw | 2.91 | 9.14 | 12.48 | 20.29 | 1/6 |
| 2176 scrollToPage | 23.10 | 26.82 | 30.15 | 34.17 | 6/6 |

The large step already occurs before traversal. All 18 draws matched one submitted frame each. None had a usable gfxinfo presentation stamp. This motivated the FrameTimeline joins below. The View and Compose controls also log the paint itself after the traversal sample. The pager may reuse an existing display list without a new onDraw for its target.

## 2. Where did the time go?

Injected taps with Perfetto. UP is the delay from the millisecond MotionEvent time to Activity receipt. Remaining columns start at command except CPU, RT and total. Change CPU encloses the entire suspending scrollToPage call or just updateCurrentPage inside the acquired lock. RT is the duration of DrawFrames for the associated vsync. Queue is the first execution of a Handler post after the busy flag clears. It tests queue service, not a real second gesture.

| Request | UP | Change CPU | Queue | Draw | RT | GPU done | Display | UP timestamp to display | Late |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 2179 View | 11.60 | 0.90 | 7.86 | 6.98 | 1.83 | 14.30 | 36.75 | 49.87 | 0 |
| 2178 Compose draw | 13.66 | 2.34 | 8.35 | 8.86 | 1.54 | 18.21 | 39.25 | 53.30 | 0 |
| 2177 scrollToPage | 20.45 | 17.17 | 24.25 | 22.69 | 1.18 | 27.30 | 46.59 | 66.21 | 4 |
| 2183 three slots | 12.24 | 2.50 | 13.70 | 12.03 | 1.45 | 15.92 | 41.10 | 53.06 | 0 |
| 2181 locked update | 16.89 | 13.08 | 22.58 | 20.99 | 1.28 | 25.21 | 46.12 | 63.28 | 4 |
| 2182 locked, all present | 20.27 | 7.55 | 16.98 | 15.23 | 1.55 | 20.41 | 43.39 | 63.60 | 1 |

First three rows share the timer APK (21 pages), last three share a second APK (six logical pages, same travel, enough for a full neighbor on either side). The strip uses three cyclic slots. #2180 untraced injected scrollToPage drew at 23.96 vs 22.69 traced, CPU 23.03 vs 21.85. Its release to command was shorter and all six were late. Short separate runs cannot price trace overhead precisely. Traced regular UP receipt to recognition was 0.18–0.39 ms across condition medians. Android injection assigned the same time to DOWN and UP. DOWN dispatch alone lasted 11.88 ms for #2177 vs 2.32 for #2179. Human finger dwell can hide this cost.

Representative #2177 commands ranked by command-to-display, using the lower middle trial. UP precedes command. All other times start there except RT duration and scheduler totals.

| Turn | UP delay | Mutation start → return | Running / runnable | Traversal | RT duration | GPU done | Display |
|---|---:|---:|---:|---:|---:|---:|---:|
| 7 fast | 21.82 | 0.79 → 14.98 | 18.10 / 0.12 | 18.11 | 0.94 | 21.93 | 40.67 |
| 3 middle | 21.30 | 1.89 → 20.32 | 23.45 / 0.36 | 23.65 | 2.33 | 28.73 | 46.02 |
| 4 slow | 16.64 | 2.79 → 22.57 | 25.44 / 0.27 | 25.57 | 2.06 | 30.27 | 54.41 |

No observed sleep or uninterruptible blocking between command and first changed draw in #2177. Turn 3 resynced after missing the earlier intended frame while still processing the command. Layout nested inside the jump took 13.98 ms, including 3.90 ms Compose recomposition and 1.29 ms applying changes. The new page was the far neighbor. Its child measurement markers were only 0.12 ms apart. GPU completion preceded display by 17.29 ms. The slowest display had a 24.13 ms post-GPU interval. These intervals include display scheduling and buffering. They do not measure GPU execution or exclusive SurfaceFlinger CPU. The View also had a median 22.67 ms after GPU completion.

In #2181 vs #2182 changing only beyondViewportPageCount from 1 to 5 kept all six pages present. New instances fell from one per turn to zero, nested layout from 12.96 to 6.93 ms, nested recompose/apply from 4.59/1.70 to zero. That identifies a contribution from lazy page turnover, including Compose work for an empty Box. Substantial forced layout remains. The enlarged window also changes placement work. Total injected latency barely changed. This does not support caching a whole book. Running speeds varied, with mutation entry on different cores at 402–1098 MHz in #2177. Fast and slow turns both migrated. No concurrent JIT compilation starting inside five of six command-to-draw windows, including the slowest. No main-thread binder stall evident. Scheduling and clock rates can amplify cost, but neither waiting for a wakeup nor a cold CPU alone explains the nested work.


## 3. Does the handoff hitch interrupt motion?

400 ms FastOutSlowIn, 1008 px, same six-page APK, two warmups, three forward and three back. The pager has one extra page each side. The stationary variant acquires scroll, sets the target, translates the recorded page layers together with the physical pager still, resets virtual translation and synchronously commits inside the lock. The strip has no pager. Both use the same expected presentation clock relative to command. Stock uses animateScrollToPage with a forwarding frame clock. All use immediate main dispatch for launch. The timeline and first step intentionally differ from stock. This is a mechanism test with flat colors, no curl or reader observers.

| Traced request | Entry | First nonzero | Draw | CPU to draw | First step px | Display 1 / 8 / 100 px | Full width | Available / queue | Late first / after full |
|---|---:|---:|---:|---:|---:|---|---:|---|---|
| 2191 stock | 1.86 | 29.36 | 30.12 | 23.61 | 1 | 57.20 / 68.96 / 118.91 | 437.91 (5) | 414.14 / 415.25 | 5 / 0 |
| 2189 stationary | 1.33 | 11.14 | 11.52 | 9.62 | 28 | 41.47 / 41.47 / 76.34 | 392.99 | 382.87 / 386.00 | 0 / 4 |
| 2190 strip | 1.62 | 9.84 | 10.22 | 5.88 | 25.5 | 39.55 / 39.55 / 77.68 | 394.43 | 372.33 / 376.04 | 0 / 0 |

Stock moved one rounded pixel on tick two in all six turns. The 700 ms fractional zero-pixel pass from the historical experiment is unnecessary to reproduce startup delay. Nested layout ran on every crossing. Reversals 3 and 6 spent 13.04 and 16.04 ms in layout including fresh composition. Continuing turns took 5.16–6.90 ms with no composition there. Earlier page tokens show reuse. Scheduler sleep through moving draw was 3.14–8.64 ms and runnable delay 0.25–2.40 ms. A clock wait plus synchronous pager work explains this sample better than either alone. The first moving draw occurred later than for the instant jump even though both have some of the same layout work.

Stationary commit cost 11.32 ms UI CPU. Nested layout took 10.68 ms including 3.70 ms recompose and 1.68 ms apply. In turn 3 the new neighbor was created at 375.65, measured at 378.72–378.81, placed at 380.55, update returned at 380.99, lock returned at 381.21 and settledPage was verified at 381.50. The traversal started at 381.67. The incoming slot had drawn centered already. In the median, traversal followed update return by 0.66 ms. Here the update runs **inside** the handoff frame, unlike a dispatch delay before that frame. Settled is a post-return read, not the exact internal publication timestamp. The background neighbor may reuse or defer recording. A placement marker does not imply that a new buffer was submitted for that page.

No measured gap over 12 ms between consecutive changing presentations during motion. In #2189 all six showed 1007 → 1008 at normal cadence, median 8.39 ms. The four deadline misses redrew the same endpoint. Two of those repeated endpoints followed a gap of about 16.7 ms. The final repeated buffer of turn 8 lacked presentation time. Neither delay establishes visible stutter on these solid pages. The real reader can still change shading or content at handoff, or delay new input.

Untraced reverse order #2192 stock, #2193 strip, #2194 stationary gave first presentation 52.38, 38.72, 39.78 and 100 px at 118.48, 76.73, 77.77 ms. First misses 4, 1, 0. Only the stationary case had later misses, both after full width, with 11.03 ms commit CPU. Each untraced run lacked the final six presentation stamps, so only five full-width times per condition. The ordering persists with tracing off. Differences of several ms and individual misses are sensitive to the run. No p99 estimate.

Discard #2184 because its visibility test could drop an incoming slot when displacement rounded to full width. #2185–86 are preliminary. #2188 verified the correction in four slowed turns. Each middle screenshot showed one boundary, all four endpoints the correct solid color. Near captures were already solid and cannot date the last pixel. #2189 records the incoming draw translation before and after physical commit. Check these markers along with the traversal sample in check.py. No optical validation. #2187 failed argument validation and produced no measurement.

## 4. Does removing pager touch processing solve startup?

#2195 kept the exact same scrollToPage command, APK and process. On one warmup and six measured turns the Activity consumed both events without forwarding them to the content. On the others it forwarded both normally. Assignment inverted on the second route, matching direction and position. A lab-only intervention that would disable drag and other interactions in a reader.

| Input path | UP to Activity | Change CPU | Draw | Command to display | UP to display | Late |
|---|---:|---:|---:|---:|---:|---:|
| Forward | 19.38 | 17.71 | 23.63 | 48.40 | 67.94 | 5/6 |
| Consume | 12.46 | 20.50 | 25.61 | 51.07 | 64.82 | 5/6 |

Touch work matters to the injected measurement. Bypassing it did not reliably solve startup. Four of six matched positions presented sooner from UP, two later. No evidence of a universal 7 ms gain or of a specific frequency policy causing the offsetting CPU difference.

#2196 moves the Compose solid color read into composition. The mutation cost 1.72 ms CPU. Recomposition and applying changes took 2.12 and 0.92 ms within the pre-draw interval. Draw at 13.24, paint 14.18, GPU 22.06, display 40.00, UP to display 53.78, two late frames. No nested pager layout. Compare descriptively to #2178, a separate build. Simple recomposition adds work, but that is insufficient to explain the large synchronous pager cost.

#2197 timer-only scrollToPage on the same six-page APK and Perfetto configuration removed the input path. Command to coroutine 2.21, jump entered 2.51, returned 25.59, traversal 27.34, draw 27.46, GPU 31.69 and display 50.25 ms. Five of six late. Main CPU through draw 26.66 ms. No sleep or D-state in that interval, 0–1.43 ms runnable delay. Nested layout 18.95 ms, including 5.93 ms recompose and 1.89 ms apply. The sixth measured turn stayed on CPU 8 with zero observed runnable delay and still spent 16.27 ms in layout. A different core or frequency might change its cost. No affinity or governor experiments. The data identify the expensive operation, not individual instructions within Foundation.

For perspective, even #2179's View spent 22.67 ms from GPU completion to display. All six display frames were on time relative to the linked SurfaceFlinger prediction (within 1.2 ms). The display timeline itself spanned a median 16.32 ms. This is evidence of scheduled pipeline latency at 120 Hz. It does not establish a hardware minimum. The 8.33 ms refresh period, roughly 16.6 ms app frame budget and input-to-display time are distinct.

## Decision and falsifiers

The results favor two separable costs. The pager synchronously updates its layout on an instant jump, on the first animated crossing and on a stationary handoff. New lazy content can make it worse. Stock animation also starts at zero and waits for another tick. Display scheduling remains substantial even with neither. This explains why counting misses, eliminating wrapper recomposition or making commit cheaper can give a misleading impression of responsiveness. It does not establish the source of repeated real-world fling stutter.

Do not change Doxa on this evidence. The next discriminating test in the reader would match **actual visible content** at the last curl frames and immediately after commit, and time a second recognized command near that boundary. If curl geometry, shadows, text or focus still change across a late commit, or the next command queues behind it, the flat-color conclusion does not transfer. If a reader trace shows little synchronous pager layout, investigate what actually occupies that interval before considering pager replacement. If a plain View presents materially earlier under a different input source, revise the estimate of the shared latency. No production, optical, fast-reversal, battery or tail-latency claim.

## Reproduction and interpretation

From the workspace root, start with Test unlocked on the launcher. Use separate shared queue requests. Run build.ps1 once and use --install on the first measurement. Example commands follow.

~~~powershell
.\doxa\turnlab\build.ps1
python .\local-tools\adb_session.py probe
python .\local-tools\adb_session.py run lab-turn .\doxa\turnlab\run.py view --ms 0 --frames --probe bare --install
python .\local-tools\adb_session.py run lab-turn .\doxa\turnlab\run.py pager --ms 0 --frames --probe bare --perfetto
python .\local-tools\adb_session.py run lab-turn .\doxa\turnlab\run.py pager --ms 0 --frames --probe bare --perfetto --inject --count 12 --paired-touch
python .\local-tools\adb_session.py run lab-turn .\doxa\turnlab\run.py commit --ms 400 --frames --probe bare --perfetto --inject
Set-Location doxa/turnlab
python history.py
python path.py 2177 2189 2190 2191 2195 2197
python summary.py 2189 2190 2191 2195
python parts.py 2177 2189 2197
python check.py 2189 2190 2191
~~~

Use actual zero-exit SUCCESSFUL IDs. In the 0 ms controls use solid with or without --curve compose, commit with --window 1 or 5, or strip --predict. For animated comparisons use pager, commit or strip --predict at 400 ms. Omit --perfetto for the untraced group. The visual check uses commit --visual --ms 5000 --cadence 6500 --count 2 --probe bare. Timer launch delay increased from one to eight seconds in the six-page APK for trace setup. Injected runs use shell taps and sleeps, not an exact metronome. The traced taps use the right coordinate throughout, the untraced taps vary side. Direction always comes from command index. These pages have no edge classifier.

Use the local Perfetto v59.1 Windows prebuilt. lab.pbtxt selects sources confirmed by the queued capability read. The historical fast scripts and ticks.py use filtered atrace text. Here the foreground pipeline carries base64 because the queue normalizes newlines. display.sql joins app vsync → display token → end of actual display frame, converting trace timestamps to monotonic time. The linked display prediction is sf_expected. The app prediction is a separate column. Where both sources were valid in #2189–91, FrameTimeline and gfxinfo display times agreed within 0.01 ms. No substituted completion times. One last submission per traced animated run lacked a display time. Deadlines compare FrameCompleted to FrameDeadline for submissions within one second. Very late work beyond that window is not counted.

path.py derives path.csv and the three SQL exports. Read stages.csv for command-to-first-changed-draw thread states, detail.csv for relative trace slices including RenderThread, fence waits, JIT and CPU frequency, and display.csv for frame IDs. Trace timestamps are near the event array timestamps. CPU clocks and scheduler running spans differ slightly. Durations of nested slices overlap. Lab trace events are short TL markers keyed by run and command. No synchronous trace span crosses suspension. Before #2195, the DOWN marker carries the previous ID. Match DOWN by time and the following UP. Native dispatch slices surround child handling. Changes to observers are deliberately minimized. The bare lab probe omits snapshotFlow, but the 400 ms stock path wraps the clock and samples position. The settled check, traversal sample, work posted after unlock and incoming draw each measure different things. The app cannot see physical pixels or infer human reaction time.
