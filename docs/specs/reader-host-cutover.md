# Three-host cutover plan

At `12413ea2`, the three files total 10,188 lines, down from 12,703 at `6371ead1`. The remaining problem is who can change a book, a viewport or a playback session. At that revision MainViewModel had 84 direct `_internalState.update` sites, EpubReaderScreen had 38 `LaunchedEffect` sites and TtsPlaybackManager had 30 `_ttsState.update` sites. Those are search counts. Several sites can implement one transition.

## Where decisions should live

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
  EP --> UI["Reader input · controls, gestures and focus"]
  SY --> VP
  SY --> TT["Playback session · explicit commands and cursor"]
  TT --> LO["Device speech · focus, utterances and offsets"]
  TT --> PL["Generated playlist · seek, queue and transitions"]
  TT --> PR["Synthesis · demand, prefetch and cancellation"]
```

The reader can follow speech or detach. A change to a visible page must never seize the playback cursor. A file import can finish after the reader has moved on. Only the current open request can put its result on screen.

## First wave · three parallel tracks

| Track | Move together | Keep at the boundary | Proof before removal |
| --- | --- | --- | --- |
| OPEN | First move the import and recent-file pipeline (lines 2043–2325) and its parser lifetime out of the view model. Restore, explicit selection, tabs, search and notification entry converge on one open operation. Move reservation, resolution, commit, rollback and close invalidation together. | Reuse `PendingReaderOpens`. The import path can return a record without publishing it. The UI observes the existing immutable snapshot. | Check all six callers. Persist the row before notifying eligible SFTP additions and indexing search. Test already-parsed and metadata-only inputs. Delay restore behind a tap, close a tab mid-open, reopen the same URI and race two search hits. A losing request cannot replace or clear the winner. |
| VIEW | Move bookmark lookup, drawer edits and ribbon/slider markers into one layout-bound index. Then route TOC, search, saved positions and history through one page-resolution and navigation path. | `AnnotationSession` owns the book's marks. Rebuild only the index when layout changes. Keep pager and scroll calls inside the active composition. | Resolve a bookmark after rename, deletion and reflow. Shift chapter starts without changing total pages. Check spreads, canceled jumps, first and last pages and Back in both modes. |
| PLAY | Move Media3 lookup, seek, contiguous insertion, skip and gap recovery together. Add synthesis and prefetch as a second unit with the same generation guard. | The session owns the command version and cursor. The player owns its live playlist. Share the existing generated cache. | Prepare chunk 2 before 1, skip backwards, replace a session mid-request and retry a missing chunk. Check for gaps and duplicate IDs. Run both directions of real Listen and Read Aloud handoff. |

## Second wave · finish the lifetime boundaries

- **MainViewModel.** Separate imported records from temporary external documents. Give keep, ask, delete and crash recovery the same removal journal. Independently move folder changes, work admission and per-folder progress to the folder owner. Exercise a document already in the library and a temporary copy with the same bytes. Neither path may delete the original.
- **EPUB.** Separate the book's source position and durable writes from the layout's paginator and landing barrier. Give Sync, manual detachment and Back to Read Aloud one follow policy. Then split the paginated and vertical surfaces from shared controls. Keep selection, focus and frame-rate state at the point of use. Check both orientations, text size changes and navigation during pagination.
- **TTS.** Give device speech one owner for utterance IDs, focus, interruption, range callbacks, resume offsets and shutdown. Keep generated files and their cleanup in the generated path. Test late callbacks, voice replacement, audio focus loss and explicit resume after another player wins. Android's session can be idle while the reader retains its place.

## How to batch changes

1. Start with a failing or characterizing test for a full operation. List every writer, the identity that makes a late result valid and the event that ends its lifetime.
2. Introduce a concrete owner. Migrate all callers of one transition, then remove the old writer. Keep commits independently reversible. Avoid a new callback per field, parallel mutable snapshots or a general event bus.
3. Run small Kotlin suites per commit. Integrate the three tracks in one Libre build. Continue on independent changes during CI. Run the relevant Pixel flows against the exact build under review. Keep user data intact.
4. Record which decisions the host no longer makes, which jobs disappear on disposal and which duplicated code was removed. Report the total production delta alongside host sizes. For changes to hot paths compare matched optimized builds before claiming a performance win.

A track is complete when its owner can reject a stale result, perform the transition and clean up without reaching back into host fields. Line counts alone cannot establish that.

## Ownership after both waves

| Lifetime | Owner | End of work |
| --- | --- | --- |
| Incoming request | `PendingReaderOpens` and `ReaderDocuments` | A newer claim or a close invalidates late navigation. A completed library import can still stand. |
| Import and external copy | `LibraryImports`, `LibraryIntake` and `ExternalDocuments` | Persist before advertising additions. Only the current close prompt can retire a copy. Wait for the writer of that ID and URI before retiring it, including on reimport. |
| Folder | `LibraryFolders` | The database captures the rows removed by unlink in one transaction. A failed provider lookup is insufficient evidence for removal. |
| Book | `EpubBookPosition`, `AnnotationSession` and `EpubSpeechFollow` | Keep source coordinates across reflow. Manual browsing can detach speech follow without moving the playback cursor. |
| Layout | `EpubLayoutSession`, `EpubBookmarkIndex`, `EpubBookJumps` and `ManualPageTurns` | Cancel superseded moves and release interrupted holds. Resolve the landing against the active layout. A page count alone cannot identify a layout. |
| Playback | `TtsPlaybackManager`, `DeviceSpeechPlayback`, `GeneratedSpeechPlaylist` and `GeneratedSpeechSynthesis` | The session owns command identity. Device callbacks and generated work must still belong to the active session before advancing it. |

### Reader controls and document changes

- A cover tap resumes the book. A search hit uses the same location check and waits for the saved position so Back can return to it. Both lose authority when a later request wins.
- `EpubPageTracking` captures the last durable locator when switching tabs during restoration. An explicit exit can use a reflow anchor. Only a settled final count can establish the last page.
- `EpubBookmarkPlacement` binds the ribbon and toolbar to the same index. A vertical tap captures its location before the asynchronous CFI lookup. `EpubSpeechStarts` likewise fixes the selected passage before requesting permission.
- `ReaderAutoScrollSession` owns the resume deadline. Closing or manually pausing the controls cancels it. Speed preferences may be global or per book. `ReaderDefinition` discards late responses when the reader dismisses a lookup.
- Each PDF pane keeps the two dock bounds separately. `PdfViewerTextBoxSurfaceState` sends a list edit’s cursor to the selected box. Only the matching acknowledgement consumes the request.
- `PdfDocumentSaves` keeps each mounted document’s writer with its latest snapshot. A queued save captures its page immediately. A lifecycle flush reads the latest page of that same mount, even after switching tabs.
- Each `RichTextController` loads one book’s legacy page text. Leaving the editor no longer writes a read-only copy back to disk. Conversion and page edits share a queue. Conversion requires an idle layout and saves and verifies the replacement boxes before retiring the unchanged source. If the second write fails, both copies can remain. Retrying with the same layout reuses matching boxes. A mismatch stops conversion.
- `EpubPaper` resolves the theme and panel overrides. The current composition shares one decoded texture with the controls and the active reading mode. Changing opacity reuses the image.
- `ManualPageTurns` retains the turn until the speed reader resolves its destination. Replacing the spread cancels that lookup. A late overview tap cannot close the new overview or move speech after layout replacement.
- `LibraryStartup` releases waiting tasks once, after the initial inventory or its fallback. The splash has its own deadline. Closing a library tab also retires an admitted open without opening a sibling or stopping speech.

### Audit and validation

The host composes the paginated and vertical surfaces. Page availability, search focus, image export and turn completion now have separate lifetimes. Keep the two surfaces on the same navigation and speech policy. The remaining composition function is large. Split it when a distinct operation can move with its state and cancellation, without a second copy of reader state.

The focused regression suites exercise superseded opens, late PDF publication, folder replacement, edited bookmarks, interrupted turns, page availability, speech handoff and generated playback ordering. Device checks remain separate. On an actual book, check bookmark edits through reflow, search and Back in both orientations, volume keys during search, and a spread change during a drag with Sync or speed reading active. Check both playback handoff directions. Use matched optimized builds for performance comparisons.
