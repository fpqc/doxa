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

### Ownership pass · 3e2b42e3

The old call site, owner and reset boundary determine what can leave the host. Spans count signatures through closing braces. The remaining Compose hosts still coordinate rendering, platform integration and measured layout.

| Slice | Change and lifetime | Evidence |
| --- | --- | --- |
| OPEN · 47fa72f8 | A library tap owns preflight until a newer tap or reader generation. Both the folder resolver and search history return through this check. | Recent click 63 → 41 lines, hit 35 → 20. Tests pause resolution while another tap or close wins. |
| LIBS · 282423bc, 1ea19ce3 | LibrarySelection resolves ordered IDs using selected snapshots first. Only missing rows need the projection. Removed unused Android shelf actions. | A 20,000-row fixture rejects any catalog read during selection clear or filter change. |
| PROJ · 0ccb26ee, d3f874c6, 9e4b5345, 5de29ba5 | The projector builds its five lists from store rows once. One cached set of derived Android fields survives unrelated state updates and expires on input changes. Only selected books feed the tag sheet. | Shared input 29 → 17 lines. Cache restoration grew 11 → 29 lines to spell out the fields. Tests compare warm and fresh results including selection, pinning, order and tabs. |
| VOIC · 940a30d7, 52be652a, fd72d5a9 | A playback timer counts only active seconds. A separate start ID owns idle shutdown. Service release terminates observers while allowing detached resource cleanup. | Service command 141 → 107 lines. Virtual time covers pause, replacement and teardown. |
| PLAY · 92429dcb, 2babcee7 | The app owns the imported player connection. A sheet can cancel its pending opening. Narration projections subscribe only while observed. | UnifiedLibraryScreen 1,027 → 1,009 lines. Tests exercise stale connection and dismissal before auto-start. |
| PAGE · 12f32a3e, c3959c7f, a4a9669d | One adjacent turn consumes an armed edge. Each pane clears its handle drag, lens and scrolling together. A visit owns the search locator formerly written to a thumbnail. | PaginatedReaderContent 2,505 → 2,362, vertical reader 1,521 → 1,470. Tests cover reversal, release, cancellation and marker reuse. |
| JUMP · bd560501, 7b218bef, 162017bf | One book in one pane owns Back and Forward. A main-thread handoff transfers the loaded document to that pane’s cache. Unaccepted loads close on cancellation. Eviction or disposal closes accepted documents. | PDF content 3,384 → 3,191, setup 1,127 → 1,098, navigation 840 → 805. Removed 92 unused local aliases and nine redundant fields. Tests cover late delivery, eviction, reversal and independent panes. |

The temporary characterization pass ran 2,222 app tests. The integrated build passed 2,252 app and 3,402 shared tests, architecture, portability and both Debug assemblies. The same 74 Pixel 8 Pro checks passed before and after (six PDF, 46 navigation and reader, 22 media). These checks do not measure frame times. A separate offline ExoPlayer test exercised two WAV chunks per chapter before stream cleanup.


### Follow-up ownership and cleanup

| Responsibility | Owner and reset | Checks |
| --- | --- | --- |
| PDF slider and zoom | One pending scrub per pane. Direct jumps and disposal cancel the delay. Attached cameras collect reset requests without replay. A new request cancels the old animation. | Virtual time covers supersession and disposal. Keep 200 ms scrub and 300/400 ms camera animations. |
| Cached PDF ratios | Only the entry still attached to the same document may publish one correction. Reopen retries interrupted work. | Interrupted pass, no-change pass and subsequent warm reuse. |
| EPUB selection | A delayed extension must still point to its outgoing selection. Clear, replacement or retraction invalidates it. | Delayed layout, dismissal and reversal. |
| Reader system bars | Each active reader window captures host appearance on entry, reapplies on configuration changes and restores on disposal. Activity retains edge-to-edge ownership. | EPUB controller 76 → 18 lines. PDF setup 1,098 → 1,053. |
| Startup and indexing | One inventory gate per ViewModel. Each delayed job retains its delay. The index observes local rows only while enabled. Activity flush callbacks unregister at final ViewModel clear. | Splash and inventory timeouts stay separate. Repeated enablement, shutdown, failure and recreation. |
| Listen | A pending sheet selection owns its parser result, archive, progress and error. Playback retains a separate current source until a playable replacement is ready. | Connect 36 → 29 lines. Verify supersession, unreadable archives and interrupted saves. |
| Voice and connection | A preview callback belongs to its engine. A queued speech start belongs to its connection attempt. | Delayed completion, failed binding, cancellation and explicit retry. |
| Runtime cleanup | All generated audio producers supply files or errors. No producer registered a custom stream. Media3 handles normal data sources. | Service creation 126 → 92 lines. The offline instrumented test uses generated WAV data and verifies completion counts. No paid voice calls. |

