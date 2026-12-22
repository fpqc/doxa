# Content Compose in Doxa

## Experimental scope

Agent δ's process-local switch replaces the prepared single-tap experiment. It defaults off and requires API 35. The ordinary page curl, animation preference, lazy pager and overview remain available with the switch off. With it on, full-size EPUB reading uses flat slides. Neither a folded page nor the overview scale transition can be represented by a translation of an opaque strip.

The renderer project comes from the sibling Content Compose checkout. Keep changes to buffer management, composition hosting, input routing and surface motion there. The independent renderer at `8de62df` passes its six JVM tests, release AAR build and sample debug build.

## Ownership

- Doxa supplies the existing spread composable, including the typography, tables, artwork, highlights and bookmark corner. Doxa resolves gestures, navigation requests, reading direction, spread membership, zoom and speech synchronization.
- ResidentViewport keeps three composition slots keyed by spread. It records them into immutable buffers and sends physical movement directly to SurfaceControl. Child surfaces sit below the window through a SurfaceView. Gesture coordinates and accessibility refer to the committed spread.
- The empty HorizontalPager supplies first layout and the existing PagerState contract for direct restore, search and speech calls. It cannot accept gestures or draw book pages. Animated Content Compose turns hold the pager mutation and commit once. Nonresident jumps change the logical cursor immediately. The new pixels arrive asynchronously. A recycled slot rejects callbacks from a previous generation.
- Toolbars, scrubber, dialogs and settings remain in the window composition. Overview detaches the host and uses the existing scaled cards, fling and momentum behavior. Returning to reading recreates the three compositions.

## Validation boundaries

A successful turn means the surface transaction was submitted. It gives no display timestamp. Use compositor presentation data for latency. Wait for the active DoxaPagination session to report ready before warm-up, reset and measurement. Record the app and renderer revisions, device and exact APK. Check the current page, text and layers together after reversals and jumps.

Continuous multi-spread fling, additive velocity, custom curl geometry and scaled overview are outstanding renderer work. Replacing the strip on a distant jump can leave an unpainted interval. Test input, effects, selection, annotations, reflow, media, accessibility and memory on the actual device before expanding the experiment.
