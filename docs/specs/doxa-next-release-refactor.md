# Doxa next release · Shorter functions and explicit state ownership

## Assignment for the refactoring coordinator

After the current cleanup lands, refactor the live Doxa application so a maintainer can follow a user action from input through a state transition to the visible result without reconstructing a giant host function. Apply the successful parts of the EPUB reader host refactor across the application. Start with one complete feature slice, demonstrate the improvement, then continue in small independently tested commits.

The current cleanup removes dead and unsupported code. This pass improves the structure of features we ship. Preserve behavior, public interfaces, existing data, performance and platform boundaries. Keep new features, unrelated bug fixes, visual redesign, framework changes and broad package moves out of this series. Record inherited defects separately. Resolve regressions caused by this work before continuing.

## Establish the baseline

1. Follow the current workspace and repository instructions. Read the handoff, active trackers, README, build guide and the architecture and validation sections of `docs/archive/research/epub-reader-refactor.md`. Recheck active edits and coordinate file ownership. Use the release coordinator’s current revision and version.
2. Study `EpubReaderHost`, `EpubReaderHostState.kt`, `ReadAloudSyncController.kt` and its tests. Trace how a book-specific setting changes, how playback retains its own cursor, and how manual navigation detaches from speech. Identify which decisions left the host, what remained and why. Review the latest MainViewModel extractions.
3. Recompute the shortlist after cleanup. Inspect individual functions, nested lambdas, captured dependencies, state holders and effects. A long file containing independent functions can be low priority. A short function forwarding an entire screen’s mutable state can be high priority.
4. Record current failures, affected tests, representative interaction sequences, fixtures and existing performance evidence. Establish comparable measurements before changing a hot path, following current device and release rules.

Keep one concise working tracker. For each candidate record the function, responsibility, mutable facts, writers, lifetime, dependencies, risks, test gap and proposed first commit. Rank competing writers and mixed lifetimes ahead of raw size. Start the first safe extraction once the evidence is sufficient.

## Where to start

**Pilot in the PDF viewer.** Inspect `PdfViewerScreen.kt`, especially `PdfViewerScreenContent`, `PdfViewerScreenOverlays`, `PdfViewerDocumentSetup`, `PdfViewerSurfaceState` and the code that binds values into it. Review consumers in `PdfPageComposable.kt` and `PdfVerticalReader.kt`. Some existing splits address compiler or verifier limits. Preserve those constraints while reducing the state crossing each boundary.

Investigate overlay inset or scroll-limit coordination first. Trace all inputs, consumers, writes, animation jobs and reset conditions. Check existing drivers before introducing another type. Extract a pure calculation where no independent lifetime exists. Where a transition spans events or frames, give the relevant existing owner the transition or introduce a narrowly scoped owner. Pass the viewport only the values it consumes. Remove the old writable bridge after the last caller moves.

Exercise keyboard open and close, toolbar visibility, rotation, split-pane focus, document replacement and rapid reversal during animation as applicable. Verify final geometry and intermediate behavior. If this responsibility already has a clear owner, record the finding and pick the next mixed responsibility.

**Then re-rank the remaining work.** Revisit MainViewModel and library screens after the MVMD work settles. Inspect book-open requests, cancellation, persisted selection and stale results. Review EPUB and paginated hosts for mixed gesture, overlay, selection and navigation responsibilities. Inspect playback service and UI boundaries where sessions outlive screens. Follow evidence into other supported features. Leave stable components alone when an extraction adds no practical value.

## Design rules

- **One authoritative writer per mutable fact.** Identify its lifetime. Distinguish application, playback session, library or profile, document generation, pane, composition, gesture and frame. Two panes displaying one book may need independent viewport and focus state. Shared reading data must still converge.
- **Keep a transition together.** Put validation, mutation, invalidation, cancellation and cleanup with the responsible owner. Expose read-only observations and meaningful actions. Derive values from the source of truth. Where a draft is necessary, define how it is accepted or abandoned.
- **Slim the function itself.** The top level should read as named steps at one level of abstraction. Hosts assemble dependencies, connect owners and compose surfaces. Extract policy from nested callbacks, split unrelated branches and use early returns where clearer. Keep an algorithm together when fragmentation would obscure its invariants.
- **Make dependencies visible.** Pass only the values and operations needed. Avoid a replacement mega-controller, mutable property bags, generic setters, callback bundles, screen-wide context objects and extension functions that hide the same dependencies. Prefer an existing owner or a small function over a new abstraction.
- **Preserve Compose and coroutine lifetimes.** Check effect keys, cancellation order, latest callbacks, disposal, saved-state restoration and thread confinement. Cancel obsolete work and guard late results by the correct request or document identity. Keep resource ownership and close paths explicit. Avoid duplicate effects during cutover.
- **Protect frequent interactions.** Observe offsets, zoom, pointer state and playback progress near the consumer. Avoid widening recomposition, allocating full-screen snapshots each frame, adding UI-thread I/O or retaining disposed documents. Keep shared policy portable and platform integrations at the existing platform boundary.

