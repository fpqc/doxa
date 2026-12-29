# What Compose schedules on an instant turn

## Scope and sources

The experiment targets Turn Lab and Compose. The official [Google Maven index](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/maven-metadata.xml) listed 1.13.1 as the newest stable Foundation on 22 December 2026. [Foundation release notes](https://developer.android.com/jetpack/androidx/releases/compose-foundation) document three relevant changes.

* [1.13.0-alpha01](https://developer.android.com/jetpack/androidx/releases/compose-foundation#1.13.0-alpha01) addressed [false idle detection on delayed frames](https://issuetracker.google.com/issues/458024295). The released Android implementation uses AndroidComposeFoundationFlags.isPrefetchSchedulerLateFrameDetectionEnabled, true by default. It checks for an unchanged drawing timestamp on a subsequent posted callback before treating a long gap as idle. This affects queued prefetch work.
* [1.13.0-beta02](https://developer.android.com/jetpack/androidx/releases/compose-foundation#1.13.0-beta02) fixed redundant prefetch when a prepared item becomes visible.
* [1.13.1](https://developer.android.com/jetpack/androidx/releases/compose-foundation#1.13.1) corrected equality when toggling non-scroll caching. The pager sets isNonScrollCachingEnabled to false. Our workload never changes that setting.

Checked published [1.11.4](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.11.4/foundation-android-1.11.4-sources.jar), [1.13.1](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.13.1/foundation-android-1.13.1-sources.jar) and [1.14.0-alpha03](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.14.0-alpha03/foundation-android-1.14.0-alpha03-sources.jar) source archives. All three retain synchronous snapToItem for scrollToPage and updateCurrentPage. Alpha was inspected only. The following references are relative to 1.13.1 sources.

## Four separate mechanisms

1. **Required pages.** [PagerDefaults](https://developer.android.com/reference/kotlin/androidx/compose/foundation/pager/PagerDefaults) separates extra layout pages from directional prefetch. The lab explicitly sets one extra on each side. Foundation defaults to zero. In PagerMeasure.kt lines 337–385, the measure pass calls getAndMeasure on both extra ranges. Going 1 → 2 on a six-page strip changes the required set from {0,1,2} to {1,2,3}. Page 3 can delay page 2. At zero extra pages the destination itself can require construction.
2. **Directional preparation.** PagerState.kt lines 477–485, 607–623 and 786–796. The pager defines an ahead distance of one page plus spacing and zero behind. On a changed snap it clears prior window tracking and cancels outstanding prefetch handles. This does not evict the entire layout. The directional path checks the last scroll delta. In a fresh process with only jumps the delta starts at zero and performScroll never supplies a nonzero delta. Android schedules prefetch on the UI thread through View posts and Choreographer. It can run later without being a background worker.
3. **Reuse.** LazyLayout.kt retains up to seven inactive slots per content type. [UI SubcomposeLayout.kt](https://dl.google.com/dl/android/maven2/androidx/compose/ui/ui-android/1.13.1/ui-android-1.13.1-sources.jar) marks a reclaimed slot for reuse and recomposition. A new remembered token identifies a content instance. It cannot establish fresh allocation of a layout node. Deactivation can be deferred. In the jumps the trace shows deactivation near the end of the command-to-draw interval.
4. **Measurement.** PagerMeasurePolicy.kt line 191 creates a placeables map for a single pass. PagerMeasure.kt lines 604–614 use it to avoid duplicate measurements in that pass. This does not precompute future frames. A child can still reuse previous measurements through Compose. The expensive outer measureAndLayout includes lazy composition, applying changes and placement. It is not the cost of drawing a solid rectangle.

[PagerState.requestScrollToPage](https://developer.android.com/reference/kotlin/androidx/compose/foundation/pager/PagerState) schedules a remeasure instead of forcing one during the call. It uses the same cache reset. This is an interesting timing control, but an earlier function return cannot establish an earlier displayed frame. It also changes cancellation and settlement semantics.

## Positive control for the trace

In the previous 400 ms stock animation trace #2191, cache.sql detects named lazy prefetch slices on four of six measured turns. Their first starts were 36.51–46.33 ms after command, after each first moving draw. On turn 3 the first new page was 3 at 25.80 ms, then a moving draw at 33.74 ms, prefetch at 46.33 ms, and page 4 at 63.74 ms. Turn 4 could use that prepared page. The timer-only instant trace #2197 showed zero such slices, while the next offscreen page entered during every jump. This distinguishes the named work we can observe. Unmarked cache bookkeeping inside layout remains possible.
## Matched version comparison

Pixel 8 Pro Test 11, 1008 × 2244, 120 Hz, thermal 0 at both checks. Six-page Turn Lab Debug, one neighbor on each side, 0 ms animation, two warmups followed by 1600 ms idle and six timer commands at 1500 ms cadence. Identical source. Each queue session installed and hash-checked the lab APK, checked all destinations and restored the refresh minimum and launcher. SurfaceFlinger actual display end matched by app vsync and display token. No optical measurement. See investigation.md for timing conventions.

The existing compile platform 37.0 fails the newer AAR metadata check. Both variants used a private compile SDK 37.1 in build/framework/sdk, the same build-tools 36.0.0, target 36, JDK 24, Compose compiler plugin 2.5.0 and Activity Compose 1.13.0. BOM 2026.06.01 vs 2026.12.00. Packaged Foundation, UI, Runtime and Animation versions verified. Some transitive AndroidX dependencies change too, including Lifecycle and Core. This tests the practical upgrade as a group. Neither the JDK nor Doxa's build files or installed SDK were changed. #2200 was a separate 37.0 baseline, excluded below.

Reproduce from the workspace root. The private SDK is already provisioned locally. For a fresh setup provision platforms;android-37.1, build-tools;36.0.0 and platform-tools there and use -Online for the first build. Default build.ps1 remains on 37.0 and the original BOM.

~~~powershell
.\doxa\turnlab\framework.ps1
python .\doxa\turnlab\verify_framework.py
python .\local-tools\adb_session.py probe
python .\local-tools\adb_session.py run lab-cache .\doxa\turnlab\run.py pager --frames --probe bare --ms 0 --perfetto --framework original --install
~~~

Run the last command separately in original, stable, stable, original order. Analyze only matching SUCCESSFUL requests with zero exit. Replace IDs in the example with the actual tickets.

~~~powershell
python .\doxa\turnlab\framework.py 2201 2202 2203 2204
~~~
## Results

All four matched sessions succeeded with exit zero. Pooled per-command medians in ms, except counts. Layout and recomposition are nested durations, not additive. The keepAroundItems column covers only that named slice.

| Foundation | Requests | Jump CPU | CPU to draw | Draw | Layout | Recompose | keepAroundItems | Display | Late |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 1.11.4 | 2201, 2204 | 21.97 | 27.09 | 28.94 | 17.09 | 5.61 | 0.035 | 53.12 | 11/12 |
| 1.13.1 | 2202, 2203 | 21.73 | 26.92 | 28.48 | 17.22 | 5.65 | 0.048 | 51.83 | 10/12 |

Each of 24 jumps entered one new offscreen page before the changed draw. The creation sequence was 3,4,5,2,1,0 in every batch, one page beyond each destination in the direction of travel. Zero named lazy prefetch slices appeared on the main thread in the first second of any command. No shared JDK change is indicated. The 1.30 ms difference in display medians is too small to claim a reliable improvement here. The synchronous work remains. These Debug, timer-driven, traced comparisons cannot quantify release performance, human input or rare stalls.

The evidence weighs against a queued prefetch callback causing this instant-turn delay. It supports required synchronous paging work, with part of the cost from replacing the extra page. It cannot assign all outer layout time to the new page, establish that the cache reset is expensive, or explain every kind of scrolling. A useful next lab control would hold the visible result and page set constant while changing when layout is requested. Measure actual presentation and post-command work. An earlier return without earlier presentation would falsify the proposed benefit of deferral.
