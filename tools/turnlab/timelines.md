# Earlier presentation and eight-page commands

Two questions need different measurements. How soon can Android show an already rendered Compose page? How quickly can Compose keep supplying pages once a command is in progress? See [the original pipeline study](pipeline.md) for timing definitions.

## Targeting a refresh

All values are medians in milliseconds across 12 injected taps per row. The last column is the maximum observed command-to-display time. UP is the injected millisecond event timestamp subtracted directly from the linked display end. These are Android estimates, without optical verification.

| Path | Requested timeline | Command to display | UP to display | Worst command |
|---|---|---:|---:|---:|
| Ordinary Compose window | No override | 37.51 | 49.99 | 42.21 |
| Ordinary Compose window | Preferred | 37.58 | 49.99 | 44.07 |
| Ordinary Compose window | Earliest | 38.80 | 50.72 | 42.41 |
| Prepared Compose buffer | Preferred | 38.88 | 49.89 | 42.69 |
| Prepared Compose buffer | Earliest | 30.07 | 41.83 | 34.25 |
| Prepared Compose buffer | Submit immediately, no explicit token | **22.47** | **35.58** | **26.52** |

**Can the window be retargeted?** In #2240 and #2243 the retained pager navigated normally. The observer received [Choreographer frame timelines](https://developer.android.com/reference/android/view/Choreographer.FrameData). For tagged arms it passed the chosen ID to [SurfaceControl.Transaction.setFrameTimeline](https://developer.android.com/reference/android/view/SurfaceControl.Transaction#setFrameTimeline(long)) and used [applyTransactionOnDraw](https://developer.android.com/reference/android/view/AttachedSurfaceControl) to merge with the window. Android accepted each merge. The submitted window token and actual displayed surface token were the preferred one on all 36 turns. None of the 12 early requests presented on the earlier refresh. This rules out this particular merge technique on the tested device.

**Can Compose content meet the earlier timeline?** [SheetSurface.kt](src/main/java/lab/turn/SheetSurface.kt) records two attached, full-size ComposeViews into RenderNodes. HardwareBufferRenderer renders them once into immutable RGBA buffers. Preparation and fence waits finish before measurement. The test submits the selected buffer to an attached child SurfaceControl. In #2241 and #2242 all 12 earliest requests reached their exact token and displayed within 0.47 ms of the requested time. The earlier timeline preceded the preferred one by one 120 Hz interval. Preferred and early transactions started at +7.00 and +7.05 ms on average. The chosen target changed when the compositor took the buffer. This is a clean same-path comparison.

**Can an instant turn skip waiting for the callback?** The untagged child transaction went directly to apply at release with no vsync callback. On average submission began at +0.10 ms, latch occurred at +7.73 ms and display at +23.05 ms. This saves 15.51 ms in the means versus preferred on that layer. The direct transactions lack app frame tokens. [targets.sql](targets.sql) identifies the unique child buffer latch in the command window, takes the enclosing SurfaceFlinger commit ID and joins to the actual display end. The same join checks the tagged and root cases. A missing token cannot establish an app deadline outcome.

This is a best case for instant turns with ready content. The two static images alternate exactly like the lab pages. Their pixel storage alone costs about 17.3 MiB at 1008 × 2244, before alignment and other graphics resources. There is no measurement of replenishment, changing content, overlays, touch mapping or interactive EPUB pages in this arm. HardwareBufferRenderer and the transaction timeline method require recent Android versions. The timeline test runs on API 35 or later. Six separate captures in #2239 showed the correct alternating color throughout the inner 1008 × 1884 region, including both tagged and immediate presentation. This does not verify transient behavior.

## One command, eight steps

#2238, #2244 and #2245 ran 34 timer commands with 272 individual changes, alternating between pages 1 and 9 in an eleven-page HorizontalPager. Each page fills the screen with one extra page laid out on each side. Every command runs a single coroutine. Positive waits use delay after each completed jump except the last. Frame-paced rows await a Compose frame before each step, including the first. The final row holds pager.scroll and consumes one width with scrollBy per frame. All other rows call scrollToPage separately. Timing medians below are milliseconds. CPU measures only the body of a step, excluding waiting, traversal and preparation outside that call.

| Method | Presented states / requested | CPU first step | CPU later steps | First display from command | Display spacing | Eighth display from command |
|---|---:|---:|---:|---:|---:|---:|
| No wait | 6 / 48 | 11.20 | 1.54 | 49.94 | — | 49.94 |
| Wait 8 ms | 64 / 64 | 11.08 | 2.91 | 42.32 | 16.57 | 130.97 |
| Wait 25 ms | 64 / 64 | 11.44 | 4.08 | 43.16 | 33.29 | 257.37 |
| Jump once per Compose frame | 56 / 56 | 11.61 | 2.42 | 53.99 | 8.33 | 112.29 |
| Continuous scroll once per frame | 40 / 40 | 10.73 | 1.20 | 51.35 | 8.33 | 109.68 |

