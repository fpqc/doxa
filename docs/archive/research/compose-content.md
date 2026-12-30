# Compose Content in Doxa

## Experimental scope

Fast and Libre Release start with Compose Content on and follow the saved curl style. Other builds start with it off and offer Slide by default when enabled. In Agent δ the checkbox and explicit Slide, Classic curl or Rolling curl selections last for the process. Turn animations respect the reader preference. Overview uses the standard lazy pager in both modes. The retained setting keeps velocity carry between quick swipes in the same direction. Turn the checkbox off to use the standard pager for full-size reading too.

The Apache-2.0 renderer lives in the sibling Compose Content checkout. Develop it alongside Doxa and keep buffer management, composition hosting, input routing and surface motion there. Android validation, release and dependency canary workflows check out the tested renderer revision `cd50619` for reproducibility. Publish the renderer commit before pushing a Doxa workflow that references it.

See [the real-book Fast comparison](benchmarks.md) for the rolling curl and frame scheduling measurements.

## Ownership

- Doxa supplies the existing spread composable, including the typography, tables, artwork, highlights and bookmark corner. Doxa resolves gestures, navigation requests, reading direction, spread membership, zoom and speech synchronization.
- ResidentViewport keeps the current spread and adjacent spreads in the same Compose tree. Slides invalidate drawing on fixed layers. Both curls use Transition.Stack. Doxa reuses realisticBookPage with no pager counter-translation. Classic reads the offset while drawing. Rolling reads it in androidRollingPageCurl’s graphicsLayer. Neither needs a SurfaceControl hand-off, hardware-buffer readback or an explicit GPU fence. The bitmap adapter remains available for experimental compositor comparison.
- The empty HorizontalPager supplies first layout and the existing PagerState contract for direct restore, search and speech calls. It cannot accept gestures or draw book pages. Animated Compose Content turns hold the pager mutation and commit once. In full-size reading, nonresident jumps change the logical cursor immediately.
- When overview opens, the preview HorizontalPager takes over the same PagerState and handles both placement and scrolling through the exit zoom. Doxa measures spreads at reading size, then scales the previews. Doxa supplies the trajectory and the animated route for discrete jumps. After zooming back in, the retained viewport resumes on the selected spread. The standalone renderer still supports its own overview. See the [Pixel 8 Pro comparisons](benchmarks.md).

## Overview geometry · Pixel 8 Pro Test · 2026-12-28

The portrait reference is 1008 × 2244 at 360 dpi. Play Books #2976 used
the numbered fixture at rest and under a held drag. The signed Libre
comparison used Caesar. Fit the antialiased circle at the top left of a
settled card against the page and surrounding colors. For the thumb,
fit the outline outside the track. Measurements are in screen pixels.

| Element | Play Books | Libre before #2978 | Libre after #2980 |
|---|---:|---:|---:|
| Preview corner radius | 14 ± 0.5 | 0 | 14.2 |
| Thumb radius at rest | 21 | 18 | 21 |
| Thumb radius during drag | 27 | 27 (design) | 27 |
| Track height | 5 | 5 | 5 |
| Gap between previews | 54 | 54 | 54 |

The layer shape uses a 9 dp radius at reading size multiplied by the
zoom fraction. Scaling the layer to 706/1008 yields 14.18 px. Reading
corners remain square. The slider uses the existing round-ended track,
pagination progress, marker packing, drag thresholds and 48 dp touch row.
The chapter button center is now x=108. The page count is centered in a
fixed slot with spaces around the slash. The count stays unboxed during
drag. Ink centers in the Libre captures were x=874–875, versus x=877–880
in the references with different counts. Doxa retains a separate footer,
so its track center is y=2029 versus y=2136 in Play Books. The card stays
706 px wide versus 702 px in the reference to preserve the reading layout.

