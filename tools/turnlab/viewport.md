# Moving prepared Compose content at the compositor

The experiment measures an upper bound for a small, fully resident document. The standalone **Compose Content** library is a separate project with live compositions. Its performance is not measured by these numbers.

## The boundary

Inspection of the 1.11.4 Android artifacts shows three distinct layers of work.

* Foundation PagerState can force synchronous remeasurement. NodeCoordinator and AndroidComposeView manage layer invalidation, observation and tree traversal. A pager-free retained layout can avoid most tree changes.
* GraphicsLayerOwnerLayer passes translation through GraphicsLayer to GraphicsLayerV29, which calls RenderNode.setTranslationX. Canvas.drawRenderNode still places that display list in the app window. Avoiding recomposition alone cannot bypass window submission.
* [ResidentViewport](src/main/java/lab/turn/ResidentViewport.kt) records a composable page into a RenderNode. HardwareBufferRenderer rasterizes each page once. After the fences signal, four immutable buffers become siblings on a parent SurfaceControl. The staging ComposeViews are removed. Moving the strip changes one parent position in one transaction. There is no page layout, snapshot state update, scroll lock, coroutine, app redraw or resubmission of pixel data during motion. A timer command still runs on the main thread and apply crosses Binder. Animation uses Choreographer only for the duration of the turn.

This uses platform interfaces without a fork of AndroidX. The normal mode works below the window's RenderNode tree. The earlier SheetSurface alternately submitted two buffers. The strip can reveal parts of two independently resident pages at once.

## Command to first display

[108 measured turns](evidence/viewport.csv), Pixel 8 Pro, 120 Hz, optimized release. Each batch used two warmups and 12 timer commands with no input, hints or continuous idle ticks. The instant primary arms ran in reverse order on repeat. All clocks use the command timestamp. Values are medians in ms except counts. The end marker includes waiting for animation ticks in the animated arms. It precedes final presentation.

| Path | Turns | SF begins | Display | Main CPU through end | Window draws |
|---|---:|---:|---:|---:|---:|
| Instant View | 24 | 23.60 | 39.83 | 1.06 | 24 |
| Instant strip | 24 | 9.27 | 25.17 | 1.53 | 0 |
| Instant strip with buffer resubmission | 12 | 8.84 | 24.62 | 1.82 | 0 |
| 400 ms View, ValueAnimator | 12 | 29.10 | 45.30 | 52.23 | 589 |
| 400 ms View, shared clock | 12 | 27.78 | 44.10 | 51.10 | 557 |
| 400 ms strip, shared clock | 12 | 19.29 | 34.97 | 45.12 | 0 |
| 400 ms strip with buffer resubmission | 12 | 19.37 | 35.14 | 50.74 | 0 |

**Instant movement reached display 14.67 ms earlier.** The app returned from the strip command in 5.46 ms versus 1.21 ms for View. View invalidation defers work. The advantage is in when SurfaceFlinger can compose the new image. Resubmitting the existing buffer in addition to moving the strip gave similar timings. Avoiding window rendering appears much more important than the difference between the two transaction payloads.

**Animated onset improved by 9.13 ms against the clock-matched View.** Both sampled FastOutSlowIn from command time at frame start. Their median first submitted distances were 1 and 2 px respectively. The strip had a median three intervals over 12.5 ms between compositor target times through +380 ms versus zero for both View controls. This system-wide cadence proxy cannot identify every presented page offset. SurfaceFlinger can merge transactions. Earlier onset does not establish smoother sustained motion.

## Measurement checks

Position-only transactions on this device returned empty [presentation fences](https://developer.android.com/reference/android/view/SurfaceControl.TransactionStats) and lacked FrameTimeline surface tokens. The final APK omits the listener. For each strip turn the analyzer checks a transaction during the first submission, the incoming page in DrawLayer during the first composite interval, and the corresponding last signaled fence in a later SurfaceFlinger beginFrame. It matches expected timestamps within 1 ms and uses the reported signal time, never the prediction alone. These are estimates of presentation, without optical verification. On 48 View turns the same fence reconstruction agreed with the independent traversal → vsync ID → FrameTimeline display end within 0.015 ms. See [SQL](viewport_sf.sql) and [analyzer](viewport.py). Offset series are submissions or draw markers. They are not claimed to be presented positions.

Four 1008 × 2244 RGBA buffers cost 34.51 MiB before alignment, graphics resources and preparation. No replenishment, live editing, touch mapping, accessibility or overlay composition was measured. A separate numbered-page run verified settled page identity on forward and backward turns. The screenshots were too late to establish intermediate geometry.

## Replay

Run python viewport.py --replay in TurnLab. Local trace regeneration uses python viewport.py 2301 2302 2303 2304 2305 2306 2307 2308 2309. Use the existing queued runner with run.py MODE --ms MS --count 12 --perfetto --frames --release --lean --probe bare and --install on the first batch. Modes are resident, view and clockview. Use 0 or 400 ms. Add --stamp to resident for the buffer control. The separate visual check uses resident --proof --inject --frames --release --lean --probe bare --ms 400 --count 4. Requires the same Android graphics trace markers and 120 Hz mode as the test device.

The evidence APK hash is 0e59b38500d4fc6877d3d0d92923ac873fc09b9bcaa1c2c798bb90714a25c23f. The checked-in preparation code subsequently moved HardwareBufferRenderer.close to the submitting thread and defers executor shutdown until all captures finish. This fixes a lifetime race found in the separate live renderer. It leaves the timed position transaction unchanged.