Use size as a review trigger. Start by inspecting functions over roughly 100 lines and prioritize multi-hundred-line functions containing several responsibilities. Review smaller functions with numerous mutable captures or unrelated effects too. Avoid arbitrary CI limits. A shorter function that still controls the same sprawling state has not solved the problem.

## Repeat this commit sequence for each responsibility

1. **Characterize.** Add an observable behavior test, including a failure, interruption or reversal. Run it against the original implementation. Describe the invariant in one sentence.
2. **Isolate.** Extract a calculation, decision or narrow component behind the existing call site. Keep mechanical movement separate from lifecycle changes where practical. Verify identical inputs and outputs.
3. **Transfer ownership.** Move one coherent group of state and transitions. Route every writer through the owner in the same working commit. Test transitions directly, including cancellation, resets and stale completions. A temporary adapter may delegate to the sole owner.
4. **Narrow the host.** Replace broad parameters and captures at the consumers. Remove redundant state, forwarding methods, adapters, imports and obsolete tests after the last caller moves. Review the original call site in the diff.
5. **Verify and report.** Run focused tests at every commit. Run relevant architecture, portability, app and shared checks at each completed slice. Compile affected instrumentation. Follow current workspace rules for device checks, CI, pushes and handoff. Combine steps when separating them would create duplicate writers or a broken intermediate state.

After the pilot, show the old and new call site, who writes the state, what resets it and the dependencies removed. Use that evidence to adjust the next slice. Continue autonomously within the agreed scope. Pause an affected slice for overlapping edits, an unresolved product decision or a regression that cannot be resolved safely. Continue independent work where possible.

## Release acceptance

Record before and after function spans, mutable inputs and writers, owner lifetime, direct tests, relevant device checks and commit IDs. Include the largest newly introduced function. Explain remaining broad interfaces and large functions. Distinguish lines moved from responsibilities removed from the host.

Verify affected flows including rapid book switching, stale completion, process recreation, pane independence, PDF selection and annotations across zoom and rotation, EPUB overview and return navigation, manual browsing during speech, Sync and resumption as applicable. Preserve accessibility, Back behavior and saved positions. Compare hot paths on equivalent approved builds, fixtures and device conditions. Investigate reproducible regressions before signing off. Report skipped checks explicitly.

The coordinator should be able to answer four questions from the finished code and tests.

1. Where does this fact live, and who can change it?
2. What makes it expire, reset or survive recreation?
3. Can the important transitions be tested without rendering the entire host?
4. What could the host previously do or decide that it no longer needs to understand?

Finish with a concise release report covering completed slices, measurable simplifications, remaining risks, verification evidence and the next ranked candidates. Do not sign or publish a release as part of this assignment.

## PDF pilot record

Baseline `6371ead1`. Four host tests passed against temporary copies of the original calculation bodies before extraction. The tests cover settled values, not the timing of the old SideEffect. The earlier PDF emulator group passed on that revision. No comparable PDF drag frame-time trace was available.

### Drag limits · 58997c80

The vertical reader must use the same header for the camera and text-box drag limits. Previously `PdfScrollLimitDriver(surfaceState)` wrote two floats after composition. Only the vertical text-box drag used those copies. Now `pdfDragClearancePx` computes the dock and bar reserve in the vertical branch. `PdfVerticalReader` resolves keyboard priority from its existing IME measurement and calls `pdfBoxDragDelta` with the current header. No scroll-limit writer or reset remains. A keyboard override ends when the keyboard closes or page editing ends. Drawing and page editing differ.

The inherited top zone still starts two header heights plus 50 px from the top. Its priority over the bottom zone on short screens is covered. Revisit that spacing separately. Density changes now use the current scale without relying on a remembered pixel value.

### Overlay and dock · f301ff3f

Previously `PdfTopOverlayInsetDriver(surfaceState)` drove a writable animation on the screen. Now the pane's chrome calls `rememberPdfOverlayInset(pdfTopInset(...))` and passes one read-only inset to the two overlay groups. Three layout modifiers consume it. The existing shared animation starts at the first target, redirects over 200 ms and ends on disposal. Document identity and focus do not reset a retained pane. A new pane starts at its own target.