The second baseline included eight additional app tests (2,260 total). The WAV baseline ran on the Test profile with local player volume zero. Host comparisons use identical fixture inputs. Instrumented configuration dispatch covers effect ownership without claiming a physical rotation measurement.


Characterizations `3ace0238`, `e22f6569`, `bcc53541` preceded the following changes.

| Commits | Boundary |
| --- | --- |
| `2f0675dc`, `0de10f41`, `5697d460`, `580ec0f8` | Scrub, zoom, selection extension and cached geometry |
| `8b890481`, `b431b4a3`, `634e40a4`, `554b5af8`, `b79ce2d1`, `c4ee79be` | Index, position flush, obsolete preferences, readiness and tag assignment |
| `1a945592`, `ce21d832`, `173fbc4b`, `3c7d2474`, `b1c39060`, `07897404` | Listen, preview, TTS connection, stream retirement, dependencies and bars |

At `000aa59f`, 2,284 app and 3,400 shared tests passed. Two tests specific to the obsolete stream left with it. Largest added named function identified in this group was `requestConnection` (46 lines). The same 74 Pixel tests plus cached speech and two window tests passed (77).

### Library projection measurement

An isolated JVM test compared `47fa72f8` with `000aa59f` in one process. Medians per operation are in microseconds. These measure projection work only. Scheduling, database I/O, rendering and actual phone latency are outside the measurement.

| Books | Cold before → after | Unchanged before → after | Clear selection before → after |
| --- | ---: | ---: | ---: |
| 100 | 1,595 → 1,271 | 142 → 3.46 | 4.98 → 0.98 |
| 1,000 | 7,323 → 6,198 | 493 → 1.37 | 46.76 → 0.87 |

The reliable difference is structural. Unchanged projections reuse row and shelf lists. Clearing selection reads zero book rows at both sizes, down from one read per book. Cold runs still map every row. Small timing differences across sizes can reflect warmup.

### Final ownership audit

Baseline tests `3ecfe107` and `d9ca0131` captured file selection, displayed ratios, speech, shelf choice and replacement (2,295 app tests). All three existing narration integration tests passed on the Pixel before changes.

| Commits | Responsibility removed from the host | Remaining boundary |
| --- | --- | --- |
| `45d70fd5`, `d9edeb97`, `1605386a`, `9cdf1cdf` | Shared displayed ratios, one file resolution and a focused speech observer. Focus loss rechecks the book after waiting for the drawer. | Compose still owns viewport and drawer state. |
| `01e5927b`, `34a009b6`, `4976d279`, `616e8294`, `9cb75fc5` | Folder predicates avoid annotation parsing. The selected shelf or tag supplies the exact rows used by both rendering and Select all. | List order and stable book IDs stay with the library. |
| `e0c606bc`, `41f1daa8`, `d04340b4`, `433b1e29` | One picker draft expires on navigation, rejects delayed submissions and preserves choices on retry. Filter updates after suspension use current state. | Composition owns route notification. The ViewModel owns submission. |
| `a7ed6714`, `1b59163a`, `c9d87db7`, `bf399ee2`, `5f24897a` | Summary streams, completion and cache writes have one owner per operation. Reopening the same chapter retains active work. Stale chapter and PDF source results are ignored. | Persisted PDF cache still uses title and display index. Same-title collisions need a separate cache decision. |
| `eba8ddc9`, `1f24c3aa`, `4a43c76e` | Paginator disposal invalidates pending links. Import classification leaves the UI thread and drops quadratic membership scans. Explicit stop invalidates narration attachments and retires listeners. | Provider permission and navigation remain at the Android boundary. |
| `6b94d466`, `fc9cc76a` | Removed 222 stale profile rules and unused test dependencies. | Release validation uses GitHub Actions. |

