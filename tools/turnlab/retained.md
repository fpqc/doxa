# Retained pager in Turn Lab

## Design

RetainedPager.kt accepts ordinary Compose page content and absolute navigation requests on the main thread. The six-page test route starts at page 1. At most four full-size slots live under a clipped Box. Each slot has its own observable identity, keyed content and recorded graphics layer. The surrounding Compose layout leaves the children at a fixed origin. A DrawModifierNode translates the incoming and outgoing layers in integer pixels. The current position is a plain field. It never invalidates composition or measurement. The lab still initializes its shared PagerState for the controls. The retained path never renders HorizontalPager or SubcomposeLayout and never calls their navigation methods.

Three initial pages cover current and adjacent positions. The extra slot keeps the trailing page during the next transition and lets a reversal reuse it. Replacement prefers an empty slot and otherwise takes the most distant eligible page, protecting the visible pair and destination. Pages outside the four slots lose local state on eviction. Hoist any state that must survive eviction. There is no bitmap cache. Unchanged resident pages keep their identity. Compose still owns invalidation from content changes and new constraints.

* **Instant hit** updates the display position directly. If needed, register a hardware frame commit callback and wait 32 ms after submission before changing a neighbor identity. This delay was chosen for this Pixel's pipeline. It is a presentation heuristic. Frame commit cannot guarantee the display has scanned out the image. A new command cancels pending work and invalidates stale callbacks.
* **Animated hit** samples FastOutSlowIn for predicted presentation relative to command time. Starting at tick six, one missing neighbor may enter the composition queue when Android reports over 4 ms of deadline headroom. That guard applies to scheduling. It cannot bound arbitrary page content on the next frame. The lab page is the smallest work unit. Unfinished preparation falls back to the post-commit path. There is no final pager mutation.
* **Interruption** replaces the target, with a single shared vsync callback. Reversal starts at the current fractional position and scales duration by remaining distance. Moves over one page cut directly to the requested page. A miss leaves the old image visible until placement. Multiple outstanding misses coalesce to the latest target before binding. Out-of-range targets clamp. Two missing neighbors after a jump are scheduled separately. The lab controls direction using its scripted sequence.
* **Limits** include a fixed page count per instance, horizontal single-page geometry and hardware rendering. The lab does not implement a drag recognizer, accessibility semantics for offscreen content, restoration, RTL, reader interactions or curl effects. Draw translations alone do not update child hit testing. No production code or installation was changed.

## How it was measured

Pixel 8 Pro Test 11, 1008 × 2244, 120 Hz, thermal status 0 at both checks, R8 optimized non-debuggable Turn Lab Release, Compose 1.11.4. Each batch had two warmups then three forward and three backward turns. Timer commands used 1500 ms spacing and 1600 ms after warmup. Tap batches used shell injection and the existing runner's spacing. The activity issues a command at ACTION_UP. UP timing uses the event's millisecond timestamp. Every accepted session exited zero with matching queue success and restored the refresh minimum and launcher.

Perfetto recorded scheduling and FrameTimeline. retained.py matches changed traversal draws via gfxinfo vsync IDs to SurfaceFlinger actual display ends using display.sql. An interval here is a presentation interval from first rounded movement to first full width, including any repeated progress in between. App deadline misses use FrameCompleted versus FrameDeadline independently. Neither is optical measurement. The process CPU total sums running time over **all** lab threads in the full second from each command using pager_cpu.sql. It includes render workers, JIT and any app-side sampling overhead. It excludes CPU before command, other processes and GPU time. The UI subtotal through first submission ends at SyncQueued. Extra frames, tail misses, intervals and CPU are retained per turn. Peak UI uses non-overlapping 8.33 ms bins. Memory is one dumpsys meminfo sample per process after each batch. Treat extremes as sample maxima, with only six turns per condition.

## Iteration

Initial optimized build #2217–21 tested whether the architecture worked at all. Stress passed. Timer medians for instant first display were 39.86 ms retained versus 45.12 stock. Animated first display was 36.95 versus 54.32 ms. Both sustained 8.33 ms median presentation intervals. The first implementation woke on successive vsyncs to defer an instant refill. Its final command also included event export inside the CPU window, stock had extra clock probes and the last animated surface token was sometimes unlinked. These exploratory runs are excluded from the final comparisons.

The second build replaced instant polling with the commit callback, coalesced misses, delayed export until 1200 ms after completion and flushed the final display token with a redraw at 1050 ms after completion. Both are outside the one-second window. Lean runs omit per-event atrace markers and the stock frame-clock wrapper. The final APK SHA-256 is 2a2cb8d6e1104a4c4689001f35b5f2322836ce1efe17e6e14472e7e4c042786b.

