# Why a page turn can start slowly and a fling can stay smooth

## Hypothesis register

Verdicts apply to the precise claim and workload listed. A mechanism can contribute without accounting for the whole difference.

| Claim | Verdict | Decisive observation |
|---|---|---|
| Reader content, text measurement or the Doxa host is necessary for the delay | Ruled out | Solid pages reproduce it. |
| HorizontalPager alone accounts for the gap | Ruled out | [Direct subcomposition](staging.md#does-it-require-a-pager) retains most immediate layout cost. [Prepared layers](animated-hints.md) retain a CPU and render gap without pager or lazy page creation. |
| Animation easing is required for the penalty | Ruled out | Instant changes also show it. Easing still changes when motion is perceptible. |
| Prefetch differences explain the speedup in the 104 jumps | Ruled out | Every jump admits a neighbor without speculative preparation. Continuous scrolling can benefit separately. |
| New app JIT compilation causes the immediate speedup | Ruled out | The third jump finished before the first recorded APK compilation began in both traces. |
| Debug execution is necessary for the effect | Ruled out | It recurs in optimized release builds. |
| CPU frequency alone explains the speed difference | Ruled out | Adjacent jumps on higher-clocked slow cores took longer. |
| Fast-core layout guarantees an on-time first moving frame | Ruled out | [Four of 24 hinted turns](animated-hints.md) missed despite fast-core layout throughout. |
| Overview geometry and a preceding drag were the 0.9.1 fix | Ruled out | Geometry predated the fix. The drag shifted remeasurements without reducing their total. |
| Synchronous page admission and layout magnify the effect of CPU placement | Supported | The same operations accelerate on CPUs 4–8. Hinting changes placement and duration. |
| Snapshot observation, animation dispatch and draw invalidation contribute to remaining CPU work | Partly supported | Draw-only mutation has measurable extra CPU cost. Its individual runtime causes remain unresolved. |
| ART compilation mode, memory stalls or branch behavior set the absolute cost per operation | Open | These traces do not identify per-method execution mode or hardware counters. |
| Narrower invalidation and prepared text explain the historical fling improvement | Plausible | The changes match the historical commits. Individual contributions and the later regression remain open. |
| The View's zero-displacement submission buys render margin | Strongly supported | [Skipping it](stationary.md) increased sync to GPU completion from 1.89 to 10.64 ms. |
| The View's stationary frame is necessary to hit the same display slot | Ruled out here | Both View arms presented four periods after intended vsync on every turn. |
| DOWN redraw benefits last equally through all tap durations | Unlikely | Render benefit was strongest on short taps in both hinted and unhinted runs. Duration and route position covary. |
| A single UP redraw can recover View-like moving-frame margin without replacing the pager | Supported | [Compose host invalidation](stationary.md) moved the first submission ahead of page movement. |
| Main-thread layout core placement fully explains the rendering gap | Ruled out | Hinted controls ran layout on fast cores throughout yet differed by over 6 ms from sync to GPU completion. |
| GPU clocks alone explain the render effect | Open | Time changed both before and after command submission. The measurements do not identify power states, driver work or queue waits. |

The [performance hint intervention](hints.md) tests the scheduling explanation directly. For 60–123 ms holds the stock pager spent 38% of layout execution on CPUs 4–8. Hinting on release raised that to 98% and cut median layout from 10.61 to 4.27 ms. Display timing changed less.

## Why this much work costs milliseconds

**The pager makes a page change into a synchronous tree update. The phone often runs the first update on its slower CPUs.** The same update can cost several times more there, even at similar reported MHz. This explains why optimizing the rectangle itself accomplishes so little, why the penalty returns after a pause and why continuous scrolling can look excellent on the same device. There is also a smaller cost for Compose state delivery without a pager.

### Does the cost follow the code or the processor?

I used the saved scheduler, frequency and ART events for optimized TurnLab #2244 and #2245. Both ran the same APK (SHA-256 `a5e4f9f99dd8874b68524242c3065448cfa7763f468aa15b0a4dd0b344d41be2`). I kept all 13 measured commands before each process's first continuous scroll. All 104 jumps call scrollToPage, create one page instance and measure and place it once. None uses speculative preparation. This removes the change in prefetch behavior as an explanation.

| Which jumps | Count | Median thread CPU, ms | Median reported MHz during execution | Median nominal million cycles |
|---|---:|---:|---:|---:|
| First after idle | 13 | 11.61 | 896 | 9.46 |
| Subsequent | 91 | 2.65 | 1267 | 3.38 |
| Subsequent, majority on CPUs 0–3 | 8 | 7.29 | 1232 | 10.01 |
| Subsequent, majority on CPUs 4–8 | 83 | 2.55 | 1279 | 3.34 |

Eleven of 13 first steps spent most of their running time on CPUs 0–3. Only eight of 91 later steps did. Restricting those later steps to the overlapping 1100–1400 MHz band gives **7.29 versus 2.59 ms** (8 versus 16 steps). The clocks alone cannot explain that ratio. The groups differ in cadence, so the most informative example is a reversal inside one command.

| #2244 command 4, 8 ms wait after each jump | Share of execution on CPUs 0–3 | Reported MHz | Thread CPU, ms |
|---|---:|---:|---:|
| Step 5 | 95% | 1330 | 7.67 |
| Step 6 | 0% | 607 | 4.54 |
| Step 7 | 100% | 1267 | 7.54 |
| Step 8 | 0% | 579 | 4.95 |

This alternation is hard to explain by warming up a page cache or by a one-time cost of entering scroll. The code is already running, the direction is unchanged, every step admits a neighbor and the higher-clocked steps are slower. Even the small interval around measurement of the empty child rises from a median 19 to 50 microseconds between the two later-step CPU groups. The slowdown extends across different operations.

The best-supported mechanism is a change in effective execution speed across CPU groups, amplified by the amount of code on the critical path. A core can report more MHz and still process fewer instructions per second. A chain of dependent object loads, branches and indirect calls offers limited opportunity to hide memory latency. Neither cache misses, instructions retired, nor branch misses were recorded. The data cannot distinguish those effects, core design and extra instructions precisely. CPU selection was observed, not randomized.

### Did ART compile the fast version between jumps?

**No new app JIT compilation was needed for the immediate speedup.** On command 3 the first three jumps took 11.15, 3.05 and 1.59 ms CPU in #2244, and 10.16, 1.81 and 1.57 ms in #2245. In both traces, step three completed before the first recorded APK JIT compilation even began, by 1.71 and 2.21 ms respectively. In #2245 the UI thread moved from CPU 3 to CPU 7 during step one. The frequency on CPU 7 rose to 1836 MHz before step two.

The matching R8 mapping identifies the first compilation as SnapshotStateObserver.observeReads. Later compilation events include GapComposer and PagerState methods. Despite this, in #2244 the same forward frame-paced route starts at 4.41 ms in command 7 on CPUs 4–8 and rises to 11.61 ms in command 11 with 74% of execution on CPUs 0–3. This rules out a simple cold-interpreter-to-hot-JIT transition as the reason the penalty recurs.

**ART can amplify the absolute cost.** The Debug controls #2177–79 all used the identical debuggable instant.apk (SHA-256 `11acd48dc2baae35498be728f2fbc103985058f9a1ded899b996a606fe1b93f0`). There is no bundled baseline profile in that APK. The optimized burst APK contains one. The harness installs an APK with no separate dex metadata or forced compilation. A profile in an APK does not tell us which methods were compiled when a turn ran. [ART's execution model](https://source.android.com/docs/core/runtime/configure) mixes interpreted, ahead-of-time and JIT-compiled methods.

In [AOSP's Nterp eligibility check](https://android.googlesource.com/platform/art/+/0e8091312485670e84ee17daf25256e5836112b0/runtime/interpreter/mterp/nterp.cc), a Java-debuggable runtime cannot use the fast Nterp interpreter. An interpreted call on the [switch interpreter path](https://android.googlesource.com/platform/art/+/refs/heads/main/runtime/interpreter/interpreter.cc) involves dispatching DEX instructions and handling virtual registers and call frames. An optimizing compiler can inline calls and eliminate intermediate operations. The Debug traces show framework JIT activity and no captured base.apk JIT events. Absence of those events cannot establish which methods ran interpreted or which runtime flags were active. Debug explains neither the entire effect nor its recurrence in optimized code.

### What makes the Compose path so sensitive?

* **View.** TurnLab changes a field and calls invalidate on the object that already knows how to draw. Android still has to schedule traversal.
* **Compose solid color.** The framework must discover which drawing scope depended on the changed value. In the measured Debug DEX, SnapshotMutableIntStateImpl.setIntValue contains 53 DEX instructions and seven invoke sites before expanding callees. It finds the current state record, checks the value, obtains a writable record under the snapshot lock, writes it and notifies the write observer. A lock operation alone is no evidence of contention. The first outstanding global write can trigger GlobalSnapshotManager's atomic flag and channel send. Its existing receiver on AndroidUiDispatcher delivers apply notifications. SnapshotStateObserver relates state objects to observed scopes. NodeCoordinator's draw observer invalidates the layer. Some of that work runs after the setter returns. This indirection lets Compose update drawing without recomposing the tree.
* **Pager.** A reusable slot can save a node allocation while still requiring a composition. In UI 1.11.4, LayoutNodeSubcompositionsState.takeNodeFromReusables sets forceReuse and forceRecompose. The subcompose path checks these flags, updates the composition, applies tree edits and measures and places the result before returning. The three subcompose overloads in instant.apk contain 319 DEX instructions and 70 invoke sites combined, before the bodies of called methods. Those are static code sizes, including conditional and exceptional paths, not counts of instructions executed. The critical distinction is the number of dependencies that must be resolved before one pixel can change.

**The CPU difference survives a same-clock control.** In the [instant mutation samples](evidence/mutation.csv) entirely on CPUs 0–3 at 610 MHz, the median mutation CPU was 2.44 ms for Compose draw and 1.11 ms for View (three turns each). The runtime and harness therefore still matter even after matching that part of execution. Neither the entire setter interval nor the later queue work can be assigned to a single snapshot method from these records.

Run `python execution.py` for the [jump evidence](evidence/execution.csv) and mutation controls. With the archived traces and Perfetto tool, `python execution.py --extract` regenerates both using [execution.sql](execution.sql). Thread CPU comes from the app's thread clock. Frequency is time-weighted over scheduler running intervals, split at every recorded frequency change on each CPU. Nominal cycles integrate reported frequency over those intervals. They are estimates, not hardware counter samples. Scheduler time includes time charged differently by the thread clock. The trace starts after process launch, so prior compiled code remains unknown.

## Where TurnLab loses time against View

**Two effects survive with no book.** The animated rectangle loses most of its time before the first callback. The pager additionally performs synchronous layout before returning a changed position. Turning animation off removes the animation setup and leaves the layout cost.

Run `python startup.py` to replay [the per-turn data](evidence/startup.csv). With the original local build archives, `python startup.py --extract` regenerates the CSV. All numbers in this section are arithmetic means of turns 3–8 in each Debug run. Means let us add consecutive intervals. The original tables report medians. Separate batches are descriptive comparisons.

### Same 504 px rectangle, same duration, different launch paths

In #2067 and #2069 the harness posts an independent Choreographer callback before starting either animation. The marker called vsync records when that callback **executes** on the UI thread. It can itself run late. The Compose clock received exactly the same frame timestamp as this probe on all six starts.

| Mean ms | View | Compose Canvas | Difference |
|---|---:|---:|---:|
| Command to probe callback | 7.11 | 14.02 | +6.91 |
| UI CPU within that interval | 3.45 | 12.78 | +9.33 |
| Callback to nonzero position | 8.11 | 9.07 | +0.96 |
| Callback to draw marker at 1 rounded px | 13.91 | 17.44 | +3.53 |
| Callback to draw marker at 8 px | 58.34 | 58.96 | +0.62 |
| Callback to draw marker at 100 px | 167.07 | 168.04 | +0.97 |
| Callback to draw marker at 252 px | 250.38 | 251.22 | +0.84 |

For example, 6.91 of the 7.88 ms gap at 100 px was already present when the callback ran. The extra CPU partly replaced time the View spent waiting. No persistent one-frame lag accumulates over these milestones. These markers sample position at traversal, before paint and display.

**The original comparison includes unequal harness work.** View starts ValueAnimator directly. Compose uses rememberCoroutineScope().launch. AndroidUiDispatcher.dispatch enqueues work and posts to the main handler and Choreographer. Its doFrame drains queued tasks before frame callbacks. Work done there or in the preceding handler turn occupies the same UI thread that must deliver the probe.

In #2069 the coroutine body began at +3.43 ms. It started an undispatched snapshotFlow observer, installed the clock wrapper and constructed the tween before entering animateTo at +7.73 ms. The first frame wait began at +10.40 ms. The probe ran at +14.02 ms and the animation clock at +14.31 ms. Thus only 0.29 ms separated probe and animation clock. The 4.30 ms launch-to-entry interval includes lab instrumentation specific to the Compose arm. There is no matching bare rectangle run here to assign a precise production cost to Animatable. The [pager observer controls](README.md#easing-and-probes) leave substantial pager work.

**The first rounded pixel is also a biased comparison.** [Android PathInterpolator](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/animation/PathInterpolator.java) samples the path with tolerance 0.002 and linearly interpolates between samples. The resolved Compose animation-core 1.11.4 CubicBezierEasing bytecode calls findFirstCubicRoot and evaluateCubic. Equal control points do not give numerically identical early movement.

For the cubic with control points (0.4, 0) and (0.2, 1), the chord from the origin to parameter 1/32 has slope y/x. Multiplying that slope by 504 × elapsed_ms / 700 predicts 0.46166 and 0.51937 px at 8 and 9 ms. Those match all six View first movements in magnitude. Compose recorded 0.152–0.190 px. Two View turns crossed half a pixel one callback earlier. The threshold explains why the one-pixel gap is larger than the later gap. It cannot account for the CPU difference.

### Instant full-screen change, no animation

| Mean ms | View #2179 | Compose draw #2178 | Pager #2177 |
|---|---:|---:|---:|
| Injected release to command | 11.14 | 14.71 | 19.38 |
| Command to traversal draw marker | 6.34 | 9.70 | 23.50 |
| UI CPU to that marker | 3.84 | 8.45 | 22.69 |
| Owner layout inside that interval, wall time | 0 | 0 | 14.71 |
| Command to render sync queued | 6.56 | 11.09 | 24.58 |
| Command to display | 37.06 | 39.78 | 47.49 |

The 18.67 ms release-to-display difference between pager and View includes 8.24 ms before the turn command. The remaining 10.44 ms consists of 2.72 ms between View and Compose draw and 7.72 ms between Compose draw and pager, subject to rounding. Pre-command input delivery is a separate interval. These runs do not identify its cause.

**Why an empty page is expensive.** The pager's extra 13.80 ms to the draw marker over Compose draw is comparable to the 14.71 ms owner layout interval. Within that interval, 4.65 ms went to composition and 1.54 ms to applying changes. The remaining 8.53 ms includes lazy slot handling, measure policy, publishing layout state and placement. A View invalidation does none of that page management. In a [separate direct SubcomposeLayout control](staging.md#does-it-require-a-pager), removing the pager still left 13.59 of 17.08 ms of immediate layout. This localizes most of the work below pager-specific scroll policy. The child rectangle itself took about 0.15 ms to measure in the [detailed repeats](staging.md#where-the-time-went).

The smaller draw-only CPU gap remains only partly localized. A state write in the draw-only control participates in snapshot observation and draw invalidation. Its mutation used 2.35 ms CPU versus 0.83 ms for View. That accounts for 1.52 of the 4.61 ms additional CPU to the draw marker. These records do not assign the other 3.09 ms to a particular runtime method. There was no owner layout in either draw-only control.

## What happens on the first pixel

The View control updates a number and invalidates its drawing. A pager also decides which pages must exist and where to place them. At a full-screen resting position, even a request that rounds to zero pixels can make it redo layout.

In Foundation 1.11.4, `PagerState.performScroll` checks the incoming float, accumulates the fraction and rounds to pixels. `PagerMeasureResult.copyWithScrollDeltaWithoutRemeasure` can reuse the layout only if the first-page offset remains in range, the current page stays within its half-page bounds and there is strictly more clearance at both relevant edges than the requested movement. At a flush edge, zero clearance fails even for zero integer movement.

The fallback calls `LayoutNode.forceRemeasure` synchronously. The Android owner measures and lays out the pager subtree before the scroll call returns. The first whole pixel can require a second pass to admit another page. Premeasuring a child can reduce the cost of a pass while leaving that decision intact. [Direct scroll evidence](README.md#isolating-scroll-consumption) and [prepared pages](README.md#isolated-first-pixel) demonstrate both effects.

The [animation clock comparison](retained.md#final-results) addresses a separate delay. The stock 400 ms timer animation reached 100 px on display at 120 ms. Sampling the pager curve for predicted presentation reached it at 77.51 ms, close to the retained pager's 77.26 ms. The control changed the scroll and coroutine paths too. These are presentation times, not CPU costs.

## Test of the geometry hypothesis

**Verdict — ~~Overview padding and a preceding drag fixed sustained fling jank in 0.9.1.~~** The drag gives the first movement a head start. It saves no remeasurements over the four-page test. The old overview geometry actually triggers more. Most decisively, the geometry and fling implementation were already present in 0.9.0.

The [test](src/test/java/lab/turn/GeometryTest.kt) runs a real HorizontalPager under Robolectric, API 35, 1008 px wide, with one extra page on each side. The [fixture](src/test/java/lab/turn/GeometryCheck.kt) reads Foundation's own counters around each scroll. It checks that every call took exactly one of the two branches. A remeasure here means the pager selected the forced layout path. A reuse still requires placement.

Each row starts centered or after a separate quarter-stride scroll in the same direction. The latter models the position left by a drag. The setup movement is excluded. Two independent routes start from that state.

* The small route requests 0.31, 0.69 and 1 pixel in sequence. **M** means remeasure and **·** means reuse.
* The long route moves four page strides in 64 frame-paced steps, rounding cumulative positions to whole pixels. Each pair below gives forward then backward results.

| Geometry | Start | Small route F / B | Remeasures per 64 steps F / B |
|---|---|---|---|
| Full screen, 1008 px stride | Centered | MM· / MM· | 16 / 12 |
| Full screen | After drag | ··· / ··· | 16 / 12 |
| Only 8 dp gap, 1032 px stride | Centered | M·· / MM· | 16 / 12 |
| Only 8 dp gap | After drag | ··· / ··· | 16 / 12 |
| 15% inset each side and 8 dp gap, 730 px stride | Centered | ··· / ·M· | 20 / 16 |
| Same overview | After drag | ··· / ··· | 20 / 16 |

The drag shifts where the expensive steps occur. Overview lets the next page peek into view at rest, but pages still enter and leave the visible region during travel. The first-page offset guard also explains why a backward pixel can require measurement even with padding. Counting calls cannot tell us how costly each one was. This test isolates geometry and starting position. It does not reproduce finger events, velocity, text, physical frame timing or the historical spline.

Run `./gradlew testDebugUnitTest --tests lab.turn.GeometryTest` in TurnLab with the Android build environment. The counters are internal to Foundation. Recheck the branch definitions on upgrades.

## What changed in 0.9.1

Comparing `fe59f09b` with `8bc2066b` shows no changes to EpubOverviewPager.kt or OverviewFling.kt. The app build file changed only the version. The [release record](https://github.com/fpqc/doxa/blob/8bc2066b/docs/performance-wins.md) reports 0.04% jank overall across four settled runs and 4.25% in one run during initial pagination. Those are different conditions on the candidate, not a before-and-after estimate.

**Leading explanation — the sequence cut repeated work inside each page change.**

| Change | Work avoided |
|---|---|
| `2c7f3f2d` | Plain previews stopped reading text layout state during composition. Writing the result after measurement could no longer invalidate that reader. Preview blocks also skipped global position registration and unnecessary diagnostic work. Page-change effects moved into narrower scopes. |
| `9ae28b98` | On a cache hit, the first composition could prepare real text instead of an empty slot followed by an effect-driven content change. The toolbar observed whether the bookmark icon needed to change. |
| `ed52fc11` | Consumers read changing position and chapter information only where needed. Interrupting a fling no longer required the entire reader host to observe the settled page for a return target. |

These changes complement each other. Preparing a page early is less useful if measuring its text immediately schedules more composition or changing the page invalidates the surrounding screen. Continuous scrolling also gave Foundation useful directional preparation in [TurnLab's eight-step experiment](timelines.md#what-compose-did). It reused 28 of 28 prefetched instances versus 0 of 72 for jumps. That mechanism was available before the release changes.

**Still open.** The evidence does not divide the historical gain among the three commits or identify the later regression. A useful comparison for that regression would be the first known bad revision against the clean one, checking whether a page change again invalidates the reader host, whether text measurement feeds back into preview composition, or whether prepared slots again start empty. The solid-page test cannot answer those questions.
