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