#2222 exercised a reversal 115 ms into a 400 ms turn, a same-loop 2→3→4→3 burst, uncached jumps clamped to pages 0 and 5, a content change with an inset change and restoration, and another interruption. The two uncached jumps settled in about 22 ms each at the app level. All four active children measured on each constraint change, keeping their existing tokens. The final position reached page 3. This verifies state and draw behavior for that sequence. It does not quantify sustained burst pacing.

## Final results

All time columns are milliseconds. First, 100 px and full are from the command to presentation. UP starts at injected release. UI is median UI CPU through the first changed submission. CPU is **mean** whole-process CPU per command over the full second. Worst is the slowest first presentation from command. Late counts all missed app deadlines across six turns. All other time summaries here are medians.

| Ticket | Condition | UP | First | Worst | 100 px | Full | UI | CPU | Late |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 2223 | Timer off stock | — | 45.46 | 49.68 | — | 45.46 | 15.14 | 19.19 | 4 |
| 2224 | Timer off retained | — | 40.90 | 44.94 | — | 40.90 | 3.76 | 15.55 | 0 |
| 2229 | Tap off stock | 53.99 | 41.95 | 44.53 | — | 41.95 | 14.70 | 19.20 | 0 |
| 2228 | Tap off retained | 53.22 | 39.76 | 41.58 | — | 39.76 | 3.02 | 14.23 | 0 |
| 2226 | Timer 400 stock | — | 58.18 | 68.62 | 120.01 | 433.12 | 19.19 | 301.44 | 5 |
| 2227 | Timer 400 pager with predicted clock | — | 47.93 | 58.64 | 77.51 | 393.33 | 13.53 | 249.41 | 6 |
| 2225 | Timer 400 retained | — | 39.19 | 50.40 | 77.26 | 393.91 | 5.22 | 224.92 | 3 |
| 2230 | Tap 400 stock | 61.20 | 51.70 | 58.24 | 118.40 | 435.02 | 15.73 | 296.82 | 4 |
| 2231 | Tap 400 retained | 47.42 | 39.05 | 43.75 | 74.95 | 393.35 | 3.50 | 189.49 | 1 |

### What changed

* **Instant.** Lower CPU did translate into earlier timer presentation. The injected release median changed by only 0.77 ms, below one refresh and close to input timestamp precision. The slowest of six injected releases went from 60.53 to 53.99 ms. The sample cannot establish a reliable tail improvement or a perceptual fix.
* **Maintenance.** All 24 retained turns were hits. Sixteen new neighbors were composed, measured and placed once each. No existing child token was measured or placed again on the normal route. Stock created 24 neighbors. The retained pager pays for a fourth slot. It avoids one replacement at each reversal. On all eight instant refills binding began 2.22–5.71 ms after display. Neighbor placement finished by 56.27 ms from command. The extra eight frames had a maximum intended-vsync-to-completion time of 8.09 ms, zero deadline misses. Median time to the last completed app frame was longer for retained, about 54 ms versus 21–26 ms for stock. Keeping the next neighbor ready still costs work. No measured retained turn had a late frame after full displacement.
* **Animation.** Retained neighbor placement finished by 64.82 ms during motion. Predicted-clock pager uses scrollBy and the same presentation-based tween as retained. Its 100 px and full-width times were almost identical to retained. The timeline accounts for most of the progress gain. First presentation and CPU still favored retained. The stock predicted control also changes coroutine and scrolling paths, so this comparison cannot isolate the clock alone.
* **Memory.** Post-run PSS in KiB was 64614/64348 for timer off stock/retained, 65041/64713 for tap off, 73337/72697 for timer animated and 74926/73886 for tap animated. No material increase was apparent for solid pages. These are single end samples, with no information about peak usage or the cost of an extra real EPUB page.

### Pacing and the two gaps

| Condition | Median interval | p95 | Maximum | Over 12.5 ms |
|---|---:|---:|---:|---:|
| Timer stock | 8.34 | 8.43 | 8.58 | 0/272 |
| Timer predicted pager | 8.34 | 8.68 | 16.76 | 10/238 |
| Timer retained | 8.33 | 8.41 | 16.74 | 1/255 |
| Tap stock | 8.34 | 8.44 | 8.64 | 0/276 |
| Tap retained | 8.34 | 8.43 | 16.65 | 1/254 |