At `4bd96301` the app passed 2,329 tests and shared passed 3,400. A separate documentation commit changed HEAD during packaging. The monitored rerun passed against the new revision. Pixel 8 Test passed 84 checks including picker state restoration, narration release and all 77 earlier cases. From `6371ead1` to this point, Android production Kotlin shrank by 433 lines across 71 files. PDF content fell from 3,390 to 2,965 lines and setup from 1,180 to 1,038. EPUB host fell from 4,136 to 3,978. Unified library grew from 1,265 to 1,277 lines as session checks arrived. The largest named body added in a new Android file across the series was `pdfAnnotationHit` at 73 lines. It carries the existing hit-test logic out of the host. The summary overlay occupies 50 lines.

### Three priority hosts

The following measurements compare `6371ead1` with the follow-up commits below. File counts include imports, whitespace and comments. Function spans count declaration through the matching closing line, so nested declarations contribute to the containing function.

| Host | Initial lines | At `6a97287a` | After follow-ups | Examples |
| --- | ---: | ---: | ---: | --- |
| MainViewModel | 4,893 | 4,543 | 4,314 | Open 227 → 165, split repair 73 → 17, worker scheduling 124 → 84 |
| EpubReaderScreen | 4,560 | 4,204 | 4,195 | Host 4,136 → 3,776. Page geometry, search and Sync still share the composed viewport. |
| TtsPlaybackManager | 3,250 | 2,691 | 2,586 | Prefetch 260 → 237, skip 223 → 197, first chunk 184 → 166 |

At `6a97287a`, 2,355 app and 3,410 shared tests passed. The Pixel 8 Pro passed 92 checks including the previous speech scenario with two background pauses. The search test restores saved Compose state. It does not kill the process.

- `c5d7813f`, `883c1414` cover editable shelf actions and search return after re-query. `59368e8e` removes 45 unused Firebase profile rows.
- `64a15850`, `d517ed29` separate stop, replacement failure and ordinary chapter completion. A single ticket covers work before a session exists.
- `6a78d5b4`, `d336def8` replace four annotation export launchers with a single result owner.
- `f7de29b9`, `ec8b3a1c`, `46862c21` give EPUB narration a session-scoped projection, replacing six host effects. Clock-only updates stay out of the host. A restart at the same clip changes run identity. A newer manual seek owns the viewport.
- `b62fb778`, `0a787bac` replace eight split-workspace writes with one checked publication and test a missing file behind an available row.
- `07fecd6c` moves Media3 connection and UI metadata to session presentation and one immutable chapter snapshot. Removed the disabled transport button builders. The actual commands remain available.

### MainViewModel ownership map

Inventory at the 4,543-line workspace draft. The file has 101 direct `_internalState.update…` calls. Several writes can belong to the same operation. Keep the immutable reader snapshot until a consumer needs a different lifetime. Do not mirror it in a second store.

| Order | Existing boundary | Owner and lifetime | Contract and acceptance |
| --- | --- | --- | --- |
| A | Split panes (616–710) | PdfWorkspace, one revision in ReaderScreenState per reader session | Probe each pane once off Main. Commit only a matching revision. Preserve focused exit, missing-pane repair and cold restore. |
| B | Tab admission (440–532, 888, 3531) | A pure decision over the two live groups and the current library snapshot | No work with tabs disabled. Match first row, group order and admission limits. A newer tap or closed tab retires a delayed text switch. |
| C | Open and replacement (2998–3690, 3826–4000) | Foreground request identity before asynchronous work, reader generation once a book is selected | Import may finish after navigation. A stale result cannot reopen a book or clear its replacement. Exercise simultaneous search, tab, notification and provider callbacks. Remove unobserved event sends before moving admission. |
| D | Reader payload (restore, clear, seamless switch and open) | Session reducer owns initial locator, CFI, annotations, highlights, search link and launch origin | Replace or clear the complete payload together. Check restore, reader close and stale consumption. Preserve position drain and external-file cleanup ordering. |
| E | Synced folders (2094–2469) | Preferences own current bindings. Each scheduled scan owns its UI until superseded | Apply results to matching current bindings. Do not resurrect removed folders. A canceled predecessor must leave newer feedback alone. Keep provider work outside the write lock. |
| F | Exports (1640–1750) | ViewModel holds one pending document. The activity owns picker registration | A matching result consumes the rendered text once. Restore registration on recreation. Never guess the destination after process death. |
| G | Audio (267–279, 3020–3095, onCleared) | Preserve separate library and notification sheet preparation. Keep the service alive after UI dismissal | Reader and Listen requests use separate identities. Do not bind the service on ordinary startup. |
| H | Banner display, search, appearance | Observe the displayed message and its expiry. Keep existing search and appearance owners | Check repeated identical messages and persistent errors before changing the timer. Avoid another screen-wide state wrapper. |

