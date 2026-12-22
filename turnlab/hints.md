# Can a CPU hint move the page turn onto faster cores in time?

**Yes, on this Pixel.** An UP hint consistently brought the UI thread onto CPUs 4–8 by the time the next page entered composition, even when the release arrived on CPUs 0–3. Adding a DOWN hint gave the lowest observed median display latency on typical short taps. The extra benefit of using both over DOWN alone was small and uncertain.

### One gesture with 60–123 ms holds

[Per-turn results](evidence/hints.csv). There are 24 turns per condition. Counts show where the UI thread ran at each point. Times are medians in milliseconds except p90. Each condition ran twice in mirrored order. The successful tickets were baseline #2260/#2268, DOWN #2262/#2267, UP #2263/#2266 and both #2264/#2265.

| Hint | Fast at UP receipt | Fast at layout start | Fast at creation | Fast share | Layout | UP to sync queued | UP to display | Display p90 | Late |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| None | 3 | 3 | 8 | 38% | 10.61 | 20.29 | 46.77 | 50.52 | 6 |
| DOWN | 24 | 24 | 24 | 100% | 4.72 | 12.75 | 42.97 | 46.33 | 0 |
| UP | 3 | 20 | 24 | 98% | 4.27 | 14.86 | 45.73 | 49.57 | 0 |
| Both | 7 | 21 | 24 | 99% | 4.25 | 12.83 | 41.90 | 44.77 | 0 |

**The strongest comparison is UP versus baseline.** Each received 21 of 24 releases on CPUs 0–3. Of those 21, the first subsequent execution on CPUs 4–8 came a median 11.63 ms after receipt on baseline versus 3.10 ms with UP. By layout entry, 0 of 21 versus 17 of 21 had moved. The UP hint itself took about 0.22 ms including marker overhead. This is evidence that the scheduler responds within the same turn.

**Why doesn't all the time saved reach the display?** With both hints, the mean interval from UP to GPU completion fell from 25.72 to 18.86 ms. Mean GPU completion to display grew from 20.96 to 23.14 ms. The remaining mean gain was 4.69 ms. Six baseline frames took an extra refresh relative to intended vsync. All 72 hinted frames presented about 33.3 ms after their intended vsync. The mean intended vsync was 8.66 ms after UP for both, 9.66 for DOWN, 12.63 for UP and 11.28 for baseline. That timing difference matters when ranking the hints.

**Limits on the ranking.** DOWN and both send the same hint before release, yet fast-core receipt differed by 24/24 versus 7/24. The current UP call happens after receipt and cannot explain that difference. Prior session feedback, input phase and batch variation were not independently controlled. Median UP-to-display in successive batches was 45.62/48.45 for baseline, 43.33/42.51 for DOWN, 45.73/45.79 for UP and 42.35/41.90 for both. Two processes per condition cannot establish a reliable 1 ms advantage or a production tail rate.

### Separate shell events spaced 143–297 ms apart

[Longer-spacing results](evidence/hints-long.csv), also 24 turns per condition. Successful tickets were baseline #2254/#2258, DOWN #2256/#2257, UP #2253/#2259 and both #2252/#2261. The first fixed-duration baseline ran between #2259 and #2261. Across both series every measured frame matched a display token and every hint and report returned zero. APK SHA-256 was `f760e72dae239ca02aaa55b45f531340b5bc4195a3034a42e6aa70bc0f0b9071`.

| Hint | Fast at UP receipt | Fast at layout start | Fast at creation | Fast share | Layout | UP to display | Late |
|---|---:|---:|---:|---:|---:|---:|---:|
| None | 3 | 4 | 7 | 43% | 10.27 | 46.58 | 4 |
| DOWN | 9 | 9 | 13 | 56% | 9.54 | 45.77 | 2 |
| UP | 8 | 19 | 24 | 96% | 4.49 | 45.77 | 0 |
| Both | 8 | 19 | 24 | 97% | 4.42 | 45.91 | 1 |

**Recommendation.** If trialed in a reader, use UP on a confirmed turn to protect the layout across tap lengths. Add DOWN only for likely page-turn touches if early display is the priority. This experiment says nothing about energy cost on canceled touches, other phones, animated turns or real books.

## How to read the experiment

One optimized ARM64 APK, Pixel 8 Pro Test profile, API 37, 1008 × 2244, 120 Hz, Animation Off, ordinary HorizontalPager with one extra page on each side. No changes to the pager algorithm, gesture acceptance, frame clock or preferred presentation timeline. The baseline takes the original turn path in this APK with no native library load, no hint session and no reports. The shared harness checks the condition flags. Only TurnLab changed.

The [native bridge](hint.c) opens a main-thread session at activity creation. Its 8,333,333 ns target is the budget chosen for the UI turn work. A CPU-only workload increase is sent at DOWN, at the UP command before launching the jump, or at both. The main handler reports actual command-to-end duration after each turn. The session closes with the activity. All measured hint and report calls must return zero. Acceptance alone does not establish a scheduler change. The three active arms share session setup and reporting. There is no session-only arm.

Each batch is a fresh process with two discarded warmups followed by 12 measured turns. Each route advances three pages and returns three, twice. The [foreground client](HeldTap.java) uses the Android shell's input service on the test device. It sends one DOWN and one UP with a common gesture start time and no MOVE events. Intended holds are 60, 90 and 120 ms at 1500 ms start intervals. Each condition sees the same mapping of hold to page transition. This tests conditions across the same route. Hold length is coupled to page position, so differences between individual hold lengths are not isolated. Injection omits physical touchscreen processing.

**Timing.** The [analyzer](hints.py) matches each full-width changed traversal to gfxinfo and its SurfaceFlinger display end by frame token. UP is the millisecond MotionEvent timestamp. Layout is the synchronous AndroidOwner:measureAndLayout slice enclosing neighbor admission inside scrollToPage. CPU at entry comes from the UI thread's scheduling span at the start of that slice. Faster means CPUs 4–8. Share is the mean of the per-turn fraction of scheduled layout time on those CPUs. The creation marker comes later inside layout. Late means FrameCompleted exceeded FrameDeadline. Display is an Android estimate, without optical measurement.

**Longer holds.** A separate series used two shell motionevent invocations. Shell overhead stretched the observed DOWN-to-UP event spacing to 143–297 ms. UP has its own downTime in that series. TurnLab uses the action directly, so it still issues the turn. Keep these results separate from the single-gesture client. The injection overhead and differences in input delivery prevent using the contrast to estimate a precise hint expiration time.

## Reproduction

Run `python hints.py --replay hints.csv` and `python hints.py --replay hints-long.csv` inside TurnLab for the per-arm summaries. The evidence files store per-turn joins. With the local trace archives, `python hints.py TICKET ...` regenerates each ticket's hints.csv from the application log, frame statistics and trace. Only use complete, successful tickets.

Build with `./hint-build.ps1` and `./held-build.ps1` from TurnLab using the portable Android toolchain. The native target resolves the API 36 hint by name because NDK 28 predates it. The client uses the Pixel's shell input interface and may need adaptation for other Android versions.

From the workspace root, run one queued batch per arm, adding `--install` only on the first. Replace baseline with down, up or both. Omit `--held` for the separate-shell series.

~~~powershell
python .\local-tools\adb_session.py run hint-baseline .\doxa\turnlab\run.py pager --frames --inject --perfetto --lean --release --probe bare --ms 0 --count 12 --held --hints baseline
~~~
