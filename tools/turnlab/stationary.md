# One stationary frame before page motion

**One redraw at release recovered nearly all of the View's first-motion advantage on this Pixel.** Keep the pager for this intervention. Invalidate the Compose host once when accepting a page turn, before starting the animation. No continuously ticking clock or repeated performance hint was needed.

## Results

[108 measured turns](evidence/stationary.csv), optimized TurnLab, Pixel 8 Pro at 120 Hz, thermal status 0. All times are medians in ms. CPU covers the command through the moving draw marker. Render covers SyncQueued through GpuCompleted including waits. GPU and display columns start at ACTION_UP. Margin is FrameDeadline minus FrameCompleted for the first moving frame. Positive means early. Columns are independent medians.

| Path | CPU | Render | GPU | Display 1 px | Display ≥8 px | Margin | Late |
|---|---:|---:|---:|---:|---:|---:|---:|
| View | 3.64 | 1.89 | 19.72 | 49.37 | 66.01 | 12.91 | 0/12 |
| View skipping zero | 3.83 | 10.64 | 31.45 | 50.74 | 67.42 | 2.89 | 0/12 |
| Pager | 15.74 | 7.46 | 35.97 | 56.59 | 69.64 | −2.05 | 10/12 |
| Pager + DOWN redraw | 9.71 | 7.09 | 32.26 | 51.26 | 67.91 | 3.95 | 1/12 |
| Pager + UP redraw | 9.57 | 2.09 | 22.90 | 50.26 | 66.89 | 10.57 | 0/24 |
| Hinted pager | 8.48 | 8.39 | 33.13 | 52.48 | 69.22 | 2.67 | 1/12 |
| Hinted + DOWN redraw | 7.05 | 7.00 | 26.97 | 48.53 | 65.24 | 4.25 | 0/12 |
| Hinted + UP redraw | 6.97 | 2.05 | 21.96 | 50.08 | 66.75 | 11.15 | 0/12 |

Two baseline turns jumped from 1 to 9 px. All other turns included the 4 px step. No opening presentation interval exceeded 12.5 ms. Seven baseline turns took five refresh periods from the first moving frame's intended vsync to presentation. All remaining turns across all arms took four. This matters for interpreting the lowest median. Hinted DOWN reached intended vsync at 15.14 ms after UP versus 19.21 ms for hints alone. Both then took about 33.3 ms to display. The raw difference cannot establish an extra refresh saved. The UP redraw has the strongest evidence for consistent deadline margin.

## Mechanism

1. **Remove the View redraw.** Keep ValueAnimator, the interpolator and all position updates. Skip invalidate only at the origin. The stationary submission disappears on all 12 turns. Median time from sync to command submission grows from 0.53 to 2.86 ms. Submission to GPU completion grows from 1.37 to 7.74 ms. Both View variants still hit the same presentation slot. Startup work can eat margin without delaying display.
2. **Add one Compose redraw on DOWN.** LocalView.current.invalidate() requests a host redraw while the page stays still. Every stationary frame reached display before UP. Without hints, the longest layout started on CPUs 4–8 in 10/12 turns versus 1/12 baseline. Its median duration fell from 5.39 to 2.58 ms. Including the extra work from DOWN through the moving draw marker, median main-thread CPU fell from 20.38 to 17.04 ms. The render benefit appears short lived. At nominal holds of 60, 90 and 120 ms, moving-frame render medians were 3.57, 7.18 and 7.41 ms. With hints they were 3.65, 7.24 and 9.35 ms. Each cell has four turns and hold is tied to route position.
3. **Move the redraw to UP.** Issue the same host invalidation immediately after capturing the origin. The unchanged animation begins on its usual clock. The stationary frame now occupies the initial animation interval, just before movement. The unhinted runs independently gave 2.17 and 2.05 ms render medians and 49.39 and 51.16 ms to display. Fast-core layout starts were 23/24 overall. CPU from DOWN through the moving draw marker was 13.95 ms versus 5.08 ms for View. There is still substantially more Compose work.
4. **Hold layout core class constant.** All three hinted arms spent the entire measured layout on CPUs 4–8. Adding the UP redraw cut median sync to submission from 1.80 to 0.69 ms and submission to completion from 6.60 to 1.37 ms. This isolates a benefit beyond placement of the main thread during layout. The records cannot distinguish specific driver costs, clock changes, scheduling of other threads or queue waits.