B governs reader admission before C and D. E, F and the standalone Media3 and narration work can proceed independently. Serialize edits at the integration point. Match the quick JVM compiler to the app compiler and Compose plugin, then verify the combined result with Gradle and device tests.

#### Follow-up commits

| Area | Revisions |
| --- | --- |
| Tab admission, stale switches and parity | `f4eb3fc6`, `83627953`, `bfd8a24f` |
| Event retirement, delayed notifications, startup and file opens | `7e62b1b6`, `7f0a7d25`, `a3169e56`, `8ed0fbe7`, `5bd5f52e`, `6ab8ce63` |
| Speech cache, prefetch and profile | `98130273`, `5580c504`, `84766f04` |
| Folder binding persistence and foreground scan feedback | `5d9af117`, `e99b8a3f` |
| EPUB navigation lifetime and file size checks | `eb7ccfee`, `44f5380b` |

### Final review

Across the three priority hosts the reduction was 1,608 lines. Across all production Kotlin under `app/src/main/kotlin` the net reduction was 415 lines (5,139 added, 5,554 removed). The difference includes new owners and regression fixes. The reader hosts still compose platform controls, report measured geometry and coordinate scroll effects. Moving each argument to a forwarding object would keep those dependencies and hide the active writers.

- A buffered navigation channel had four producers and no receiver. The same isolated JVM test reached the parser 64 times on the earlier build, then stalled on request 65. With state-driven navigation alone, all 70 requests reached the synthetic parser. The test also checks that file-open logging issues no provider query. The review-request channel and its old counter writes were unused. Existing preferences remain untouched.
- A differential JVM probe compared 20,000 tab actions across 1,000 deterministic snapshots. A smaller 800-case sample remains in the test suite. Group admission preserves first-match ordering and skips scanning disabled tabs. No duplicate library ID set is retained.
- Generated speech uses one readiness map. Detach a retired generation before scheduling cleanup. Check generation again on the player dispatcher before publishing timing or scheduling lookahead. The permanent AI voice cache survives. Existing skip and notification commands still work independently of presentation.
- A refused replacement scan leaves its predecessor under observation. Worker completions update only the same enabled folder configuration. The app keeps existing grants, storage formats and deletion policy.
- Canceling an awaited page scroll left a navigation flag set in a coroutine probe. The current request now clears it on every exit. Overlapping requests use a sequence number to keep an older completion from clearing a newer one.

#### Remaining limits

The remaining investigations require distinct evidence or a policy choice. First, destructive actions on replaced library rows need a store-level identity check. A screen-only refresh cannot close that race. Second, persisted PDF summary keys can collide after inserting a blank or opening a book with the same title. A cache migration needs a separate compatibility decision. Third, the media service can serve more than one host. Changing cross-host playback priority needs an explicit behavior contract. Keep the proposed profile-wide deletion rules separate from the shipped Cloud Library.

The local comparisons cover JVM projection work and Debug correctness. No signed release, frame-time or memory comparison was made. Tests used local media, simulated stale callbacks, saved-state recreation and configuration changes. They do not establish behavior with live paid voice services, actual process death, a physical keyboard or every drag on a split screen. A release performance claim requires matched production runs.

At `44f5380b`, architecture and portability checks, both Libre Debug assemblies and 5,799 host tests (2,389 app and 3,410 shared) passed with no skips. The Pixel 8 Pro Test profile passed the same 92 checks on the resulting APKs, including six PDF tests, nine library and restored-search tests, eight cached voice, system bar and narration tests, 46 reader and navigation tests, 22 media tests and one two-pause background speech test.

