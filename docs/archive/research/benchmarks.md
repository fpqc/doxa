# Doxa reader benchmarks

## One layout for overview · Pixel 8 Pro Test · 2026-12-28

### What costs a frame

In Compose Foundation 1.13.1, `PagerState`'s scroll path tries
`PagerMeasureResult.copyWithScrollDeltaWithoutRemeasure`. An unchanged
visible range **and** center can often use placement alone. A change of
center requires a measure in AndroidX too. `PagerMeasure` handles variable
constraints, padding, pinned items, beyond-bounds items, alignment and
reversal. `LazyLayout` uses `SubcomposeLayout` to manage slots. On Android
the prefetch scheduler can post work after drawing and use the remaining
frame budget. See the matching [Foundation](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.13.1/foundation-android-1.13.1-sources.jar)
and [UI](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-android/1.13.1/ui-android-1.13.1-sources.jar) sources.

In the retained path, `ResidentOverviewDrive` moved existing display lists
during fractional travel. At a fling crossing it called `updateCurrentPage`.
That goes through `snapToItem`, resets the prefetch strategy and requests
synchronous remeasurement of the empty cursor pager through `LayoutNode`
and `AndroidComposeView`. The retained window separately responds to the
cursor change. Its spare waits for the frame clock. The
[Recomposer](https://dl.google.com/dl/android/maven2/androidx/compose/runtime/runtime-android/1.13.1/runtime-android-1.13.1-sources.jar)
delivers frame callbacks before recomposition, so a one-frame delay can
put preparation directly on another animation frame.

### Instrumented Fast comparisons

Same settled Caesar fixture and 10 forward + 10 backward swipe protocol
as the one-page-ahead experiment below. Recenter before each reset.
One process per ticket. Count page cache lookups at slot admission.
All lookups hit memory. The count approximates travel with some extra
work at reversals and window boundaries. Each row is one sample.

| Ticket | Trial | Admissions | Janky frames | p99 ms |
|---|---|---:|---:|---:|
| #2963 | Retained with one spare | 174 | 21/1275 | 20 |
| | Lighter preview wrappers and Compose frame clock | 185 | 14/1364 | 20 |
| | Retained without velocity carry | 130 | 17/1278 | 20 |
| | Standard pager | 136 | 2/1293 | 13 |
| #2966 | Fixed three slots, post composition and measure | 183 | 31/1289 | 21 |
| | Fixed range, LazyLayout and AndroidX prefetch | 177 | 26/1105 | 20 |
| | Posted work and one reusable slot | 181 | 22/1263 | 19 |
| | Post composition and defer measure to the next callback | 182 | 21/1290 | 21 |

In the first row, the cursor update took 2.40 ms on average, including
work it triggered. The memory lookup averaged 49 µs. In the first fixed
layout trial, preparing a spare took 2.10 ms in precomposition and
2.75 ms in premeasurement on average. Posting both together can overrun
the remaining time. These are inclusive UI-thread timings. They do not
isolate a cost for each abstraction. The fixed layouts retained the second
cursor layout. No trial controls or instrumentation ship.

### One pager per mode

Doxa now gives the preview pager both placement and the cursor through
entry and exit zoom. It measures each preview at reading size and scales
the layer. Doxa keeps the long-jump route, the custom fling curve and
the retained setting's same-direction carry. Full-size reading retains
the three spreads, curls and pending relative taps. This trades the
resident composition across mode changes for a single overview layout.
No AndroidX fork or additional page cache.

Queue #2969, normal Fast start with Compose Content enabled. APK SHA-256
`29a9d6fb715d118148f46aa747e30914f7e601dcd2e28fbe47f30013dc8665cf`.
Use the uninstrumented #2958 protocol with a fresh process, settled
pagination and separate warm-ups. All thermal checks returned zero.

| Series | Janky frames | p99 by batch (ms) | Median PSS (MiB) |
|---|---:|---|---:|
| 3 × 14 rapid slider taps | 9/928 (0.97%) | 23, 30, 20 | 288.6 |
| 4 × 20 overview flings | 8/5318 (0.15%) | 14, 14, 12, 14 | 238.7 |

Over 20 swipes the slider moved 70–71 px here, 66–68 px in #2958 and
49–50 px with the standard control in #2947. Measure the thumb midpoint
at y=2018 in each settled 1008 × 2244 capture. The extra velocity carries
through in this workload. The stock control used two batches and the
results are too close to claim a lead. The main comparison is the same
80 gestures in #2958 at 93/5194 (1.79%). These are missed-frame rates
on one phone and EPUB, not a measure of total throughput. Slider PSS
was 49.2 MiB higher than #2958, with most of the increase in Java heap.
Swipe PSS fell by 27.2 MiB. PSS samples include uncollected allocations.

The centered and warmed overview crops matched #2947 pixel for pixel.
For the reference captures the inter-card gap at y=530 grew from 53 px
to the standard 54 px. The reading crop matched both earlier builds.
The interrupted jump returned to the same crop as a direct seek. All
three slider series matched the warm destination. Four rapid forward
taps reached the fourth individual reference. Backward taps, a reversal
and three alternating pairs restored the starting crop.

Queue #2970 on the same APK repeated 17 overview → reading → overview
cycles at x=475. Sample before exits 1, 5, 9, 13 and 17 and again after
each sampled exit. All five reading crops matched #2969 exactly. In the
overview crops the only difference was the previous-position marker near
the slider on the first visit. Reading PSS was 253.7, 271.1, 274.0, 275.0
and 276.7 MiB. No forced collection or heap dump. This short check cannot
establish long-run memory behavior or measure the latency of the handoff.

## One page ahead in retained overview · Pixel 8 Pro Test · 2026-12-28

Doxa `e2bab7b8` with Compose Content `8bf64a3`, OSS Fast. The aim is to
keep a visible crossing and first composition of the next spread off the
same frame. Only overview may prepare an extra spread. A one-step change
schedules the next offscreen neighbor in that direction after a frame.
Another change cancels pending work. The spare is measured, stays out of
drawing and becomes a visible neighbor under its existing index key.

### Why this window

The APK carries AndroidX Foundation 1.13.1. In the
[release sources](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.13.1/foundation-android-1.13.1-sources.jar),
`PagerMeasure.kt` covers the viewport plus the specified extra pages.
`PagerState.notifyPrefetch` separately schedules an item farther along, cancels
stale requests and can prioritize a close one. `LazyLayout` can recycle
compatible slots. Android's `PrefetchScheduler` budgets UI-thread work across
frames. We tested these facilities with retained motion before choosing the
simpler directional window. It has no estimate of remaining frame time.

Warm the same settled Caesar EPUB with 10 forward and 10 backward swipes.
Before each variant, re-enter the middle via x=260 then 475 on the slider.
Reset counters and gfxinfo, then repeat that swipe sequence in one process.
Use 48 ms swipes separated by 320 ms sleeps, and check the pagination session
before and after. Exclude #2951 because the final readiness check failed.

| Ticket | Configuration in run order | Janky frames | p99 (ms) |
|---|---|---:|---:|
| #2952 | Three resident spreads | 101/1116 | 28 |
| | Skip the second fetch on a hit | 99/1132 | 27 |
| | Prepare one ahead after a frame | 22/1303 | 20 |
| | Three resident spreads again | 95/1139 | 26 |
| #2955 | Prepare one ahead after a frame | 19/1321 | 21 |
| | LazyLayout, no prefetch | 101/1148 | 29 |
| | LazyLayout, prefetch one | 31/1145 | 22 |
| | LazyLayout, two neighbors per side and prefetch one | 39/1134 | 20 |

In #2952 all 181 and 180 baseline lookups hit memory. Each subsequent fetch
returned the same object, averaging 28 and 22 microseconds respectively.
Keep that second fetch for revalidation and chapter prefetch. Advancing the
pager cursor averaged 2.93 and 2.16 ms per crossing during flings, including
synchronous work triggered by the update. This does not isolate mirror cost.
In #2955 the four settled overview crops at x=475 were identical. Each row is
a single short sample, with different travel possible under fling physics.
These instrumented builds and test switches are excluded from the release tree.

### Without instrumentation

Queue #2958 used Fast APK
`c352b1246b08ad260768f0e124d011c1366c3bb37eb4dc6df5449ba11f17ca34`.
Wait for the 1,586-page pagination session to finish and confirm the same
session before and after each measurement. Warm up before each series.
All thermal checks returned zero.

| Series | Janky frames | p99 by batch (ms) | Median PSS (MiB) |
|---|---:|---:|---:|
| 3 × 14 rapid slider taps | 29/877 (3.31%) | 27, 30, 32 | 239.4 |
| 4 × 20 overview flings | 93/5194 (1.79%) | 22, 21, 22, 20 | 265.9 |

The earlier four-batch retained test #2942 measured 8.63% swipe jank.
The smaller matched standard-pager control #2947 reached 0.16%. The gap
remains. Each slider batch finished within 0.006 mean absolute RGB units
of its warmed crop on a 0–255 scale. The settled middle card and both
neighbors matched #2946. Four rapid forward taps matched the fourth
individually turned reference and rapid backwards taps, reversals and
alternating taps all restored the initial reading crop.

A seek after a swipe interrupted a jump and settled at 779 instead of 784.
Queue #2959 repeated the sequence from x=475 with the first jump to x=264.
Both retargets to x=655 and all three to x=475 matched their reference crops
exactly. A tap at x=295 left the thumb around x=268. A tap within 16 dp of
the moving thumb intentionally waits for a drag. These captures do not show
the exact thumb position on touch-down. Leave near-thumb targeting open
for an input trace. No touch thresholds changed.

## Rapid input follow-up · Pixel 8 Pro Test · 2026-12-28

Fast APK `a8d370bcfd4268df6fdd872bd5ff06eda35adbd437426aac6f2e337d5095d3a2`,
Compose Content `5e35304`. Same 1,586-page Caesar EPUB and input script as
below, fresh process per run, retained first, standard second via the Fast
`both` flag. No renderer fallback. Wait for final pagination, warm 14 slider
taps and run one measured sequence. Warm 20 forward and 20 reverse flings
then measure 20 in each direction. Thermal status zero throughout sampling.

| Pager | Slider janky frames | Swipe janky frames | Swipe p99 (ms) | Median swipe PSS (MiB) |
|---|---:|---:|---:|---:|
| Fast default #2946 | 11/209 | 205/2205 (9.30%) | 26, 27 | 291.5 |
| Standard #2947 | 11/309 | 4/2573 (0.16%) | 14, 14 | 267.7 |

The two runs had identical starting reader crops at the same interior
destination. After four forward taps (85 ms sleep between shell commands),
retained matched the fourth individually turned reference exactly. Four
back, a forward/reverse pair and three alternating pairs all returned to
the initial crop. Standard matched the first forward reference after the
burst and drifted during reversals. The relative tap fix applies to retained
reading only. A single pair of runs does not establish general performance.

The retained swipe batches also counted 106 and 99 slow UI-thread frames.
Both paths consult the same measured chapter cache and rememberPaginatedPage.
The standard lazy pager keeps one extra spread beyond the visible previews
and can precompose. RetainedViewport composes the center and adjacent spreads.
Trace composition, layout and attachment during center changes before testing
directional preparation of the next offscreen spread. A wider fixed window
still admits a new spread at each crossing. Keep the default Fast-only.

## Retained overview · Pixel 8 Pro Test · 2026-12-28

Fast now defaults to retained pages. No trial flag. Renderer `5e35304`.
Fast SHA-256 `f49085d59715030dfa80350693cc83fd63680a8620319586a4f3f3a524112a5a`.
Queue #2942 used the 1,586-page Caesar EPUB, confirmed final pagination,
warmed each series and checked thermal status zero after every measured batch.
Allow 2.4 s to settle after each batch. No captures inside timed batches.

| Input | Android janky frames | p99 by batch (ms) | Median PSS (MiB) |
|---|---:|---:|---:|
| 3 × 14 rapid slider taps | 40/819 (4.88%) | 36, 28, 29 | 238.3 |
| 4 × 20 overview flings | 389/4505 (8.63%) | 27, 26, 26, 27 | 272.5 |
| 3 × 10 spaced edge taps | 28/1422 (1.97%) | 20, 22, 23 | 252.6 |

Repeated slider endpoints matched the warm viewport exactly. Mean absolute
RGB difference against a direct seek was below 0.006 on a 0–255 scale.
A swipe interrupt followed by another seek matched its direct reference.
All spaced turns returned to the same page. Four more edge taps with 85 ms
between input commands advanced just one page. Track this separately from
slider targeting. Queue #2943 used a 40-chapter numbered EPUB to exercise
short hops beyond the thumb hit area. Both directions showed intermediate
frames and the round trip restored the initial destination.

The earlier Fast swipe sample below recorded 4/5211 janky frames. The runs
were on different builds. Investigate retained overview page changes with
a matched control before extending the default to production.

## Page turn follow-up · Pixel 8 Pro Test · 2026-12-28

### Reverse-order control

Reinstalled the same two Fast APKs from the finger-up trial below. Repeated
the same warmed Caesar route, ten turns per batch, three batches per condition.
Both runs returned to identical page crops and reported thermal status zero.

| Queue order | First four frames late | First frame late | Android janky | First presentation median |
|---|---:|---:|---:|---:|
| UP #2897 | 10/120 | 3/30 | 18/1524 | 33.34 ms |
| No hint #2900 | 13/120 | 7/30 | 24/1523 | 33.34 ms |

Pooling both orders, UP had 17/240 early misses versus 28/240, including
4/60 versus 13/60 first-frame misses. Android reported 36/3045 versus 50/3044
janky frames. The first presentation interval still starts at intended vsync.
It can include a frame with no visible movement.

### Held taps and real rolling curls

Fast `4b96b7ed`, renderer `935797d9`, 1008 × 2244 at 120 Hz. Fresh installation
and process per run. A Fast launcher MAIN intent accepts the string extra
`doxaTurnTrial` on creation. Use `up` for the ordinary pager with only the
resolved tap hint, `both` for the ordinary pager with both hints or `retained`
for Compose Content's RetainedPager with both hints and Rolling curl.
Normal Fast uses both hints without the logger. The DOWN request anticipates
an enabled edge with an adjacent page. A drag, link or long press can still
follow it. API 35 skips hints. No power measurements were taken.

Use the same temporary EPUB grant as the overview benchmark, wait for final
pagination and an empty queue, enter the book from the same interior slider
coordinate and close overview. Warm up with five forward and five back taps.
Repeat three times at x = 928 and 80, y = 1130. Hold still for 60, 90 and
120 ms in rotation. Reset gfxinfo before each tap and dump after 800 ms.
Require the same process and pagination session, 40 settled targets including
warmup, the requested pager and hint mode, no fallback and matching page crops.
The two books reverse the order of the ordinary and retained comparisons.
Single runs per condition are directional. The earlier immediate taps use
a different input protocol and lack these probes.

Sample progress in OnDraw and log after the animation. Match each draw time
to one zero-flag frame between PerformTraversalsStart and SyncQueued. Require
DisplayPresentTime after submission and within the tap window for presentation
metrics. First movement is half a logical pixel or more. The 100 px threshold
uses page progress × width. Neither measures the physical position of the curl
tip. Motion spans the first moving frame through the first frame within half
a pixel of the destination. Count a miss when FrameCompleted exceeds
FrameDeadline. UI sums HandleInputStart to SyncQueued across the turn's
recorded frames. It measures elapsed intervals and can include waiting.
All times below are median milliseconds except the indicated p95.

| Book and configuration | Release to movement / p95 | Command to 100 px | UI | Misses before / during / after motion | Android janky |
|---|---:|---:|---:|---:|---:|
| Caesar, ordinary UP #2909 | 48.94 / 64.10 | 111.25 | 152.37 | 11 / 6 / 4 | 21/1524 |
| Caesar, ordinary both #2906 | 48.51 / 56.91 | 110.71 | 155.65 | 4 / 14 / 4 | 22/1523 |
| Caesar, retained #2903 | 57.16 / 65.13 | 119.19 | 46.68 | 5 / 0 / 25 | 30/1530 |
| Leviathan R7, ordinary both #2912 | 48.80 / 57.40 | 110.87 | 162.64 | 6 / 11 / 5 | 22/1528 |
| Leviathan R7, retained #2915 | 56.96 / 65.23 | 119.13 | 50.70 | 3 / 0 / 31 | 34/1556 |
| Caesar, retained predicted #2921 | 48.50 / 56.88 | 85.74 | 41.31 | 0 / 5 / 26 | 31/1410 |
| Leviathan R7, retained predicted #2918 | 48.70 / 56.57 | 85.66 | 46.73 | 0 / 4 / 26 | 30/1439 |

The standard pager and the original retained pager scheduled the first moving
Caesar frame at median intended vsync +10.59 and +18.98 ms from the command.
Submission was +19.27 and +20.05 ms. The lighter retained path lost a refresh
before doing most of its work. Renderer `5e35304` samples the preferred frame's
expected presentation time. That moved the retained frame to +10.79 ms with
submission at +12.45 ms. It also advances the final draw from +404 to +370 ms
for a 400 ms animation, accounting for the time from drawing to presentation.
We have no reliable final presentation measurement for the last few frames.

On both books, predicting presentation closed the gap to first movement and
cut about 25 ms from the time to 100 px versus the ordinary pager. The
[standalone trial](../../../tools/turnlab/retained.md) showed a 47 ms difference on a slide,
with a different effect, page workload and hint schedule. It also used four
slots and a different neighbor preparation strategy.

The original retained path had 25 and 24 misses immediately after full travel
on Caesar and Leviathan. Prediction alone left 23 and 22. The logical page
commit and offscreen composition shared that frame.

Two follow-up builds tested the remaining work after motion. Neither change
was kept. Delaying the new offscreen page one frame raised post-motion misses
from 26 per book to 43 and 39 (#2924 and #2927). Requesting another CPU
increase at handoff gave 29 and 28 (#2930 and #2933). These timing experiments
do not establish which work dominates the update. Trace page adoption,
position observers and neighbor preparation separately before changing the
default. A missed deadline on a settled image need not produce a visible hitch.

Across both ordinary-pager Caesar held runs, UP alone recorded 16 early
misses and DOWN+UP recorded 11. Total janky frames were 21 and 22. Keep
DOWN+UP in Fast for testing. The predicted renderer was opt-in for this trial. Its
motion window had 9 misses across 60 turns versus 25 for ordinary DOWN+UP,
but 52 versus 9 after motion. Before promotion check rapid follow-up input,
interrupted turns, selection, zoom, RTL, spreads and overview jump animations.

All runs above finished successfully on Test with thermal status zero and
identical settled reader crops within each book. Fast APK SHA-256 values follow.

- Original renderer · `74ef4150b7a72db59bedd82b84340728db6454644c2b4adb279a74fda2b984b6`
- Predicted presentation · `f3fce54d474477cd438476d7e30b4e7e5e69fc3bd833131a46591d74485294c6`
- Delayed neighbor trial · `a9c6858317149abb7a9295779bb0c29fe21845beb52b7bd8b73353f3df45788e`
- Extra handoff hint trial · `0595087541d3bbe783eb8ed69e2e9130cbd29b9f5b9ecc322a8f752024701716`

## Finger-up CPU hint · Doxa Fast · 2026-12-28

Pixel 8 Pro Test at 120 Hz, OSS Fast 76, renderer `935797d9`. Use the queued
`caesar-taps.py` check on a fresh Fast library per build. Open *Julius Caesar
and the Roman People*, verify the final pagination session and idle queue,
jump to the same interior location, then warm up with five forward and five
back taps. Repeat that route three times. Reset frame stats immediately before
each tap, then dump after 800 ms so the rolling history covers the start of
each turn. Both successful runs reported thermal status zero and identical
reader crops after warmup and every return. The temporary Fast installs were
removed. The [retained-pager experiment](../../../tools/turnlab/retained.md#reader-pins-and-proactive-hints--2026-12-28)
uses a separate app and tests a different hint schedule.

| Measurement | Control #2890 | UP only #2893 |
|---|---:|---:|
| Android janky frames, first summary | 26/1,521 | 18/1,521 |
| Deadline misses among first four frames per tap | 15/120 | 7/120 |
| First-frame misses | 6/30 | 1/30 |
| Second-frame misses | 9/30 | 6/30 |
| First frame completion median / p95 (ms) | 12.78 / 19.84 | 10.40 / 15.21 |
| First frame presentation median / p95 (ms) | 33.33 / 41.67 | 33.33 / 34.04 |

For per-frame metrics take rows with Flags zero, test FrameCompleted against
FrameDeadline and subtract IntendedVsync from FrameCompleted and DisplayPresentTime.
Use nearest-rank p95. These intervals start at vsync. Measuring finger-up to
visible movement requires separate input and display correlation.

Control APK SHA-256 `43489c440678501b006f96cde7f25c056c4ff2652caa54ffdc1ca49e398ede9f`.
Trial `2a073749` APK SHA-256 `01f670aa5ca82fe460017e052d0f6a264a0275eb5897494d38cf07ffece15428`.
The Fast trial requests increased CPU work after a valid paginated tap resolves
and reports UI thread CPU time through the next draw. Android accepted the
request and report on device. API 35 skips the session (unit tested). The
combined Fast package and app unit test build took 10m 23s in WSL.

Keep this experimental. One control followed by one candidate cannot separate
ordering or scheduling noise from the hint effect. Repeat in reverse order and
confirm with an optimized variant before considering production use.

## Reader performance pass · Pixel 8 Pro · 2026-12-27

Use OSS Fast for the next round of comparative reader experiments. Warm the same
book and configuration in Fast's separate library. Compare stock and candidate
within that variant, then confirm the candidate on signed optimized Libre before
reporting a release result. In the prepared-turn study below, the gain to 100 px
was 24.89 ms in Fast and 23.37 ms with R8 enabled in Fast. Both exposed the late
handoff. That supports using Fast to choose variants. The ratio can change with
the workload. The optional instrumented input accepts `overviewTarget=fast`
or `libre` (default). The temporary read grant remains restricted to these two apps.

Unless labeled Fast, samples used signed Libre 76, renderer `935797d9`, Test user 11,
1008 × 2244. Each completed with a matching successful queue result and thermal
status zero. Revisions below identify the actual APK used for each comparison.

### First import and warm reopen

Use EPUBs with the same 1,200 short paragraphs in one or 300 XHTML files.
Give each cold import a fresh identifier, filename and title. First import starts
immediately before tapping the file in Android's picker. Warm reopen starts
immediately before launching a stopped process with a populated cache. Both end
at the matching final page-count and idle queue log entry. This measures time
to full pagination, including launch or import. Text can appear earlier.
Order was baseline A, candidate B and C, baseline D. In each round run the
single file cold and warm, then the 300 files cold and warm.

| Workload | `22d7893a` A / D | `3b2f45e2` B / C |
| --- | ---: | ---: |
| 1 file, 151 pages, cold | 1.262 / 2.225 s | 1.977 / 2.398 s |
| 1 file, warm | 1.284 / 1.515 s | 1.442 / 1.319 s |
| 300 files, 300 pages, cold | 6.699 / 6.647 s | 6.192 / 6.679 s |
| 300 files, warm | 1.132 / 1.126 s | 1.047 / 1.036 s |

Two observations per cell. Single-file cold import needs more samples, especially
after an upgrade. The second baseline was also slower than the first. The many-file
warm reopen gained about 88 ms on average. Its pagination-only intervals
(192 / 212 vs 202 / 209 ms) were similar. Avoid attributing the launch difference
to pagination. Four meminfo samples per many-file cold import reached 259 / 225
and 237 / 261 MiB PSS respectively. Sampling was too sparse to estimate peak
memory on the short launches. Requests 2804–2807, 2827–2830, 2837–2840, 2844–2847.

### Continuous reading

Vertical, first page of the single file (150 pages), stable pagination, six warmup
swipes, return to top, then three gfxinfo resets and batches of six alternating
600 px swipes (420 ms, 950 ms pauses). Requests 2813 and 2832.
The weighted scroll index removes repeated walks through prior items. Baseline
missed 9 / 1,635 frames (p99 15–16 ms) and `3b2f45e2` missed 12 / 1,601
(p99 16–17 ms). Median post-batch PSS was 144.7 and 139.4 MiB. No measured
frame-time improvement on this fixture.

### Caesar and memory

Repeated the rapid overview protocol below with `27d81795` after the allocation,
index and speech-state changes. Requests 2798–2799 and 2854–2855. Report medians
of post-batch process PSS and the Dalvik Heap allocated column in MiB. RSS and
PSS can include pages held by the allocator after objects become unreachable.
No forced collection or retained-heap census. The candidate had additional
fixture tabs in its library.

| Workload | Janky frames before / after | p99 ms before / after | PSS before / after | Allocated before / after |
| --- | ---: | ---: | ---: | ---: |
| Overview jumps | 20/1,731 → 21/1,809 | 18–24 → 21–25 | 205.5 → 202.2 | 42.8 → 39.6 |
| Overview swipes | 16/10,485 → 16/10,297 | 12–15 → 12–14 | 255.1 → 262.8 | 49.8 → 41.1 |
| Page turns | 41/3,073 → 31/3,059 | 17–18 → 16–18 | 229.7 → 218.7 | 49.3 → 39.7 |

Allocated heap decreased. Median swipe PSS increased by 7.7 MiB even though
the largest sample fell from 299.4 to 279.2 MiB. Rapid-jump jank stayed at
1.16%. The swipe endpoint can vary with fling velocity. All six jump and
six edge-turn batches returned to their expected screen crops.

### Paginated Read Aloud

Start on page 1 of the single-file fixture, with word highlighting enabled.
Use the local Android speech engine at normal pitch and speed. Restore the
original engine after each session. Confirm active playback and unchanged
pagination, reset gfxinfo after startup and measure the next 17 seconds.
Verify the changing word and sentence visually outside the sample.
Frames arrive intermittently on word boundaries. A high percentage here
describes those updates, not dropped audio or continuously animated frames.

| Build | Requests | Janky frames | p99 ms |
| --- | --- | ---: | ---: |
| `22d7893a` | 2816, 2817, 2850 | 150/336 | 42–48 |
| `3b2f45e2` replacement and page changes | 2834–2835 | 105/218 | 40–44 |
| `27d81795` localized word observation | 2852–2853 | 93/226 | 31–36 |
| `6796dde5` draw paragraph highlights | 2871–2872 | 9/115 | 46–85 |

On the same OneD fixture the reference dropped 54/108 frames and the final
pair dropped 9/115. The final pair rendered about half as many frames per
17 seconds of speech. The p90 interval from HandleInputStart to SyncQueued
fell from 23.7 ms to 5.7 / 8.7 ms. Rare long frames remain and the worst
batch p99 increased. Each sample has fewer than 120 frames, so the tail is
especially sensitive to a single stall. The word and sentence fills in the
four-line test paragraph matched the original line ends (x = 829, 922, 823,
433 px) on both final captures. These findings cover plain paginated paragraphs.
Pages with complex layout, author backgrounds or overlapping annotations still
use the span renderer.

### Fast iteration

WSL shared checkout, one Gradle worker, in-process Kotlin, offline, no persistent
daemon. First observed `:app:assembleOssFastRelease` plus Android test assembly
took 16m 44s with existing native build outputs. After a one-file Kotlin change,
`:app:packageOssFastRelease` took 4m 06s with release lint. The prior Libre R8,
Debug, instrumentation assembly and app unit test invocation took 16m 12s.
These invocations have different task lists. The historical Windows timings below
use a different build environment.

Checked the new Fast input path on the Pixel (request 2865), same Caesar fixture,
1,586 pages. One Fast run had 23/847 janky frames in jumps, 4/5,211 in swipes,
18/1,527 in turns. Fast has an independent, initially empty library. This smoke
test and the Libre samples above do not establish a conversion factor.

## Android 15 minimum · rapid overview jumps

Signed Libre 0.9.9-rc0 (76) on Pixel 8 Pro, Android Test profile, 1008 × 2244. Compare
`7116d66c` with `22d7893a` using renderer `935797d9` throughout. The candidate includes
the typography and overview spacing changes as well as the cache change. This comparison
cannot isolate the effect of any single change.

| Workload | Build | Android janky frames | Rate | Batch p99 | Median post-batch PSS |
| --- | --- | ---: | ---: | ---: | ---: |
| Rapid overview jumps | Reference | 17 / 1,643 | 1.03% | 16–25 ms | 184.6 MiB |
| Rapid overview jumps | Candidate | 20 / 1,731 | 1.16% | 18–24 ms | 205.5 MiB |
| Overview swipes | Reference | 19 / 10,280 | 0.18% | 12–15 ms | 197.8 MiB |
| Overview swipes | Candidate | 16 / 10,485 | 0.15% | 12–15 ms | 255.1 MiB |
| Page turns | Reference | 35 / 3,053 | 1.15% | 14–17 ms | 214.8 MiB |
| Page turns | Candidate | 41 / 3,073 | 1.33% | 17–18 ms | 229.7 MiB |

**Interpretation.** No clear improvement in rapid-jump frame times. Both signed builds
showed content in the sampled frames. On Debug the same burst exposed two consecutive
loading cards on the old cache. Both sampled cards displayed text with the new cache.
Screenshots can miss short stalls. A larger working set helps only for pages already
laid out during this session. Reopening with saved counts does not load all the pages.

Memory needs another look before release. The two swipe sessions had median PSS of
194.6 and 204.8 MiB on the reference and 274.8 and 218.3 MiB on the candidate.
Individual post-batch samples reached 271.3 and 299.4 MiB respectively. These are
samples, not peak or retained heap measurements. Verify the tradeoff on a second
device and measure cold pagination and warm reopen separately.

**Repeat for changes to pagination, caching or overview rendering.** Use the same
EPUB of *Julius Caesar and the Roman People* (82 spine files, 1,586 pages here,
SHA-256 `a8911a11462d7345c0e01c4ca627f8e0d4fd48d2fe53107322c0f67eef09d460`).
Supply a temporary read grant from the Debug test fixture `OverviewBenchmarkInput`.
Verify the signed reader, cover, orientation and page count. Wait for a stable
`DoxaPagination` ready token. Reject interrupted sessions, changed layouts and
thermal throttling. Thermal status was zero for all batches.

Run two sessions per APK. Inspect previews separately with screenshots. Warm each
workload, reset Android gfxinfo before each batch, omit captures during frame sampling
and use only the first application summary. Record meminfo afterwards. In each session
run three batches of 14 slider taps, four batches of 20 alternating-direction overview
swipes (48 ms per gesture with 320 ms between swipes) and three batches of five forward
and five backward edge taps (750 ms apart). Check the settled page after each jump
batch and the return to the starting text after each turn batch. Different swipe
distances can produce different pages. Compare equivalent workloads, not identical
swipe endpoints. Report startup, continuous scrolling and Read Aloud separately.

## Historical 0.9.5 reference

Signed Android 0.9.5 production builds on one Pixel 8 Pro in its Test profile. The reference is `a344d120` and the updated build is `b5fc065a`. Each row reports the measured runs. Small differences on this phone may be noise.

## Opening books

The 300-file book reopened in about a second on both builds. The updated worker reads anchors directly from parsed blocks and starts MathJax only when a file needs it. The main improvement was lower memory use near the end of preparation. The median cold import took 0.35 s longer. The one-file result is a single pair of runs.

| EPUB | Build | To final count (s) | Pagination only (s) | Peak PSS (MiB) |
| --- | --- | ---: | ---: | ---: |
| 1 file, cold | Reference | 6.81 | 6.35 | 396 |
| 1 file, cold | Updated | 7.50 | 7.03 | 269 |
| 1 file, warm | Reference | 1.21 | 0.42 | 157 |
| 1 file, warm | Updated | 1.30 | 0.53 | 159 |
| 300 files, cold | Reference | 12.31 / 13.46 / 14.15 | 11.81 / 12.78 / 13.58 | 322 / 270 / 283 |
| 300 files, cold | Updated | 13.81 / 13.63 / 15.21 | 13.25 / 13.15 / 14.66 | 263 / 309 / 304 |
| 300 files, warm | Reference | 0.98 / 1.02 / 0.97 | 0.19 / 0.16 / 0.18 | 151 / 150 / 150 |
| 300 files, warm | Updated | 0.99 / 1.04 / 0.97 | 0.15 / 0.19 / 0.17 | 154 / 144 / 153 |

The synthetic English EPUBs repeat passages about a river. Each run used a fresh book title and identifier. The content of each fixture stayed identical across revisions. Cold runs start with selecting the new EPUB. Warm runs start with relaunching a stopped app on the same book. Both end at the final page count with an empty pagination queue. Reading can begin earlier. The pagination column measures the current layout's start-to-ready interval.

PSS is proportional set size, which includes the app's share of shared memory. We sampled the process about once a second during startup and pagination. Short peaks can fall between samples. Slashes separate individual runs.

For the 300-file cold imports, the last PSS samples at the ready event were 215 / 199 / 194 MiB on the reference and 146 / 158 / 149 MiB on the updated build. That is a median reduction of about 50 MiB. Median sampled peak PSS went from 283 to 304 MiB. These samples include memory that the runtime may reclaim later.

## Reading and overview

| Workload | Build | Janky frames | Rate | Batch p99 | Median PSS (MiB) |
| --- | --- | ---: | ---: | ---: | ---: |
| Page turns | Reference | 11 / 591 | 1.86% | 18–22 ms | 146 |
| Page turns | Updated | 12 / 592 | 2.03% | 19–21 ms | 143 |
| Vertical scroll | Reference | 4 / 1,057 | 0.38% | 15–16 ms | 244 |
| Vertical scroll | Updated | 2 / 1,054 | 0.19% | 14 ms | 198 |
| Overview flings | Reference | 9 / 5,017 | 0.18% | 12–14 ms | 180 |
| Overview flings | Updated | 8 / 5,052 | 0.16% | 13 ms | 188 |

Wait for a stable process and a settled layout. Warm up with the same gestures, then reset Android gfxinfo before each batch. Count the application summary once per batch. Report Android's janky frames, the range of batch p99s and median post-batch PSS. Discard interrupted runs and layout changes. Android reported thermal status zero for every frame batch.

- **Page turns** use *War and Peace* at page 172 of 2,097. Two batches of six alternating edge taps with 950 ms pauses.
- **Overview** starts at the same position. Four batches of 20 horizontal swipes, each 626 px over 48 ms with 320 ms pauses. Reverse direction each batch. Exclude repositioning between batches.
- **Vertical scrolling** starts at the top of the one-file fixture. Two batches of six alternating 600 px swipes lasting 420 ms each, with 950 ms pauses.

Compare the same gesture across builds. The workloads have different frame counts and pacing. PSS here describes the process after each gesture batch. Heap collection timing can affect the readings. Two or four samples cannot establish long-term memory growth.

## Local Read Aloud

On the first page of the reopened single-file book, the interval from tapping Read Aloud to the first Android English TTS success event for the reader process was 2.42 s on the reference and 2.52 s on the updated build. One trial each. This measures the engine event. We did not record sound at the speaker.

## Edge tap startup

Pixel 8 Pro, Fast, Test profile, 120 Hz, portrait, *War and Peace* p172/2,097. Each run checked settled pagination, the same starting page, thermal status zero and battery saver off. After six warm-up taps we reset gfxinfo for each of four batches of six edge taps, alternating forward and back with 950 ms pauses. We collected frame history after each pair. No manual drags were measured.

First frame means the first recorded frame of a turn after a gap over 100 ms. Time runs from intended vsync to frame completion, not from physical contact. We counted first frames past Android's own deadline. Total jank uses the application summary once per batch. Off jumps directly to the page and produces very few frames, so compare misses per 24 taps rather than percentages of frames.

| Fast configuration | Test | Median first frame | First frames late | Total janky frames | Batch p99 |
|---|---:|---:|---:|---:|---:|
| Rolling Curl | #1947 | 20.7 ms | 23/24 | 24/1,183 | 19–21 ms |
| Off, same APK | #1958 | 31.5 ms | 24/24 | 25/84 | 32–38 ms |
| Prepare extra page when current page changes | #1950 | 14.9 ms | 7/24 | 24/1,175 | 28–30 ms |
| Prepare on settle, constant relative z-order | #1962 | 14.3 ms | 8/24 | 30/1,200 | 22–25 ms |
| Wait three frame callbacks, constant relative z-order | #1964 | 13.5 ms | 5/24 | 22/1,199 | 17–20 ms |

Separate traces showed Compose measuring new text during startup. Rolling Curl (#1946) spent 7–11 ms in three long measure/layout passes. With Off (#1959), three jumps spent 12–15 ms in layout alongside substantial input dispatch and recomposition. Off also changes the pager navigation path, so the difference does not isolate shader cost.

All three experiments delayed composing a page beyond the destination. The first moved 17 misses to frames 15–16 (zero-based). Waiting until settle left 15 misses near the end. The three-callback version still had 17 misses after startup. We restored the original Fast APK (#1965–1966). No production measurements here.

### Edge taps in Episteme and Doxa Debug

Episteme 1.0.62 on the same Pixel Test profile already had Tap to Turn Pages enabled. We verified forward and back on *War and Peace*, chapter I, pages 4 and 5 of 8. At 120 Hz after warm-up and reset, four batches of six alternating taps gave the following results.

| Episteme setting | Test | Median first frame | First frames late | Total janky frames |
|---|---:|---:|---:|---:|
| Realistic Page Turns off | #1974 | 31.1 ms | 24/24 | 25/49 |
| Realistic Page Turns on | #1976 | 19.9 ms | 21/24 | 36/1,902 |

Episteme reproduces the startup hitch. The passage, styling and pagination differ, and Episteme lacks Doxa's queue readiness signal. This comparison cannot quantify Doxa's contribution. Restored page 4 and the original settings (#1977).

For diagnosis we sampled Doxa Debug's main thread at a requested 500 µs interval during six alternating edge taps at p172 (#1984). We grouped ART method events by timestamp and took the first 150 ms from the first sampled dispatchTouchEvent of each tap as a startup window. Counts are inclusive stack observations. Sampling adds overhead and unchanged stacks may leave no new records. These counts cannot establish elapsed time or call counts.

* All six windows included pager measurement. Of 59 observations containing subcompose under measurePager, 58 fell in these windows. TextAnnotatedStringNode.measure appeared in five windows (36 of 45 observations). The stacks include SpreadBookPage, RenderFlexChildBlock and TextWithEmphasis during page composition.
* Of 128 observations in dispatchTouchEvent, 85 included HitPathTracker.dispatchChanges. Only five included getOffsetForPosition. Profile the full gesture path before attributing the hitch to character lookup.
* Of 196 observations in logCutoffIfNeeded, 195 included dispatchOnPositioned and only 19 were in startup windows. PaginatedReaderContent enables these checks in Debug after loading. Separate their cost from the regular layout registration callbacks when investigating animation frames.

### Debug edge tap timing

Pixel 8 Pro Test #1990, *War and Peace* p1148/2,097, 120 Hz, settled pagination, six warm-up taps, gfxinfo reset, then four alternating edge taps under atrace. The temporary Debug probes bracketed the text tap handler's highlight and link checks, EbookTaps.tap, the single-page SpreadBookPage call and the natural-height modifier's child measurement. Times in ms are main-thread elapsed intervals. The first two probes run inside Compose touch handling. The page calls in the first Choreographer frame after the tap can skip work internally.

| Tap | Compose touch down + up | Text hit check | Tap callback | First frame page calls | Time in those calls | First fresh text measure |
|---|---:|---:|---:|---:|---:|---:|
| Forward | 22.61 | 0.97 | 0.87 | 6 | 7.10 | 4.14 |
| Back | 14.38 | 0.50 | 0.56 | 4 | 2.14 | 4.30 |
| Forward | 33.81 | 1.32 | 1.41 | 4 | 4.55 | 4.39 |
| Back | 24.73 | 0.92 | 0.96 | 4 | 4.43 | 4.82 |

All four first frames revisited multiple slots before fresh paragraph measurement. On tap one the first fresh measure ran in lazy prefetch. On taps two through four it ran inside 13.5, 15.9 and 19.8 ms measure/layout passes. Those passes composed page 1147 on the backward turns and 1150 on the forward turn (one-based), one beyond the destination. This separates three costs that an optimization limited to paragraph measurement would leave partly or entirely intact. The touch totals include Compose dispatch and any scheduling delays. Debug instrumentation and the different passage preclude direct comparison with Fast. Restored the starting page and refresh setting, then verified the original Debug APK by SHA-256 (#1991).

### Rolling paragraph layout cache in Debug

Starting at 41c808f6, shared a 64-entry Compose TextMeasurer across ordinary paginated paragraphs, including nested flex children. Each measured result provided both drawing and hit-test geometry. Overview, vertical reading, URL paragraphs, highlighted paragraphs, note badges and ruby stayed on the existing path. Pager prefetch and visits warmed the cache. This experiment did not retain layouts from initial pagination or measure sustained turns into unread text.

Pixel 8 Pro Test, 120 Hz, *War and Peace* p1148/2,097, settled pagination, thermal status zero, battery saver off. Six alternating warm-up taps, a screenshot pair, then four batches of six alternating taps with a gfxinfo reset per batch. Read frame history after **each tap** because two Debug turns exceeded 120 entries (#1993 excluded). First frame uses the first frame of the latest sustained animation after a 100 ms gap. Times start at intended vsync. Total jank uses the app summary for all frames in each batch.

| Debug | Request | Median first frame | Late first frames | Janky frames | Batch p99 |
|---|---:|---:|---:|---:|---:|
| Original | #1994 | 24.54 ms | 18/24 | 34/1,989 | 22–30 ms |
| Cache with probes | #1999 | 26.23 ms | 24/24 | 49/1,987 | 25–28 ms |
| Cache without probes | #2002 | 25.38 ms | 23/24 | 50/1,982 | 25–31 ms |

The initial eligibility filter (#1996) missed this passage entirely. With expanded coverage (#1999), all 156 first layouts of newly mounted paragraphs during the 24 taps returned previously observed MultiParagraph identities. Median lookup time was 0.053 ms. Reuse worked, yet the clean build showed no overall improvement. The sample is too small to establish a systematic regression. Removed the prototype.

The central 90% of reading screenshots (p1148, p1149 and back) matched pixel for pixel on both variants. Overview screenshots (#1995, #2000) matched across the thumbnail strip, page number, selection of p1149, return and reopening overview. No flings. The instrumented cache passed 39 focused unit tests and seven Pixel tests (#2001), including pixel equality on remount, selection by long press, visible highlight and tap, internal link callback, overview reflow and restored hit testing. These are targeted checks on static states.

**Touch variance.** In #1996, summed Activity dispatch for DOWN and UP ranged from 6.25 to 35.57 ms across 24 injected taps. Main-thread CPU time ranged from 6.14 to 34.04 ms. The median elapsed minus CPU time was 0.84 ms (max 1.87 ms). DOWN alone varied from 3.46 to 26.03 ms. The active cache showed similar variation (#1999). A separate scheduler trace (#1998) found seven DOWN events starting Compose touch handling on CPUs 0–3, taking about 14–20 ms to the first trace end, and one starting on CPU 8 taking about 4 ms. Core placement and frequency are plausible contributors. The trace cannot establish causality or predict physical touch performance. Next isolate work done before the reader knows the gesture is a tap.

### Finger-down dispatch in Debug

Pixel 8 Pro Test, 120 Hz, *War and Peace* p1148/2,097. Used the rolling-cache experiment's per-tap recording protocol with the stock text renderer. Four batches of six alternating edge taps per run. All runs checked settled pagination and the starting page before measurement. Discarded #2006 after a continuity marker went missing, reopened the book and verified the starting state for #2007.

Temporary timestamps inside Activity dispatch measured the time until the pager recorded the press, the zoom handler, page and paragraph URL checks and the remaining work before dispatch returned. Times below are medians in ms. DOWN and UP are separate dispatch calls. Their combined time excludes the gap between them.

| Interval | Baseline #2005 | Skip unused link handlers #2007 |
|---|---:|---:|
| Activity entry through pager recording DOWN | 8.88 | 7.83 |
| Zoom initialization | 0.15 | 0.14 |
| After zoom initialization through end of DOWN | 2.71 | 1.03 |
| Whole DOWN | 13.93 | 10.29 |
| Whole UP | 5.09 | 4.63 |
| Combined per tap | 19.13 | 16.40 |
| Combined main-thread CPU time | 18.21 | 15.83 |

The initial pass on a page without links still converted the touch to window coordinates, walked the registered block map, transformed coordinates back to local positions, checked the line and logged the miss. The touched paragraph also ran its own interceptor. The interval from page lookup through paragraph miss logging took a median 1.65 ms. Neither handler ran on this passage after the change. The general tap also skips character lookup unless a URL was hit. The earlier dispatch interval varied independently, so the entire DOWN difference cannot be attributed to skipping link work.

In the earlier six-tap ART trace (#1984), 26 of 128 sampled dispatch stacks included Compose layout hit testing. A single stack contained up to 26 nested LayoutNode hit-test calls. This identifies work before gesture callbacks, without assigning all the time before the pager marker to hit testing. The scheduler observations above also apply when interpreting the spread.

| Debug build | Median first frame | First frame p90 | Late first frames | Janky frames | Batch p99 |
|---|---:|---:|---:|---:|---:|
| Original with probes #2005 | 29.70 ms | 35.75 ms | 24/24 | 48/1,980 | 29–31 ms |
| Change with probes #2007 | 28.51 ms | 35.10 ms | 23/24 | 45/1,986 | 27–34 ms |
| Original without probes #2009 | 30.33 ms | 36.90 ms | 24/24 | 52/1,971 | 27–32 ms |
| Change without probes #2010 | 28.91 ms | 40.04 ms | 22/24 | 44/1,979 | 27–32 ms |

First frames run from intended vsync to completion, so do not add these values to dispatch timings. Kept the change for the eliminated work and modest median improvements in both pairs. The first-frame tail worsened in the uninstrumented pair. These short runs do not establish a consistent tail improvement. The startup hitch remains.

The central 90% of screenshots at the starting page, next page and back matched pixel for pixel in both pairs. The final build passed 40 targeted unit tests and seven Pixel tests (#2011), covering link hit bounds, switching a paragraph between plain, highlighted and linked text, long-press selection, overview reflow and restored hit testing. No overview flings or optimized builds.

### Page-level touch target experiment

On b282d201 we placed one touch target above plain, single-page paragraphs and below the bookmark. It resolved the paragraph only on long press, using registered coordinates and the existing word selection logic. Pages with links, highlights, mixed content or ambiguous paragraph identities kept their original handlers. Overview also kept its own input path.

Sampled the main thread every 300 µs during six alternating edge taps per build on Pixel 8 Pro Test, *War and Peace* p1148/2,097. Counted nested LayoutNode.hitTest calls per sampled stack, excluding default-argument wrappers. The maximum observed depths for each tap were 27, 28, 28, 27, 28, 28 on the current renderer (#2014) and 21, 22, 22, 22, 22, 22 on the prototype (#2016). These sampled depths do not count every node visited. Even with the paragraph subtree bypassed, Compose still hit-tested the surrounding UI.

In separate timestamp runs, all 24 taps reached the prototype page handler (#2015). Median DOWN was 12.84 ms versus 10.29 ms in the earlier link-optimized run (#2007). These dispatch times vary with scheduling. Repeated the frame comparison without probes at 120 Hz using the same per-tap history, settled pagination, warm-up and four six-tap batches described above.

| Debug | Median first frame | First frame p90 | Late first frames | Janky frames | Batch p99 |
|---|---:|---:|---:|---:|---:|
| Current #2019 | 28.19 ms | 35.67 ms | 22/24 | 48/1,985 | 27–31 ms |
| Page target #2020 | 29.23 ms | 37.58 ms | 23/24 | 47/1,980 | 28–34 ms |

The reading area matched pixel for pixel at the starting page, next page and back. A long press on the same word produced matching selection handles and menu (#2013, #2017). Overview thumbnails, selecting the neighboring page and returning matched the retained reference (#1995, #2018). No overview flings. The prototype passed 40 focused unit tests and eight Pixel tests (#2021), including a guard that child input received no DOWN on the page target, long-press offsets, highlight taps, link hit bounds and overview reflow. Removed the prototype because the shorter path showed no frame benefit.

### Separating touch dispatch from turn startup

Pixel 8 Pro Test #2024, Debug at 0f376840, 120 Hz, *War and Peace* p1148/2,097. One temporary APK timestamped Activity dispatch, pager, zoom, tap routing and navigation in memory, flushing after each batch. Verified settled pagination, power and thermal state. Warmed up with six normal taps. Reset gfxinfo per batch and rotated the order of three conditions over three rounds of six alternating directions each. Both turning conditions called the same turnReaderPage function, including browsing and speech state, then animateScrollToPage with a 700 ms tween. The internal timer used no touch events. Touch-only used injected edge taps and returned at function entry before changing navigation state. It stayed on p1148 throughout. Verified each requested destination and all 36 completed turns.

| Median time or count | Timer | Touch only | Normal tap |
|---|---:|---:|---:|
| DOWN + UP dispatch | — | 20.44 ms | 20.68 ms |
| DOWN entry to navigation command | — | 22.67 ms | 22.78 ms |
| Command to first frame completion | 41.61 ms | — | 43.27 ms |
| First frame duration | 28.38 ms | — | 29.24 ms |
| Late first frames | 18/18 | — | 17/18 |
| DOWN entry to first frame completion | — | — | 65.41 ms |

Frame duration runs from intended vsync to FrameCompleted for the first gfxinfo frame whose HandleInputStart was at or after trial start (command entry for timer, Activity DOWN entry for taps). Frame completion is a proxy for response, not a measurement of visible pixels. Every actual turn missed at least one of the first two deadlines. Touch-only recorded a frame starting within 100 ms on just 5/18 trials, versus 3/18 in the preceding 100 ms. The periodic Debug FPS overlay can also draw. No turn-frame metric is assigned to these isolated frames.

Normal touch dispatch ranged from 7.94 to 37.13 ms. Median thread CPU time was 19.77 ms. Dispatch returned before the navigation command on all 18 trials. Splitting normal taps by dispatch time, the faster and slower halves reached the command in 13.69 and 27.75 ms respectively, yet median first frame durations were 28.89 and 29.60 ms. The pager's Y update and zoom setup took 0.10 and 0.17 ms. Synchronous browsing and speech setup together took 0.36 ms on normal turns and 0.66 ms on timer turns. This does not measure later work triggered by those state changes.

Input delays the command. The animation also starts late independently of input. The timer's first frame spent a median 13.86 ms from AnimationStart to PerformTraversalsStart. Investigate that interval with timer-driven turns. These isolated turns cannot explain interruption of ongoing motion. Removed probes and verified the restored Debug APK (#2025).

## Timer turn startup and pager prefetch

On Pixel 8 Pro Test, Debug at 120 Hz, the 13.86 ms interval in #2024 includes work that Compose performs inside the animation callback. In #2027, matching Android trace slices by frame vsync ID showed nested measure and layout on the UI thread. Five of six turns measured fresh text. On those five the median layout took 27.81 ms, including 9.25 ms composing, 3.96 ms applying changes and 8.88 ms measuring text. Ordinary recomposition outside layout took 3.31 ms. The remaining turn took 9.4 ms in animation without fresh text. Second frames took 3.14–6.29 ms in animation without fresh text. These are separate medians under tracing overhead. The traced first animation median was 30.94 ms, so these times cannot be used to divide up the original 13.86 ms.

For #2032, one temporary Debug APK on 0ac54efb switched between the existing pager and a prototype that pinned both immediate neighbors and changed beyondViewportPageCount from one to zero during scrolling in reading mode. The goal was to let prefetch handle the next page beyond the destination. Both modes used Unrestricted battery usage for Doxa Debug. No separate battery comparison. Six warmed batches of six timer turns in ABBAAB order alternated between pages 1148 and 1149 of 2097 in War and Peace. Pagination was complete, power saver off and thermal status normal. All 36 turns reached their targets without touch. Same frame definitions as #2024, with system tracing off.

| Median or count | Existing | Prototype |
| --- | ---: | ---: |
| Command to HandleInputStart | 25.33 ms | 13.64 ms |
| Intended vsync to HandleInputStart | 2.66 ms | 11.87 ms |
| AnimationStart to PerformTraversalsStart | 17.88 ms | 13.84 ms |
| HandleInputStart to SyncQueued | 22.14 ms | 17.42 ms |
| Command to first frame completion | 49.17 ms | 37.22 ms |
| First frame duration | 29.66 ms | 35.94 ms |
| Late first frames | 18/18 | 13/18 |
| Later misses within one second | 15 | 18 |
| Full batch janky frames | 52 | 52 |
| Turn completion | 708.29 ms | 723.73 ms |

The prototype began processing a frame sooner after the command but further past its intended vsync. That explains how response and frame duration can move in opposite directions. Completion does not establish when the page first moved. The prototype did not clearly improve smoothness and was removed.

In #2037, page markers confirmed the extra work on five turns. Moving from 1148 to 1149 composed 1150. Returning to 1148 composed 1147. All five measured fresh text in the first animation callback. The callback with no new page took 10.39 ms. Four callbacks started on CPU 8 at a reported 2.15 GHz and still took 14.34–23.00 ms with at most 0.60 ms off CPU. The slowest started on CPU 7 at 0.40 GHz and took 32.83 ms, including 2.02 ms off CPU and a migration to CPU 8. Core speed may amplify the cost. Scheduler traces cover the callback itself and cannot exclude wake latency before it. Frequency events do not measure actual instruction throughput.

In #2038 the prototype recomposed four to six page wrappers on the first frame. Text measurement began 687–706 ms after animation callback entry, versus 8–41 ms on the existing pager in #2037. In the untraced #2032 data, misses grouped by frame start fell from 19 to 15 in the first 100 ms but rose from 6 to 14 at 600–800 ms. Next try preparing the incoming neighbor incrementally during the middle of the turn, measuring misses at both ends and tracking the first actual offset change.

## Preparing the next page during motion

Pixel 8 Pro Test, 120 Hz, Doxa Debug on 110fff63, War and Peace, Classic Curl, 700 ms, default Optimized battery setting. Both variants in each APK used the same timer and a snapshot observer for the first nonzero pager offset. The observer records when the change reaches the coroutine. It cannot time presentation on the display. The first completed frame can precede that observation. Each batch followed a verified warmup and frame reset with stable pagination, no touch during the timed turns and checked destinations. Count misses by HandleInputStart relative to command entry, against each frame's own deadline. Full batch counts include frames outside the one-second trial windows.

The first prototype kept the previous experiment's pinned neighbors and smaller moving pager window. It requested lazy precomposition and premeasurement of the page beyond the target after 30% of the animation. This required access to Compose Foundation internals. In #2047, six batches in ABBAAB order alternated pages 1148 and 1149. All 18 requests completed 218–234 ms after command entry.

| Median or count | Existing | Mid-turn request |
| --- | ---: | ---: |
| First observed offset change | 44.89 ms | 34.08 ms |
| First frame completion from command | 46.37 ms | 30.61 ms |
| First animation interval | 15.61 ms | 11.89 ms |
| Turn completion | 708.11 ms | 719.99 ms |
| Late first frames | 18/18 | 14/18 |
| Misses in first 100 ms | 18 | 14 |
| Misses at 100–600 ms | 3 | 3 |
| Misses at 600–800 ms | 9 | 9 |
| Misses at 800–1000 ms | 9 | 4 |
| Full batch janky frames | 55 | 56 |

Trace #2045 explains why a completed request is insufficient evidence of useful work. The requested page was already available on this alternating route. The six explicit premeasure slices took about 0.01 ms or less each. Near the finish, the pager's keepAroundItems path composed the **departing** page, which becomes the new neighbor. Text measurement followed. The first frame dump missed part of the trace run, so only the untraced comparison contributes frame statistics. The experiment changed both the pager window and prefetch. No gain can be assigned solely to the explicit request.

The second prototype also pinned the departing page. In #2049, each route had 12 turns per mode, in six-turn batches. The loop alternated 1148 and 1149. The longer route went three pages forward to 1151 and three back. Batch order was loop A/B, longer B/A/A/B, loop B/A, with A the existing pager.

| Median or count | Loop A | Loop B | Longer A | Longer B |
| --- | ---: | ---: | ---: | ---: |
| First observed offset change | 61.50 ms | 34.71 ms | 42.74 ms | 44.73 ms |
| First animation interval | 25.05 ms | 12.78 ms | 5.52 ms | 14.08 ms |
| First frame duration | 54.88 ms | 22.99 ms | 24.37 ms | 35.85 ms |
| Late first frames | 12/12 | 12/12 | 10/12 | 12/12 |
| Misses in first 100 ms | 13 | 12 | 13 | 17 |
| Misses at 100–600 ms | 6 | 0 | 4 | 2 |
| Misses at 600–800 ms | 8 | 13 | 8 | 12 |
| Misses at 800–1000 ms | 1 | 2 | 2 | 0 |
| Full batch janky frames | 40 | 39 | 43 | 46 |

In #2050 the longer route no longer showed the same departing-page composition under keepAroundItems. Compose's own prefetch was active before some explicit requests, sometimes preparing a page farther ahead. The explicit requests did little measurement work. Scheduling an extra request did not control when Compose spent its time.

The baseline varied substantially between runs. Compare within each route and build. The longer route regressed and both routes had more finish misses. Neither prototype qualifies as a fix. Removed all experimental code. Rolling Curl and Off validation and an upstream explanation remain gated on a successful candidate.

## Pager window and page stacking

On 51da9327, Pixel 8 Pro Test at 120 Hz, Debug, Classic Curl, 700 ms and Optimized battery, #2054 compared four modes in one temporary APK. Each batch issued three timer turns from War and Peace 1148 to 1151 followed by three back to 1148. All 72 commands reached their destinations with no touch events during measurement. The same pagination, warmup, thermal and refresh checks as the previous experiment applied. No explicit pinning or prefetch. Batch order ABCD CDBA DACB.

- A kept the existing one page beyond each side of the viewport.
- B changed that count to zero during scrolling and back to one on settling.
- C kept zero throughout. Compose's own prefetch was still active.
- D kept one throughout and replaced the per-frame stacking calculation with a constant per-page value during ordinary reading. Subtracting the same pager position from every sibling leaves their relative ordering unchanged. The curl still reads the offset during drawing.

A remembered marker keyed by slot distinguished first entries from repeat executions of the pager item body. Counts cover command entry to the next command or end of batch. They include offscreen items and do not imply full text layout or committed frames. The middle interval covers 100–600 ms. End counts begin at 600 ms. Frame misses are grouped by frame start during the first second as in the preceding study.

| Metric across 18 turns per mode | A | B | C | D |
| --- | ---: | ---: | ---: | ---: |
| New slot entries from 600 ms onward | 0 | 24 | 0 | 0 |
| Repeat item executions in the middle | 5355 | 3927 | 3226 | 0 |
| Repeat item executions overall | 7043 | 5311 | 4201 | 72 |
| Median UI thread CPU per turn, ms | 454.04 | 436.26 | 419.68 | 388.08 |
| Median first observed offset, ms | 39.02 | 38.26 | 39.99 | 41.45 |
| Misses in first 100 ms | 19 | 11 | 20 | 22 |
| Misses at 100–600 ms | 5 | 5 | 7 | 5 |
| Misses at 600–800 ms | 10 | 19 | 7 | 12 |
| Misses at 800–1000 ms | 2 | 3 | 2 | 0 |
| Full batch janky frames | 55 | 58 | 59 | 59 |

B recreated the departing page on all 18 turns and a page two positions beyond the destination six times. With A, during one 1149 to 1150 turn, pages 1148 through 1152 each ran the item body 60 times in the middle half-second. The stacking modifier read currentPage and currentPageOffsetFraction in composition even though relative order was invariant. D eliminated these middle executions. The original reader already has a fixed window, so B explains a prototype regression only.

In #2056 a second Debug build removed the item counters and page trace markers while retaining identical command and offset probes. Batch order ADDA DAAD, 24 turns per mode. UI thread CPU is the change in threadCpuTimeNanos from command to animation completion. Middle frame work is the per-turn median HandleInputStart to SyncQueued at 100–600 ms, then the median across turns.

| Median or count | Existing | Constant stacking |
| --- | ---: | ---: |
| UI thread CPU per turn | 453.83 ms | 418.82 ms |
| Middle frame work | 4.02 ms | 3.34 ms |
| First observed offset | 42.05 ms | 45.57 ms |
| Command to first frame completion | 40.23 ms | 46.80 ms |
| Late first frames | 18/24 | 21/24 |
| Misses in first 100 ms | 24 | 26 |
| Misses at 100–600 ms | 12 | 10 |
| Misses at 600–800 ms | 11 | 14 |
| Misses at 800–1000 ms | 7 | 2 |
| Full batch janky frames | 83 | 80 |

All six settled edge-tap screenshot pairs matched outside the Debug FPS overlay. No intermediate curl or other style validation. CPU work fell in both comparisons, but startup did not improve and overall misses were mixed. Removed the experiments. Next separate work before the first offset change from actual first-frame presentation, including the delay to the first animation callback. Keep the current pager window as the control.

## First animation callback and first moving frame

Pixel 8 Pro Test on d37988d1, Classic Curl, 700 ms, Optimized battery setting, Debug at 120 Hz. Each comparison used one temporary APK and eight six-turn batches in ABBA BAAB order. A was the ordinary pager with a forwarding frame clock. Both modes retained the original pager window and stacking order. Timers went three pages forward from War and Peace 1148 and three back. Same readiness, warmup and deadline checks as the pager experiment.

Time starts at reader command entry. Logged timer dispatch, navigation setup, the first five Compose frame requests, callback entry and exit, coroutine resumption, offset observation and the first Classic Curl draw with a fractional page position. Each moving draw was matched to the Android frame containing it between HandleInputStart and SyncQueued. DisplayPresentTime is Android's reported presentation time, not a camera observation. The callback observer and frame clock wrapper add overhead. Medians are calculated separately. A callback can run during a frame before the requesting coroutine resumes.

In #2060 the regular path took a median 1.31 ms from timer firing to command entry, 8.19 ms from command to requesting the first frame and 3.86 ms from request to callback. The UI thread consumed 3.65 ms of CPU during that last interval, including other work on the thread. The callback itself took 0.31 ms, followed by 9.23 ms until the awaiting coroutine resumed. The first tick set time zero without moving the pager on all 24 turns. The first nonzero offset at frame-clock return occurred on tick two in nine cases and tick three in 15. Median callback entry to moving draw took 29.39 ms. Presentation followed draw by 25.11 ms.

B supplied a synchronous initial timestamp and used the normal clock thereafter, keeping timestamps increasing. In 13/24 trials the next frame timestamp was already behind that initial timestamp and had to be clamped. The first request came earlier in B even before the treatment, so the command-to-callback difference overstates the benefit. From first request to presentation the medians were 59.45 and 58.03 ms.

| #2060, 24 turns per mode | Regular | Immediate time zero |
| --- | ---: | ---: |
| First callback from command | 12.86 ms | 3.17 ms |
| Moving draw | 42.26 ms | 38.45 ms |
| First moving frame presented | 67.74 ms | 63.77 ms |
| Presentation p90 | 78.28 ms | 86.23 ms |
| Late moving frames | 17/24 | 19/24 |
| Misses within one second | 60 | 53 |
| Full batch janky frames | 84 | 79 |

In #2062 B combined the synchronous first tick with a one-pixel minimum displacement on the same 700 ms easing curve. It moved on the first tick in 24/24 cases, versus none for A. Median time inside that callback rose from 0.32 to 7.96 ms (p90 27.06 ms in B). From first request to presentation, medians were 55.98 and 55.21 ms. Moving work earlier changed when the observer ran relative to drawing. Using observer time alone would have overstated the response improvement.

| #2062, 24 turns per mode | Regular | Immediate first pixel |
| --- | ---: | ---: |
| First callback from command | 12.58 ms | 3.03 ms |
| First observed offset | 43.32 ms | 19.45 ms |
| Moving draw | 38.96 ms | 33.10 ms |
| First moving frame presented | 63.98 ms | 61.29 ms |
| Presentation p90 | 78.36 ms | 83.98 ms |
| Late moving frames | 21/24 | 24/24 |
| Misses within one second | 55 | 53 |
| Full batch janky frames | 84 | 76 |

All 96 timer turns reached the expected page without touch during measurement. Each comparison also matched six pairs of settled screenshots after edge taps outside the FPS overlay. Intermediate curl frames and other styles were not validated. Neither experiment reliably improved startup. Reverted both. Next trace the first nonzero scroll delta through pager measurement, draw and presentation, separating the costly turns by whether a new neighbor was needed.

## Inverse curl mapping experiment

On 2026-12-21 we tested a per-frame, one-row texture of material-column bounds on Doxa Fast. The shader retained the original perspective interpolation, shading and a fallback search for rounding discrepancies. The prototype allocated a bitmap and sampler per frame. We kept the original renderer after the test.

Pixel 8 Pro Test at 120 Hz, portrait, dark paper, *War and Peace* p172/2,097. In order, requests #1927, #1934, #1936 and #1939 ran original, lookup, lookup and original. Each run used a confirmed settled layout, six warm-up taps, then four separately reset batches of six alternating edge taps 950 ms apart. Thermal status stayed at zero at the checks. We used normal installation and did not force an ART compilation mode.

| Fast renderer | Janky frames | p50 ms | p95 ms | p99 ms | GPU p99 ms | PSS MiB |
|---|---:|---:|---:|---:|---:|---:|
| Original | 48/2,350 | 10 | 16 | 24 | 12 | 195 |
| Column lookup | 47/2,356 | 7 | 14 | 23.5 | 10 | 216 |

Timing columns are medians of eight batch percentiles. Batch p99 ranged from 21–31 ms and 20–26 ms respectively. PSS is the median after each batch and can vary with collection timing. The rolling frame histories retained 33 late frames across both builds. Of those, 32 were the first frame following a gap over 100 ms. The histories do not cover every frame counted in the summary.

For visual checks #1928 and #1935 we held six drag positions in each direction at y=1100. Forward x positions were 805, 655, 490, 340, 185 and 90 from 920. Reverse positions were 193, 344, 506, 665, 808 and 921 from 90. All 12 pairs matched exactly across the full 1008 × 2244 RGB images. This comparison excludes spreads, other display sizes and intervening frames.

## Fast development build

On 2026-12-21 we compared the ea77f374 reader on a Pixel 8 Pro in Test at 120 Hz. Use Fast for gesture development and confirm results on signed production. Debug includes its default FPS overlay and rendered substantially more frames during the edge-tap test.

Each row covers four batches after warm-up on *War and Peace* from p172/2,097. We checked the rendered page, pagination readiness, stable process and layout, and thermal status 0. Each batch started with a gfxinfo reset. Turns used six alternating edge taps 950 ms apart. Overview used 20 swipes of 626 px over 48 ms with 320 ms pauses, reversing direction each batch. The page can drift between batches. Percentiles are ranges of Android's batch summaries. Memory is median post-batch PSS.

| Gesture | Build | Janky frames | p50 ms | p95 ms | p99 ms | MiB | Queue |
|---|---|---:|---:|---:|---:|---:|---:|
| Turns | Debug | 52/1,996 (2.61%) | 7–8 | 14–16 | 24–32 | 336 | #1908 |
| Turns | Fast | 24/1,179 (2.04%) | 7–10 | 12–17 | 21–25 | 259 | #1897 |
| Turns | Production | 24/1,180 (2.03%) | 8–10 | 14–19 | 19–25 | 218 | #1882 |
| Overview | Debug | 45/4,940 (0.91%) | 6–8 | 13–14 | 16–23 | 308 | #1914 |
| Overview | Fast | 11/5,055 (0.22%) | 5–6 | 11 | 14–15 | 249 | #1898 |
| Overview | Production | 7/5,215 (0.13%) | 5 | 10 | 12–14 | 227 | #1883 |

These are development comparisons under existing Android compilation states. We did not force identical ART compilation, test vertical scrolling or establish statistical equivalence. The timed Fast APK preceded the launcher badge and shell profiling manifest. The final APK opened the book and the launcher showed the blue FAST badge (#1918 and #1920). Both Fast APKs contained the same native libraries as production.

### Windows build measurements

On a 16 GB host the first Fast assembly took 8m47s with existing native outputs. Three successive edits to a temporary Kotlin function took 34–36s in Fast and 18–19s in Debug. The retained production build of ea77f374 took 7m07s including 5m47s in R8 on a different edit. No clean build or matched production edit was run.

A second Fast trial using a string-returning function took 35/31/32s with the usual daemons and 32/29/26s with two workers and Kotlin in process. The latter started with a fresh daemon. Each series excludes its initial build. Median Java private working set after each edit fell from 5,084 to 3,328 MiB. Median system-wide page input fell from 489 to 57 MiB per build, including mapped files. Page output varied from 0–383 and 11–870 MiB respectively. Daemon age and other workloads can affect both. Use the [local command](../../BUILDING.md#build-and-test) as an option on memory-constrained hosts.

## Prepared page turns in Agent δ

Tap the Home logo ten times, enable **Experimental page turns** and press OK. The switch starts off each process and is independent of the simulated cloud transfers. Extra taps outside the dialog and Back leave it open. Double-tap Doxa-tan to cycle through the job gallery.

On Android 13 and later, a single-page animated EPUB edge tap can use the two adjacent pages already placed by the reader. The controller samples the normal easing curve for Android's expected display time, relative to the command. It changes the curl offset while keeping the pager slots fixed and commits the target once under the pager scroll lock. The graphics layer cancels the physical slot translation. The curl renderer receives the virtual position. Drags, keyboard turns, two-page spreads, overview, disabled animation and unsupported configurations keep the existing behavior.

### Pixel 8 Pro comparison

Test user 11, *War and Peace* p168/2,097, 1008 × 2244, 120 Hz, Rolling Curl 400 ms. Each batch verified the page, stable completed pagination session, process, thermal status 0 and low power off. Two warmup turns preceded a frame reset. Twelve measured injected edge taps went three pages forward and three back twice. Each build ran stock, experimental, experimental, stock in the same installed APK. Fast used its normal configuration. A local Gradle init script enabled R8 and resource shrinking for the second Fast APK without changing production signing, package or build settings.

A temporary draw listener sampled signed slot travel in whole pixels before draw. Match each threshold to the first traversal reaching it and use Android's DisplayPresentTime. These are elapsed milliseconds from the reader command, excluding gesture recognition. They measure animation progress, not optical movement of a particular glyph. Late means FrameCompleted exceeded FrameDeadline among matched frames submitted within one second of the command. A late first frame is the first moving traversal missing its deadline. The finish column counts late submissions starting at 340 ms by SyncQueued time.

| Build and path | Queue requests | First px | 8 px | 100 px | 990 px | First late | Finish late | Total late |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Fast stock | 2122, 2132 | 44.01 | 59.06 | 108.82 | 367.99 | 14/24 | 1 | 18/1154 |
| Fast prepared | 2126, 2130 | 42.99 | 42.99 | 83.93 | 343.64 | 0/24 | 21 | 21/1107 |
| R8 stock | 2134, 2139 | 47.54 | 60.18 | 109.26 | 368.22 | 13/24 | 0 | 16/1157 |
| R8 prepared | 2136, 2137 | 44.66 | 44.66 | 85.89 | 345.16 | 0/24 | 18 | 18/1111 |

All 96 commands settled on their intended page. The first sampled displacement grew from 1 px to about 15 px. First movement advanced only 1–3 ms at the median, while substantial movement came 23–25 ms sooner. The clock shifts the motion forward, so the change in 100 px timing cannot be credited entirely to CPU savings. The 90th percentile to first motion fell from 53.22 to 46.65 ms in Fast and 53.12 to 46.69 ms with R8.

All 39 late prepared frames came after the last animation sample at 1,007 or 1,008 px. The listener stops at commit, so the captures cannot tell whether users perceive a final hitch. Total deadline misses did not improve. Keep the switch off by default. Next isolate pager commit and neighbor preparation from the last visual update. Check rapid reversals and interruptions, Classic Curl, Off, selection, links, highlights and overview before promoting this. No physical touch or production tail-latency claim.

Both benchmark APKs used the same temporary probe and preceded the final guard for easing rounding to exactly 1. The installed development build drops the probe and commits immediately at that boundary. No release package was installed.

## Prepared turn handoff in Fast

On c964c49c the experimental reader keeps the pager fixed until the final tick. Its handoff changes the current page, adds a new neighbor to the pager window and releases the scroll lock. Releasing that lock publishes the new settled page, including changes to zoom and preview ownership. These experiments varied when those operations ran. All used Fast and the Agent δ toggle on Pixel 8 Pro Test, Rolling Curl, 400 ms, 120 Hz, thermal status 0. The unchanged reference here is the experimental path, not stock.

Each successful request verified the same rendered page 168/2,097 of *War and Peace*, stable process and completed pagination session. After a forward and reverse warmup and a frame reset, twelve injected edge taps went three pages forward and three back twice. Instrumentation sampled movement through 350 ms after the turn, delaying log formatting until then. Times are medians in ms from command to Android presentation of at least the indicated displacement. Commit CPU measures the synchronous change of position and forced pager update on the UI thread. It excludes earlier preparation and later drawing. Dispatch lag measures intended vsync to Android input handling for the first submission after commit starts.

Count all completed frames with SyncQueued within one second of the command, including frames lacking valid presentation times. Only valid display timestamps qualify for progress. A miss means completion after the frame deadline. Gaps count consecutive presentations over 12 ms apart among submissions through 350 ms. These gaps can occur without a reported missed deadline. Each row below has 12 turns.

| Requests and condition | Commit CPU | Dispatch lag | First px | 100 px | Late first handoff | All misses | Gaps |
|---|---:|---:|---:|---:|---:|---:|---:|
| 2150–53 reference | 15.74 | 11.67 | 42.54 | 84.53 | 12 | 12 | 2 |
| Prepare during motion | 3.29 | 2.21 | 44.36 | 86.06 | 5 | 9 | 13 |
| Post commit to main queue | 16.00 | 11.47 | 42.95 | 83.51 | 12 | 12 | 4 |
| Prepare and post | 3.30 | 1.96 | 43.27 | 83.21 | 7 | 9 | 13 |
| 2155–56 both neighbors after 140 ms idle | 3.14 | 1.92 | 45.19 | 83.70 | 4 | 18 | 2 |
| Same, settle two ticks later | 3.54 | 1.12 | 43.59 | 84.62 | 3 | 13 | 2 |
| 2158–59 stagger neighbors, stable stacking | 3.75 | 4.13 | 43.61 | 85.40 | 10 | 19 | 3 |
| Same, settle two ticks later | 3.68 | 1.64 | 46.31 | 81.98 | 1 | 13 | 1 |
| 2161–62 split composition and measurement, settle two ticks later | 4.02 | 2.28 | 43.22 | 84.48 | 5 | 7 | 3 |
| Same, settle 25 ms later | 3.80 | 2.09 | 44.48 | 82.43 | 6 | 7 | 4 |

In the first APK the four conditions rotated across turns and starting positions. Preparation requested the page just beyond the destination at 28% elapsed animation time. Preparation finished before commit every time. It removed about 12 ms from the synchronous update but introduced additional missed display intervals during the curl. Posting deferred the commit by only about 0.09 ms. Preparing both possible neighbors at idle often transferred misses to the idle frames. Splitting requests for composition and measurement 45 ms apart reduced that cost. The split trial included one 97 ms first movement. Later builds changed multiple factors, so compare individual interventions only within each APK.


### Same-APK confirmation

Requests 2164–67 ran reference, candidate, candidate, reference. Both used the same derived check for whether a slot owns zoom. The candidate used stable page stacking, split idle preparation for pages two slots away in both directions and two frame-clock ticks before unlocking the pager. The first two turns in every batch were excluded. All 48 measured turns reached their targets.

| Median or count | Reference | Candidate |
|---|---:|---:|
| Command to first pixel | 43.11 ms | 45.57 ms |
| Command to 100 px | 85.09 ms | 83.53 ms |
| Command to 990 px | 343.66 ms | 344.91 ms |
| First full-width presentation with valid timestamp | 423.46 ms (22) | 413.54 ms (24) |
| Commit UI CPU | 17.65 ms | 3.47 ms |
| Dispatch lag | 14.31 ms | 1.95 ms |
| Worst frame in each turn, intended vsync to completion | 23.99 ms | 17.40 ms |
| Late first moving frames | 1/24 | 1/24 |
| Late first handoff frames | 21/24 | 8/24 |
| Late frames after 500 ms | 0 | 7 |
| All missed deadlines | 23/1,118 | 22/1,249 |
| Turns with at least one miss | 22/24 | 17/24 |
| Presentation gaps over 12 ms through 350 ms | 3 | 3 |

The candidate reduces the severity of the worst stall and preserves progress to 100 px. First movement was 2.46 ms slower at the median. The misses after 500 ms coincide with additional offscreen work. The small difference in total misses is unconvincing. Every batch's deadline count matched Android's jank summary. These are warmed, spaced commands on one book. They cannot establish rare-jank, rapid-input or physical-touch behavior.

Removed the temporary probes and prototypes. The candidate relied on private Foundation APIs, prepared two extra slots and deferred settled state. Next isolate page subtree composition from measurement and first drawing. Aim to reduce the work of constructing a page instead of moving a complete preparation request elsewhere in the turn. Separately, a future build comparison should alternate Fast and optimized installations before attributing timing differences to R8.