The earlier frame changes which submission bears the cost of resuming rendering. It can also change scheduling before the expensive page update. This explains why a View can have a double-digit completion advantage while showing movement only a few milliseconds earlier. The result applies to this synthetic solid-page workload. A real reader may already submit a frame on release or have more work than the recovered margin.

## Checks and reproduction

Same [animation and presentation method](animated-hints.md) with 60/90/120 ms tap targets. For each turn the analyzer checks the interval from DOWN through the first moving draw. DOWN still uses the prior turn's settled position until UP resets the origin. Every stationary traversal was linked to a non-dropped SurfaceFlinger display frame by vsync ID. The normal View and each requested redraw produced exactly one stationary frame per turn. Skipped View and unchanged pager produced zero. No missing completion timestamps. One APK across successful tickets 2278–2286, with SHA-256 in the evidence. Batches were sequential, without randomization.

Run python animated_hints.py --replay stationary.csv from TurnLab. With local captures pass the ticket numbers instead. Use the [queued build and run procedure](hints.md#reproduction) with --ms 400 --held and --hints baseline or both. Add --stationary skip for View or --stationary down or up for pager. Default normal preserves existing behavior. In order the tickets were View, skipped View, DOWN, baseline, UP, hints, hinted UP, hinted DOWN and repeat UP. The final repeat checked the strongest unhinted result.

## Reader follow-up on War and Peace

**Keep one host redraw for an accepted animated single-page tap that falls through to the stock EPUB pager.** It helped on real text, with a smaller benefit than on solid pages. The real reader calls invalidate immediately before animateScrollToPage, after tap recognition. No performance hints were active.

| Median from release, ms unless specified | Stock | Redraw |
|---|---:|---:|
| Turn command | 13.68 | 14.44 |
| Sync queued | 37.59 | 34.60 |
| GPU completed | 43.27 | 38.47 |
| First displayed displacement | 63.10 | 59.78 |
| At least eight pixels | 78.12 | 73.74 |
| First moving frame deadline margin | −5.15 | +2.35 |
| Late first moving frames | 19/24 | 8/24 |
| Late stationary frames | None submitted | 6/24 |

[Per-turn evidence](evidence/epub-stationary.csv) from successful Pixel 8 Pro Test runs 2291 and 2296. Excluded interrupted run 2292. The instrumented ossFastRelease APK was 9ad7e58d526049f82386ad79c1070164798342f27f7e69ae4ea03faf8ba26c38. This variant is non-debuggable and unminified. The measurements apply to one phone, book, layout and 400 ms turn style. The final build removes logging and gates the redraw to ordinary single-page tap turns. The temporary comparison varied only the invalidate call on that path.

Each run began at page 168 of 2097 after pagination was ready. Two passes each began with a forward and backward warmup, then went three pages forward and three back twice. A shell input client held taps for 60, 90 and 120 ms in rotation, 1.5 s between starts. The treatment alternated by tap and inverted on the second pass. Every measured origin, destination and nominal hold therefore has a matched control. All turns settled on target. The original cover position, library screen and .fast APK were restored.

The app recorded UP event time and sampled the pager offset in a decor draw listener for the first eight traversals after the turn command. Each sample was joined to gfxinfo by traversal interval, then to the SurfaceFlinger display end by vsync ID. Every treatment submitted one stationary frame and every control submitted none in that interval. The display estimate uses rounded displacement. It does not measure optical response.

First movement arrived sooner in 18 of 24 matched comparisons. The median paired improvement was 5.35 ms. The difference of arm medians was 3.32 ms. The first moving frame missed in 10 versus 4 turns in the first run and 9 versus 4 in the repeat. The added stationary frame has its own cost. Its six deadline misses are separate from the eight moving misses. All eight moving misses with the redraw occurred on 60–64 ms taps leaving page 168 or 171 at the beginning of a three-turn sequence. The design ties duration to page and direction reversal, so their individual effects remain unresolved.