### Follow-up audit from `03201528`

| Host | Lines before pilot → now | Function span since the previous audit |
| --- | ---: | --- |
| MainViewModel | 4,893 → 4,131 | openBook 165 → 153, switchToFileSeamlessly 117 → 96 |
| EpubReaderScreen | 4,560 → 4,143 | EpubReaderHost 3,776 → 3,746 |
| TtsPlaybackManager | 3,250 → 2,350 | First chunk 166 → 86, prefetch 237 → 41 |

Those hosts shrank by 2,079 lines. Including extracted owners and fixes, production Kotlin under `app/src/main/kotlin` shrank by 629 lines (5,573 additions and 6,202 deletions). The largest new function in this follow-up is `prepareSpeech` at 46 lines. The pilot’s 73-line `pdfAnnotationHit` remains the largest addition across the series.

- `87f531db`, `73ca2710`, `6b5a4d61` · The document opening owns the search request. After resolving the return location, a reader must claim the same hit and opening ID before changing history. The session owns the query after the claim. A reservation supersedes pending search but preserves the visible PDF’s annotation request until replacement or close. Reopening the same URI issues a new identity. Tests cover stale claims, rollback and an equal hit under a new opening.
- `be2a6764`, `0f073795` · First playback and lookahead share the provider response rules. Only the first request can retry a rate limit. The player still owns insertion and checks for gaps. In release, the before/after diagnostics skip two playlist snapshots per insertion. For a list growing from one to 1,000 items, those loops would visit 999,999 entries. This is a source-level count. It does not measure optimized device speed.
- `b0a1a3c0`, `4dbf87d9` · The state holds one delivery per announcement. One collector owns expiry until replacement or cancellation. A repeated message restarts the timer. Scan progress persists until completion. Tests cover identical notices, stale dismissal, unrelated updates, cancellation and the three-second boundary through the library projection.
- `d7bc1a22`, `45f34242`, `08b47270` · Removed obsolete preference constants, three unused remembered states and a duplicate file ID helper. The vertical reader removes the bookmark matched on screen. Retained the existing sheet API because the replacement changes partial expansion.

