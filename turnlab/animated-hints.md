# What changes on the first moving frame?

Follow-up [stationary frame tests](stationary.md) isolate the effect of the View's initial redraw and test its converse in Compose.

On the Pixel 8 Pro, hinting at DOWN and UP moved the first displayed pixel **7.31 ms earlier** on the median 400 ms turn. First moving frame deadline misses fell from 19/24 to 4/24. The opening jump from 1 to 9 px disappeared in the hinted sample. The remaining misses matter because they leave little margin for real book content.

## Pager comparison

Medians in ms from the UP event unless otherwise specified. The [48 turns](evidence/animated-hints.csv) came from successful batches 2270–2273 in baseline, both, both, baseline order. Baseline opened no hint session. Both used the [instant experiment's hint mechanism](hints.md) and reported command-to-first-moving-draw thread CPU time after traversal. No idle frame loop ran.

| Measure | Baseline | Both |
|---|---:|---:|
| Main thread CPU from command to moving draw marker | 17.04 | 8.23 |
| Longest owner measure/layout duration before that marker | 6.02 | 1.99 |
| Render sync queued | 31.34 | 22.67 |
| GPU completion | 38.39 | 31.91 |
| First displayed movement (1 px) | 58.40 | 51.10 |
| First movement p90 | 62.77 | 59.44 |
| At least 8 px | 73.97 | 67.80 |
| At least 100 px | 123.99 | 117.76 |
| Full width | 440.63 | 434.53 |
| First moving frame deadline margin | −2.61 | +2.69 |

The longest layout started on CPUs 4–8 in 3/24 baseline and 24/24 hinted turns. Mean per-turn share of that layout's running time on those cores rose from 13.4% to 100%. All hint and work report calls returned success. Four hinted frames missed despite that placement.

The first 100 ms of motion had no further deadline misses. Neither arm showed a presentation interval over 12.5 ms (1.5 refresh periods) in that window. Evenly spaced presentations can still advance unevenly through the animation. Four baseline turns went from 1 straight to 9 px. All hinted turns started 1, 4, 9 px. This is evidence for smoother starts on this workload. It cannot establish zero jank.

## What survives removing the pager?

A second build added a full-width View control. The [48 control turns](evidence/animated-controls.csv) ran in the order below, 12 per arm, tickets 2274–2277. Keep these comparisons within this build. Each arm ran in one block, so small differences may reflect run order and tap phase.

| Path | CPU to draw | UP to sync | Sync to GPU completion | UP to GPU completion | UP to display | First late |
|---|---:|---:|---:|---:|---:|---:|
| View with ValueAnimator | 4.06 | 17.88 | 1.88 | 20.08 | 49.52 | 0/12 |
| Three prepared Compose layers, no hints | 9.71 | 24.00 | 9.67 | 35.31 | 53.88 | 2/12 |
| Pager with both hints | 8.57 | 22.97 | 8.22 | 31.98 | 51.98 | 1/12 |
| Pager baseline | 15.93 | 29.04 | 8.98 | 37.23 | 57.39 | 10/12 |

Each column is a separate median. Sync to GPU completion includes render thread work and waiting. It does not measure GPU execution time alone.

Prepared layers remove lazy page creation and pager scrolling from the moving frame. They save 6.22 ms of main thread CPU versus the unhinted pager, yet still use 5.65 ms more than the View. This complements the [direct SubcomposeLayout control](staging.md#does-it-require-a-pager), which retained most immediate layout work.

**Frame order differs.** The View invalidates on the initial animator update even at zero displacement. All 12 View turns submitted a stationary frame after UP and presented it before movement. Median sync to GPU completion for that frame was 5.23 ms. In nine turns it completed before the moving frame queued sync. Both Compose paths first submitted at 1 px. The fixed path updates a graphics layer from Animatable. It has no explicit redraw at zero displacement.

This makes the first moving frame the second submission for View and the first for Compose. An earlier submission could absorb renderer startup work. The traces establish order, not causation. The drawing commands and animation drivers also differ. The hinted pager trailed View by 11.89 ms at GPU completion and 2.46 ms at display. A useful causal test would suppress only the View's zero-displacement invalidation while preserving the animator start time and easing. If the sync-to-completion advantage persists, deprioritize the early submission explanation.

## Method and replay

Pixel 8 Pro Test profile, 120 Hz, thermal status 0, optimized release. Each batch used two warmups then 12 held taps targeting 60, 90 and 120 ms in both directions, 1.5 s between starts. Each path slides a solid color boundary through 1008 px with FastOutSlowIn easing. These are synthetic pages.

The analyzer matches each moving decor draw marker to a traversal and its vsync ID, then follows the frame to SurfaceFlinger display completion. Positions are rounded pixels. This estimates presentation without measuring panel response or perceptibility. A late frame means gfxinfo FrameCompleted exceeded FrameDeadline. Three stale completion fields late in ticket 2273 were excluded from deadline counts. All opening completions and presentation joins were available. Layout CPU −1 and zero layout measurements indicate inapplicable fields for controls.

Run `python animated_hints.py --replay animated-hints.csv` and `python animated_hints.py --replay animated-controls.csv` in TurnLab. The last column records the APK SHA-256. Local captures can be rejoined with `python animated_hints.py TICKET ...` for successful tickets from a single build. Follow the [build and queue steps](hints.md#reproduction) with `--ms 400 --held` and pager hints baseline or both. For controls use view or fixed with baseline.