Without suspension all eight mutations completed and eight neighbor placements occurred before the only submitted end state. Starting and ending colors coincide after an even number of steps, so this can look unchanged. Waiting 8 ms after a call adds the execution time of that call and scheduling variation. It is a poor approximation to advancing at each refresh. No measured frame-paced interval exceeded 8.49 ms. All 11 app deadline misses across 12 frame-paced commands were first frames. Long startup and smooth subsequent output coexisted.

For example, [#2245 command 7](evidence/2245/burst_steps.csv) showed pages 2–9 at +51.35, 59.67, 67.98, 76.31, 84.64, 93.04, 101.29 and 109.68 ms. By the time page 2 appeared, the pager had finished advancing through page 6. Each page took roughly 40 ms from its own step start to display. Several steps occupied the pipeline at once. Sustained output depends on work per frame once the pipeline fills. This makes the reported overview behavior plausible. These tests did not run Doxa overview, emulate its exact fling or establish sustained performance with a book.

## What Compose did

Even in frame-paced jumps every step entered one new neighbor during the call. Median synchronous owner layout fell from 10.03 ms on step one to 2.05 ms on steps two through eight. Within it, composition fell from 3.01 to 0.59 ms. [step_cost.sql](step_cost.sql) shows six of seven first jumps began on CPUs 0–3 and all 49 later jumps on 4–8. Median reported frequencies at the start of those running spans were 610 and 1164 MHz. These are associations. The traces do not separate core speed, runtime warmup and changes in instructions executed.

**Directional preparation depends on scroll history.** Each composed instance has a unique token distinct from its index. [prefetch.sql](prefetch.sql) identifies creation inside Compose's lazy prefetch slices. During continuous scroll all 28 such instances were later placed in the same commands. Across jump commands 72 were created in prefetch and none were placed in those commands. In 38 cases the same page index was composed again under a new token and placed. Some other preparation ran in the direction of the preceding continuous scroll even after the jumps reversed.

#2244 and #2245 used one APK and identical sequences except for command 7. #2244 used frame-paced jumps there. No prefetch creation occurred through command 11. #2245 used forward continuous scroll at 7. On command 9 the eight forward jumps produced 14 creations including six prefetched pages that were rebuilt. Command 10 jumped backward, with 16 creations including eight prefetched pages on the opposite side. After a backward continuous scroll at command 12, both runs prefetched backward on command 13 despite forward jumps. Command 14 then jumped backward and both runs rebuilt seven prefetched pages. This separates the effect from elapsed time and process age. It does not prove the extra work costs a refresh. All those paced states still presented.

## Reproduction

Run **python targets.py --evidence** and **python burst.py --evidence** here with the standard library. Per-ticket exports include the original events, frame rows and selected Perfetto data. The scripts recalculate per-turn rows and compare them with the checked-in CSVs. Target summaries print mean, median, min and max. The burst gap codes −1 and −2 identify the frame-paced jump and continuous scroll. Total UI CPU per command in burst_commands.csv includes the entire first second. The step CPU column is a narrower measurement. Arm-specific jank and token data are in target_turns.csv.

All sessions used the shared Pixel 8 Pro queue, Test user 11, 120 Hz, thermal 0 at both checks, optimized Turn Lab, Compose 1.11.4, two warmups per run, and matching zero-exit SUCCESSFUL results. The launcher, profile and prior refresh setting were checked after cleanup. Target arm order rotated with the same scripted directions in each process. The second pair inverted assignments. #2238–43 shared the first APK. #2244–45 used the extended burst control. Build and raw traces remain local. For new captures, use the workspace queue after its probe and the verified Release build. Representative commands from the workspace root follow.

~~~powershell
python .\local-tools\adb_session.py run tl-sheet .\doxa\turnlab\run.py sheet --release --frames --probe bare --ms 0 --lean --inject --perfetto --count 18 --pipeline target --install
python .\local-tools\adb_session.py run tl-burst .\doxa\turnlab\run.py burst --release --frames --probe bare --ms 0 --lean --perfetto --count 12 --jumps-first
~~~

For the window control use retained in place of sheet. Repeat with --pipeline invert. For visual checks replace --perfetto --count 18 with --check-sheet --count 4. Repeat the burst without --jumps-first. For local trace analysis replace --evidence with successful ticket numbers in the corresponding analyzer.