Architecture and shared portability checks and both Libre Debug assemblies passed. `cb684d63` passed 5,816 host tests. `95457115` passed 5,820 (2,410 app and 3,410 shared), with zero failures or skips. The second full build recompiled the state projection callers after the isolated harness encountered an old `ReaderScreenState.copy` signature. The GitHub checks for [the preceding revision](https://github.com/fpqc/doxa/actions/runs/53091126311) passed all six jobs.
The Pixel 8 Pro Test profile passed 121 checks on the `95457115` Debug APKs. These comprised six PDF, 29 reader menu and handoff, nine library and restoration, 46 navigation and layout, eight voice and overlay, 22 audio and one two-pause background speech check. `8498bf1c` isolates the legacy bookmark read by title. `c0c640f3` restores the prior media route after playback tests. Notification permission was already present.

No signed comparison, process kill, physical keyboard sequence or complete split-pane gesture matrix was run for this follow-up. The next candidates in order are a storage identity guard for delayed deletion after row replacement, a persisted PDF summary identity policy for same-title and virtual-page changes, and a playback priority contract across the reader and Listen. Each needs a separate behavior decision. Existing deletion policy and persisted formats are unchanged.

## Three-host cutover plan

At `12413ea2`, the three files total 10,188 lines, down from 12,703 at `6371ead1`. The remaining problem is who can change a book, a viewport or a playback session. MainViewModel still has 84 direct `_internalState.update` sites, EpubReaderScreen has 38 `LaunchedEffect` sites and TtsPlaybackManager has 30 `_ttsState.update` sites. Those are search counts. Several sites can implement one transition.

### Where decisions should live

Each arrow means “calls”. The named responsibilities below describe the proposed destination. Some already have a partial implementation. Reuse those owners before adding classes.

```mermaid
flowchart TD
  VM["MainViewModel · assemble and expose UI state"]
  VM --> OP["Reader opening · request through commit or cancellation"]
  VM --> IM["Library intake · parse, deduplicate and persist"]
  VM --> FS["Folders · registration, scanning and progress"]
  VM --> EX["External files · temporary copy, keep or retire"]
  IM --> DB["Book store"]
  OP --> DB
  EP["EpubReaderHost · compose and dispose"]
  EP --> VP["Viewport · layout readiness and navigation"]
  EP --> AN["Annotations · book data and layout-local lookup"]
  EP --> SY["Speech follow · attach, detach and locate"]
  EP --> UI["Chrome and input · controls, gestures and focus"]
  SY --> VP
  SY --> TT["Playback session · explicit commands and cursor"]
  TT --> LO["Device speech · focus, utterances and offsets"]
  TT --> PL["Generated playlist · seek, queue and transitions"]
  TT --> PR["Synthesis · demand, prefetch and cancellation"]
```

The reader can follow speech or detach. A change to a visible page must never seize the playback cursor. A file import can finish after the reader has moved on. Only the current open request can put its result on screen.

### First wave · three parallel tracks

| Track | Move together | Keep at the boundary | Proof before removal |
| --- | --- | --- | --- |
| OPEN | First move the import and recent-file pipeline (lines 2043–2325) and its parser lifetime out of the view model. Restore, explicit selection, tabs, search and notification entry converge on one open operation. Move reservation, resolution, commit, rollback and close invalidation together. | Reuse `PendingReaderOpens`. The import path can return a record without publishing it. The UI observes the existing immutable snapshot. | Check all six callers. Persist the row before notifying eligible SFTP additions and indexing search. Test already-parsed and metadata-only inputs. Delay restore behind a tap, close a tab mid-open, reopen the same URI and race two search hits. A losing request cannot replace or clear the winner. |
| VIEW | Move bookmark lookup, drawer edits and ribbon/slider markers into one layout-bound index. Then route TOC, search, saved positions and history through one page-resolution and navigation path. | `AnnotationSession` owns the book's marks. Rebuild only the index when layout changes. Keep pager and scroll calls inside the active composition. | Resolve a bookmark after rename, deletion and reflow. Shift chapter starts without changing total pages. Check spreads, canceled jumps, first and last pages and Back in both modes. |
| PLAY | Move Media3 lookup, seek, contiguous insertion, skip and gap recovery together. Add synthesis and prefetch as a second unit with the same generation guard. | The session owns the command version and cursor. The player owns its live playlist. Share the existing generated cache. | Prepare chunk 2 before 1, skip backwards, replace a session mid-request and retry a missing chunk. Check for gaps and duplicate IDs. Run both directions of real Listen and Read Aloud handoff. |

### Second wave · finish the lifetime boundaries

- **MainViewModel.** Separate imported records from temporary external documents. Give keep, ask, delete and crash recovery the same removal journal. Independently move folder changes, work admission and per-folder progress to the folder owner. Exercise a document already in the library and a temporary copy with the same bytes. Neither path may delete the original.
- **EPUB.** Separate the book's source position and durable writes from the layout's paginator and landing barrier. Give Sync, manual detachment and Back to Read Aloud one follow policy. Then split the paginated and vertical surfaces from shared controls. Keep selection, focus and frame-rate state at the point of use. Check both orientations, text size changes and navigation during pagination.
- **TTS.** Give device speech one owner for utterance IDs, focus, interruption, range callbacks, resume offsets and shutdown. Keep generated files and their cleanup in the generated path. Test late callbacks, voice replacement, audio focus loss and explicit resume after another player wins. Android's session can be idle while the reader retains its place.

### How to batch changes

1. Start with a failing or characterizing test for a full operation. List every writer, the identity that makes a late result valid and the event that ends its lifetime.
2. Introduce a concrete owner. Migrate all callers of one transition, then remove the old writer. Keep commits independently reversible. Avoid a new callback per field, parallel mutable snapshots or a general event bus.
3. Run small Kotlin suites per commit. Integrate the three tracks in one Libre build. Continue on independent changes during CI. Run the relevant Pixel flows against the exact build under review. Keep user data intact.
4. Record which decisions the host no longer makes, which jobs disappear on disposal and which duplicated code was removed. Report the total production delta alongside host sizes. For changes to hot paths compare matched optimized builds before claiming a performance win.

A track is complete when its owner can reject a stale result, perform the transition and clean up without reaching back into host fields. Line counts alone cannot establish that.