All final measured frames linked to display tokens. In #2225 turn 5 the gap ran from 126.55 to 143.29 ms. Placement finished at 57.86 ms. FrameTimeline flagged App Resynced Jitter. Intended vsync 93.58 became 101.94 ms. The frame completed within deadline. In #2231 turn 4 the gap ran from 214.60 to 231.25 ms. Placement finished at 61.86 ms. UI submission was at 191.79 ms, RenderThread slept from 192.52 to 205.29 ms, and the frame finished at 206.63 versus a 206.53 deadline. The trace locates a wait and does not identify its cause. Neither interval overlapped neighbor preparation. The two gaps prevent a claim of perfectly smooth motion. Deadline misses on stock first frames also illustrate why a deadline count alone cannot measure pacing.

The design reduces initial and total CPU for this route. The next criterion for a reader trial would be consistent pacing and inexpensive preparation with realistic content. A heavy page that cannot be composed in one opportunity would require finer-grained work or an explicit fallback. Current evidence does not warrant a Doxa replacement.

## Visual check and reproduction

#2233 slowed each turn to 5 seconds. Four mid-turn captures contained only the two page colors in the tested region with exactly one boundary on each sampled row, including reverse motion. Four settled captures were the correct solid color. The check excludes 180 pixels at top and bottom. It cannot exclude transient artifacts between captures. #2232 failed a host cadence assertion before device use and was excluded.

Use the existing build.ps1 environment with assembleRelease in place of assembleDebug. The release target is a standalone lab APK with the debug signing key. Never publish it. From the workspace root, after confirming the queued probe, use one session per condition. Add --install for the first run of a new APK, --inject for taps, or --predict for the 400 ms matched clock pager. For stress use --stress instead of --lean --perfetto with retained at 400 ms. The visual check uses --visual --ms 5000 --cadence 6000 --count 2 --probe bare --release with no --frames.

~~~powershell
python .\local-tools\adb_session.py run lab-test .\doxa\turnlab\run.py retained --release --frames --probe bare --ms 0 --lean --perfetto
Set-Location doxa/turnlab
python retained.py 2223 2224 2225 2226 2227 2228 2229 2230 2231
python retained_visual.py 2233
~~~

The analyzer prints count, median, nearest-rank p95, maximum and mean for each time series. Use the retained.csv files to inspect tails and the full frame gap lists. Earlier Kotlin files and both measured APKs live under build/retained in the archive. The final source is under src.

## Reader pins and proactive hints · 2026-12-28

Standalone R8 Turn Lab on Pixel 8 Pro Test, 1008 × 2244 at 120 Hz, minSdk 35,
Compose BOM 2026.12.00, Foundation 1.13.1, revision `3eb7d1dd`. The APK SHA-256
was `35a0855321a01c71feae8746de87be91fccc5e322d5319ba487ec92da7bac20d`.
The Test profile's previous lab APK and refresh setting were restored (#2888).
All ten measurement tickets completed successfully with thermal status zero.
Run the same `run.py` conditions as below with `--release --reader-pins --frames
--probe bare --lean --perfetto --inject --held --count 12`, plus `--ms` and
`--hints` per row. Use `--install` only for the first run. Discard two warmups per
ticket. Repeat the retained comparisons in reverse order. Analyze each row
separately with `retained.py` because the grouping key omits hint mode.

| Pager | Duration | Hints | Tickets | UP to movement median / p95 | First UI CPU | 100 px | First late |
|---|---:|---|---|---:|---:|---:|---:|
| pager | 400 | baseline | 2878 | 59.80 / 71.99 | 17.08 | 121.90 | 9/12 |
| retained | 400 | baseline | 2879, 2887 | 43.27 / 48.24 | 5.15 | 74.87 | 2/24 |
| retained | 400 | both | 2880, 2886 | 43.05 / 47.53 | 3.36 | 75.62 | 1/24 |
| pager | 0 | baseline | 2883 | 44.81 / 49.00 | 16.24 | 41.32 | 3/12 |
| retained | 0 | baseline | 2882, 2884 | 45.06 / 47.51 | 3.69 | 41.35 | 0/24 |
| retained | 0 | both | 2881, 2885 | 42.65 / 46.47 | 3.34 | 38.99 | 0/24 |

Times are milliseconds, medians unless marked. UP uses the injected event time.
CPU counts UI execution from the command through submission of the first moving
frame. The 100 px clock starts at the command. All hinted requests and work
reports returned zero. No measured frames lacked a display match.

Retaining neighbors helped the animated path in this fixture. Its movement
schedule also differs from the stock pager. Adding DOWN and UP cut early UI
work with little change to visible animated timing. The instant-turn difference
is below one refresh interval. These samples cannot establish a shipping gain
for the reader, isolate the impact of minSdk, or replace reader interaction tests.