With settled pagination and warm-up, the signed build in #2980 missed
6/5313 frames during 80 swipes and 7/878 during 42 slider jumps. The
preceding signed build (#2978) missed 8/5193 and 5/933 respectively.
Median PSS during jumps was 302.5 MiB versus 247.7 MiB. The second run
also exercised a held drag before warm-up. These single runs do not
isolate an effect on memory or speed. All three jump batches matched
the warmed destination. The rapid forward burst reached the fourth
reference, and reversing restored the original reading crop.

## Retained checkpoint

The standalone renderer passed 16 JVM tests and assembled the sample from a clean snapshot. Doxa assembled OSS Debug and the instrumentation APK. Pixel 8 Pro Test profile 11, queue #2354, passed all four targeted checks. RetainedViewportTest covers forward and backward movement, reversal of physical direction, taps, stable composition during a slide, overview geometry, fade blending, timed settlement and direct jumps. CurlAdapterParityTest.compareRetainedLayersAtTheSamePose compares 30 fixed poses against the ordinary Compose modifier with the existing pixel tolerance. These are synthetic functional checks. Live EPUB performance and extended reader interaction remain unverified.

## Real EPUB checkpoint

Pixel 8 Pro Test profile 11, dark mode, War and Peace, Chapter XXI pages 5 and 6. These are functional checks with injected input. The comparison excludes the first 80 pixels of height containing Debug FPS text. Tolerance was 3/255 per RGB channel.

- Queue 2357 compared settled standard and retained slide pages before a turn, on the next page and after returning. All three were identical. Overview returned to the starting page.
- Queue 2358 verified selection. Queue 2359 stopped at the annotation cleanup check and was discarded. Queue 2360 verified the open editor for the temporary word “plenary”, enabled Rolling curl and captured the yellow background and letters curving together. The adjacent page matched the clean reference, and the original highlight returned pixel-for-pixel. Deleting just that annotation restored the clean reference. These checks predate the three-choice menu.
- Doxa `48785480` and renderer `da18fdb`, Debug SHA-256 `bda056c398eefbf2d82620e106f1cec82522868618a890b4fd5ed835876e84e5`. Queue 2361 passed 10 instrumentation tests, including classic spread faces forward, backward and RTL on both paths. Queue 2362 exercised both retained curl choices on real text. Six settled images matched the ordinary reader exactly. Both mid-drag captures showed distinct folds.
- Debug residency samples for retained pages indicate attached nodes with a measured viewport. Zero RGBA bytes means no explicit page buffers owned by this backend. It does not quantify framework graphics memory or guarantee that off-screen pixels are current.

## Validation boundaries

A successful retained turn means the final draw offset was requested. It gives no display timestamp. Use compositor presentation data for latency. Wait for the active DoxaPagination session to report ready before warm-up, reset and measurement. Record the app and renderer revisions, device and exact APK. Check the current page, text and layers together after reversals and jumps.

Continuous multi-spread fling and additive velocity still need validation across slot changes. Distant jumps need a fresh composition. Test input, effects, selection, annotations, reflow, media, accessibility and memory on the actual device before expanding the experiment.

## Historical compositor checkpoints

The following results predate the retained backend.

## Signed Pixel checkpoint

Doxa `cc8b0420`, renderer `8de62df`, OSS release 0.9.9-rc0-oss (76), R8 and resource shrinking enabled. Both ARM Office Oxide bridges and the official certificate were verified. Queued install 2324 verified the installed APK against SHA-256 `e8747e52c8fe4c4a89ebb587e116782d628ca31110647186a68315057595226e`.

Pixel 8 Pro Test, War and Peace, Chapter XXVII page 4 of 6, 7.9%. In session 2328 the ordinary and experimental settled screenshots matched across all 1008 × 2244 RGB pixels. Only the experiment showed ContentViewport, ContentStrip and three ContentPage layers. A right tap reached page 5 and 8.0%. The left tap returned to page 4 and the saved half-size screenshot matched the starting image. The toggle was restored to off.

Session 2329 waited for the active pagination session to report ready, warmed up with a forward and reverse tap, reset frame statistics and ran two more round trips per mode. The same session remained ready within each run. One process PSS reading was 163945 KiB for ordinary and 138662 KiB for experimental. Graphics accounted for 83632 and 65148 KiB respectively. The baseline ran first. This single pair cannot establish a memory advantage or peak allocation. No command-to-display measurement was collected.

The targeted Doxa JVM suite passed 32 tests across OverviewRoute, OverviewFlight, EpubPageSpread, EpubPageSpreadParity, ReadingSpreads and SpreadTapPosition. The updated Agent dialog instrumentation test compiled. The device check used the signed app through the UI. CI jobs that run Gradle now check out the tested library revision before configuration. Local Gradle configuration, renderer unit tests and release Kotlin compilation passed with the updated settings. Hosted CI has not been run.

Session 2331 verified a forward drag to page 5, reverse drag to page 4, long-press selection and both handles. Entering overview removed ContentStrip. Reopening the centered card recreated it. The half-size RGB captures after the reverse drag and after reentry each matched the initial capture. No annotation was saved.

## Rename checkpoint

The library and Gradle project now use `compose-content`. The Android namespace, Kotlin package and Gradle group are `io.github.fpqc.composecontent`. Doxa compiled the debug app and Android test sources and merged the production manifest against the renamed library. The signed Pixel checkpoint above predates this rename.

## Render infrastructure experiments

Task 1 introduced frame leases, vsync-coalesced shader draws and compositor fade and slide in the independent Apache-2.0 renderer. On compile SDK 37.1 both BOMs 2026.06.01 and 2026.12.00 passed all eleven JVM tests, built the release AAR and assembled the sample. Gradle resolved UI 1.11.4 and 1.13.1 respectively. Version 1.13.1 requires compile SDK 37.1. Neither build proves presentation latency.

Doxa handles renderer failure by disabling the session experiment, counting the fallback and logging the reason. The live paginated surface normally consumes MathJax output as SVG. MathJax-backed blocks conservatively trigger the standard pager. The structural vertical isolation test checks that the mode dispatch still chooses the native vertical host without a switch subscription. It cannot measure runtime or establish performance equivalence.

## Task 2 · Rolling curl

The upstream EPUB animation originated in Aryan's commit 1ce353ad. Doxa's rolling profile and AGSL history starts with fpqc commits 403def1d and adeff3e8. No file header granting an independent license was found. The existing Doxa shared Android source set owns the shader and its state. The Compose modifier uses its native effect through asComposeRenderEffect. The experimental adapter applies the same effect to ordered RenderNode faces. Classic Curl stays entirely in Doxa. The Apache library contains neither implementation.

The Fast build and eight shared geometry tests passed. CurlAdapterParityTest compiled for 30 poses with a tolerance of three RGB levels and 0.1% outlying pixels. It isolates adapter drawing from surface presentation. Pixel parity and timing on the device are unverified. Leave the additional Rolling curl switch off pending measurements.

## Task 3 · Resident overview

The experiment now keeps the same SurfaceView, strip and page slots mounted through overview. It scales and spaces layers directly. This removes the read-to-overview hide transaction. CC.enterOverview and CC.exitOverview mark the request. CC.overviewWindowCommitted and CC.readerWindowCommitted mark the window draw commit. Neither marker alone proves the displayed pixels. The ordinary reader retains its existing pager.

Fast session 2340, War and Peace starting on the cover, preserved the strip and three layer IDs through entry and return. The full-size cover differed by at most one RGB level per channel. The next page matched exactly at 504 × 1122. Both met a tolerance of 3/255 per channel at every sampled pixel. Fifteen Doxa unit tests passed. The resident projection tests cover fractional rebasing and the inverse transform for taps.

## Debug comparison

With Compose Content enabled in Agent δ, choose 12 or 300 turns per path before opening a paginated book. The debug runner waits for final chapter counts and an empty queue, then alternates between the starting spread and a neighbor. Each path gets two warm-up turns. Commands run at a Choreographer callback. No real touch input is involved. The runner rejects layout changes, changed fallback count and cursor mismatch. It writes render-ab-*.csv under the Debug app's files directory after both paths finish. No book text or identity is included.

The timestamps measure commands and logical completion only. The process CPU clock has millisecond granularity. PSS is sampled outside turns. Use a separate Fast Perfetto capture for presentation and release timing. DEX inspection confirmed the runner markers in Debug and absent in Fast. The two APKs were assembled and the Android test sources compiled. No debug APK was published.

## Fast overview timing

Doxa 5ab8f3d2, renderer 3ded4eb, Fast 76, SHA-256 `552ae42ac1d955ecc8c0f87f4c03007e54b79193be48d364c58da651034e77bc`. Test profile, Pixel 8 Pro at 120 Hz, saver off, thermal status 0, battery at least 80%. War and Peace cover, pagination ready and warm-up complete. Sessions 2343 and 2344 completed 240 injected center-tap round trips in 12 batches. No physical finger or vsync phase control. The strip and three page layer IDs survived every batch within each session. The final page was the cover.

Run `python tools/scripts/render/overview.py TRACE_PROCESSOR build/seek/2343 build/seek/2344` from Doxa. Exclude clipped boundary pairs. All 220 complete pairs had both commit markers and linked window frames. Times in ms from request, median / p95 / max.

| Direction | Window commit | First linked window display | Full or partial jank in 300 ms |
| --- | --- | --- | --- |
| Enter | 20.877 / 25.139 / 33.472 | 55.354 / 62.082 / 74.055 | 874 / 6160 |
| Return | 13.528 / 18.351 / 24.490 | 46.774 / 58.000 / 64.420 | 453 / 6520 |

FrameTimeline joins presented window frames to the corresponding display token. It excludes drops and cannot identify the first changed book pixels or rule out a blank frame. Jank here uses distinct linked displays flagged Full or Partial. The historical 24/1180 sample uses different conditions. Further work is needed before recommending overview.

## Retained Fast timing

Queue 2363, Doxa 48785480, renderer da18fdb, Fast SHA-256 `2c5a390ad7db26543b960e576e3d06147cd22d79dcbd437c95cfcc8b43d9576a`. Pixel 8 Pro Test at 120 Hz, thermal status 0, battery at least 80%, saver off. War and Peace, Chapter IV pages 1 and 2. Same process, one warm-up pair and gfxinfo reset per path after pagination ready. Twelve injected forward and twelve backward taps per condition in table order. No physical touch or vsync phase control. No fallback logged. The starting page, default switch and minimum refresh setting were restored.

Analyze using `python tools/scripts/render/retained.py TRACE_PROCESSOR build/seek/2363`. The latency proxy measures dispatch of injected UP on the app thread to the first linked window display whose app frame started afterward. It does not detect changed pixels. Intervals use distinct linked presentations within 600 ms of each UP. Times in ms. Jank uses gfxinfo across each batch. The historical 24/1180 workload is a reference only.

| Path | UP to window median / p95 / max | Interval median / p95 / p99 | Janky frames | postAndWait median / p95 |
| --- | --- | --- | --- | --- |
| Ordinary | 33.81 / 36.82 / 38.58 | 8.33 / 8.44 / 16.69 | 23 / 1204 | 0.17 / 0.51 |
| Slide | 42.57 / 52.32 / 52.77 | 8.34 / 8.44 / 16.71 | 25 / 1237 | 0.23 / 0.43 |
| Classic | 44.39 / 51.14 / 55.04 | 8.33 / 8.44 / 16.73 | 25 / 1236 | 0.24 / 0.43 |
| Rolling | 41.37 / 46.24 / 47.31 | 8.33 / 8.46 / 16.70 | 24 / 1246 | 0.24 / 0.54 |

For events starting 80–300 ms after dispatch, each retained path recorded zero Compose:recompose, AndroidOwner:measureAndLayout or Constructing StaticLayout slices. The ordinary path recorded 3263, 653 and 48 respectively. These are main-thread trace slices across the window and can include nested work. postAndWait is a framework marker, not a GPU completion measurement. The observations support avoiding per-frame layout and show no clear added synchronization stall. They do not establish a first-frame improvement. Keep all three opt-in and isolate scheduling between tap dispatch and the first changing draw before expanding rollout.