Setup still owns dock header animation and footer placement. The vertical branch alone observes the two read-only heights. Split panes exclude workspace system bars. Drag previews reserve the proposed edge. The existing surface carrier remains for unrelated selection, drawing and navigation inputs, keeping the large compiler-sensitive scopes separate.

| Function | Before | After |
| --- | ---: | ---: |
| PdfScrollLimitDriver | 58 | removed |
| PdfTopOverlayInsetDriver | 45 | removed |
| PdfViewerScreenContent | 3,390 | 3,388 |
| PdfViewerScreenOverlays | 936 | 936 |
| PdfViewerDocumentSetup | 1,180 | 1,144 |
| PdfViewerDocumentViewport | 908 | 909 |
| PdfViewerChromeSurface | 8 | 18 |
| PdfVerticalReader | 3,412 | 3,398 |

Spans include signature and closing brace. The largest new production function is `pdfDragClearancePx` at 24 lines. The two hosts lost 163 lines combined. The two geometry files add 98.

Local checks cover architecture, portability, shared and app tests, Android test compilation and Libre Debug assembly. `PdfOverlayGeometryTest` covers keyboard reversal, toolbar and dock visibility, preview, density, split bars and drag boundaries. The Android 15 CI group runs `PdfOverlayInsetsTest` for mid-animation reversal, layout-only updates and pane replacement. Physical rotation, real keyboard transitions, split focus, document replacement and matched performance measurements remain device checks. No release signed.

### Next candidates in order

1. **Annotation dock settling.** In `PdfViewerChromeBottomAndEditing`, drag start, preview, release, cancellation and the glide update pane-local placement. Check interaction with the text dock and saved placement. First characterize interruption during a second drag and rotation, then separate snap decisions from animation ownership.
2. **Book opening.** In MainViewModel, trace request IDs and selected URIs across asynchronous open, restore and replacement. Existing completion guards reduce urgency. Test a late completion after a rapid switch before consolidating repeated checks.
3. **EPUB bottom overlays.** Speech, media and auto-scroll have independent layout animations. Compare slider and marker reserves before sharing any padding policy. Keep playback ownership separate from visibility.

### First follow-up pass

| Slice | Earlier path | Owner and expiry | What changed |
| --- | --- | --- | --- |
| DOCK | Each drag wrote location, preview, offset, dragging and a separate glide. Two release callbacks also moved the opposite wheel. | One `PdfDockMotion` per tool per pane. A fresh drag interrupts its glide. Release or cancellation clears preview. Disposal cancels the composition scope. | `settleTo` 91 → 18 lines and `settleTextTo` 92 → 22. Hosts sample geometry and save placement. The largest new block is the 22-line drop calculation. |
| OPEN · 9139f2d8 | Restore and recovery could enter the same session through separate checks. | MainViewModel checks the reader generation before handing off the open. | Late restore and replacement tests exercise the guard. Check asynchronous folder resolution before the handoff next. |
| CHRM | The EPUB host calculated bottom page information twice. | Current chrome visibility and placement derive one reserve. No additional writer. | `EpubReaderHost` 4,136 → 4,124 lines. Only speech adds slider and marker height. Media and auto-scroll retain separate animation targets. |

DOCK characterization `1f5ccd34` redirects a glide halfway through. The same test runs against the new owner alongside interruption, threshold and pane width coverage. `PdfViewerChromeBottomAndEditing` went from 905 to 777 lines, `PdfViewerChromeTts` from 934 to 789, setup from 1,144 to 1,127 and screen content from 3,388 to 3,384. The compiler-sensitive hosts still pass the pane carrier for other concerns. History is the next independent transition.

PDFX-06 (`e0719117`) removed the unused native vector path. PDFX-07 uses PDFium’s visible page origin for annotations and raster overlays. A dimensions-only fallback could not represent a cropped page’s origin. Unedited exports still copy the original bytes. The rotated fixture checks both raw annotation points and rendered text.

WSL passed 3,402 shared and 2,202 Android host tests, architecture, portability and Debug assembly. Pixel 8 Pro Test ticket 3822 passed six instrumented PDF tests including the crop case, mid-animation reversal and independent panes. Physical keyboard switching and full split-pane drags remain open.

| Commit | Change |
| --- | --- |
| `8858dea3` | PDFX-07 |
| `92f8a46f` | DOCK |
| `61c77b1b` | CHRM |
