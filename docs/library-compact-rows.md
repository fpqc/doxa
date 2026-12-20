# Home, Library and compact rows

Design proposal for Android. The layout, navigation and [library synchronization](#library-synchronization) changes below are proposals.

![Three Doxa screens showing eight compact book rows, the More sheet and the bottom navigation editor with More locked in fifth place](library-compact-rows.svg)

[Open the full-size mockup](library-compact-rows.svg). From Library, tap **More → Library settings → Bottom navigation** to change the first four shortcuts. The preview shows the default order.

In the mockup, *The Odyssey*, *The Time Machine* and *Frankenstein* are local books. Only *Pride and Prejudice* and *A Room with a View* have checkmarks because they also have a remote source and are readable offline. The last three rows show a book ready to download, a download in progress and a failed download. The pin beside *The Odyssey* is independent of storage.

## Bottom navigation

Play Books keeps four equally spaced destinations visible on both Home and Library. Each has a label under its icon and the active icon sits on a tinted pill. On the test Pixel the bar took about 64 dp above the gesture inset. Keep the visible labels and selected icon treatment. Replace the hamburger menu with four customizable shortcuts and a fixed fifth button.

| Home | Library | Shelves | Listen | More |
| --- | --- | --- | --- | --- |
| Resume a book | Search and browse all books | Open and manage collections | Resume or browse audio | Open overflow |

Shelves is a first-class destination. One tap from anywhere on the bar opens it. Keep shelf creation, membership editing, custom ordering and the last open shelf here. Back from a shelf returns to the shelf list. Keep a book's Add to shelf action available in Library.

Keep all labels visible. Use the full width of each fifth for the tap target. Respect system insets and reserve space for the last row and any mini player. Hide the bar in the reader. Each destination retains its own scroll position. Switching tabs should never push another copy of a tab onto the Back stack.

**More** always occupies the fifth slot. Open a bottom sheet listing the destinations that are absent from the bar, followed by Library settings and the app settings entry. Initially include Tags, Folders and Catalogs. Keep theme, fonts and AI settings reachable. Mark the active overflow destination in the sheet. Back dismisses the sheet without changing the current screen.

### Library settings → Bottom navigation

Show all five positions in a live preview. Only the first four can be edited. Choose from Home, Library, Shelves, Listen, Tags, Folders and Catalogs. Selecting an occupied destination swaps the two slots. Offer drag to reorder, accessible Move left and Move right actions, and Restore defaults. Keep More fixed and outside the drag targets. Removing a shortcut moves that destination into More and preserves its state.

Save the ordered destination IDs once in the global library preferences, alongside the Library layout. Apply changes immediately across all main screens. Keep the editor in Library settings. Use the existing app appearance state for the theme, seed color, contrast, light and dark text dimming, and app font. Draw the bar and sheet with the same themed components as the rest of the app.

Verify a fresh install opens Shelves in one tap. Replace Library, reach it through More, swap two slots, restart and restore defaults. Check that More remains reachable at large font sizes, the mini player clears the bar, and changing the global appearance updates the preview, bar and sheet together.

## Home and Library

The drawer already says Home. Today that destination puts a Continue Reading card above the full collection. Split those jobs so the first visible book in Library stays in the same place when the most recent book changes.

* **Home** keeps Continue Reading, a short recent list and a link to the full Library. Put the last book within a single tap. Hide the card if there is nothing to resume.
* **Library** opens with search, sort, filters, a view selector and the books. Remove the Continue Reading card and redundant section heading here. Keep import, selection and inside-book search available.
* Remember the last destination. Returning from a book restores the originating view, query, filters, sort and scroll anchor. Changing layout keeps the first visible book in view. Leave the existing reopen-on-launch preference in control.

## What fits on a phone

On the Pixel 8 Pro in Test, Play Books showed the same five uploads in small grid and list views, sorted by title. At 1008 × 2244 pixels and 360 dpi, the list put the start of each cover about 191 pixels apart, or 85 dp. One taller cover increased the gap to about 91 dp. The first five rows fit above the bottom navigation with room to spare. No book had to be opened. The original grid and filters were restored. Pixel sessions #1532–1535.

| Element | Play Books observation | Doxa Small rows proposal |
| --- | --- | --- |
| Row | Flat background with a narrow gap | Minimum 86 dp, no extra card gap. Allow growth for larger fonts. |
| Cover | About 48 × 69 dp, 16 dp from the leading edge | Fit the art inside 48 × 70 dp with 8 dp above and below. Keep the placeholder the same size. |
| Text | Starts about 80 dp from the edge. Title, author and percent align across rows. | Use a 16 dp gap after the cover. Give the title first priority, then author, then progress. Allow a second title line when needed. Omit unknown values. |
| Status | Download or downloaded symbol at the trailing edge | Leave ordinary local books unmarked. Use the [storage indicators](#storage-indicators) for remote books and errors. Give actions a 48 dp target. |
| Detail | No permanent tag strip or progress bar | Keep tags, full metadata and progress bar in Large rows and book details. |

The current list spends 132 dp on content, 24 dp on vertical padding and 12 dp between cards. In 680 dp of usable list space that gives four complete rows. Small rows should fit seven, approaching eight, at normal font scale. Keep the whole row tappable and preserve long-press selection.

## Library synchronization

**Sync the catalog automatically. Download book files on demand by default.** A reader can browse, search by title or author, organize shelves and see progress before downloading a book. Opening a remote title for the first time fetches the file and resumes at the saved location. Subsequent opens use the readable device copy, including in airplane mode.

### Storage indicators

Use the same meanings in Small rows, Large rows, Grid and Shelves. Reading progress, selection and library pins are independent. Keep the selection mark on the cover. Reserve the trailing checkmark for remote books available offline.

| Indicator | Meaning | Action |
| --- | --- | --- |
| None | Ordinary local book with a readable file | Tap the row to read. |
| Download arrow | Remote book without a usable device copy | Tap the arrow to download only. Tap the row to download and open. |
| Checkmark | Remote book with a verified, readable device copy, whether cached, kept offline or mirrored | Open immediately. Show storage policy and available actions in book details. |
| Progress ring | File transfer in progress | Show percent when known. Repeated taps join the same transfer. |
| Warning | Missing local file, failed transfer, lost access or unresolved sync conflict | Explain the problem and offer the relevant action, such as Locate, Retry, Reconnect or Review conflict. |

Prioritize a blocking error, then an active transfer, then availability. Keep a readable copy usable during updates and after a failed refresh. A temporary loss of network alone leaves the existing indicators intact. If an uncached book is opened offline, explain that it needs a connection. Announce status and action to screen readers, including whether an older copy is still readable. A checkmark says nothing about reading completion or whether the latest annotation has uploaded.

### Library settings → Synchronization

Configure sources and their storage policy here. Apply storage choices per device. Allow individual books in an on-demand source to be kept offline. Preserve explicitly configured mirrors and offline folders when upgrading.

| Mode | File behavior |
| --- | --- |
| **On demand** (default for new remote libraries) | Fetch on open or explicit download. Retain a reusable copy in Doxa’s cache. Under storage pressure, evict only replaceable copies that are closed and have no pending local changes. |
| **Keep offline** | Fetch the selected book or folder immediately, refresh changed files on sync and exclude them from automatic eviction. Show pending downloads until verified. |
| **Mirror** | Maintain a complete local folder and reconcile file changes in both directions. Require an explicit folder binding and write access for two-way changes. |

**Remove download** clears only Doxa’s local copy. Keep the catalog entry, reading position, annotations, shelf membership and server file. Stop keeping a book offline before removing its copy. Never offer cache eviction for a user-owned original or a mirrored file. **Delete everywhere** is a separate, explicitly confirmed action for writable sources. Never infer it from cache eviction, a failed scan, lost permissions or a disconnected server.

### Data and provider behavior

* Keep a stable Doxa book ID across devices, renames and downloads. Bind it to a source ID, remote item identifier or mapped path, and remote revision. For SFTP, retain a mapping in the catalog so a rename can preserve identity. Flag ambiguous matches for review.
* Sync titles, authors, cover references, shelf membership, tags, reading positions, bookmarks and highlights independently of book transfers. Queue offline edits durably. Merge independent changes on reconnect, preserve explicit deletions and surface competing edits when they cannot be resolved safely. A file refresh must preserve newer reading state.
* Keep local URI, verified revision, storage policy, transfer progress and failures on the device. Verify a staged download against the requested revision and available size or hash before replacing a good copy. Keep interrupted transfers retryable. Never open a partial file.
* Use one provider interface for listing changes, fetching a revision and publishing supported changes. SFTP is the planned first provider. A future Drive adapter should use the same library behavior. Expose read-only sources explicitly and keep unsupported writes local. The reader receives a local document and book ID.

### Existing code and migration

Episteme’s `BookMetadata.toRecentFileItem()` already permits metadata without a local URI. `MainViewModel.downloadBook()` can download on open, but full sync also retries missing content automatically. Gate those paths by storage policy so an intentional eviction survives the next sync. Track remote origin separately from `isAvailable` and `isDeleted`. A missing local file alone cannot establish a remote source.

The existing `CloudFolderMaterializationMode` values describe whole roots. Reuse the manifest from `CLOUD_ONLY` for browsing and add per-book fetching and cache state. Preserve `KEEP_OFFLINE` and `LOCAL_MIRROR` behavior. Keep cached files outside the mirrored folder scan. The Android OSS Drive repository is a stub, so this design does not assume working Drive access.

### Synchronization checks

1. On a fresh device, sync a mixed library. Confirm that catalog refresh alone fetches no on-demand book files. Local books, including finished and pinned titles, have no storage checkmark.
2. Open one remote title twice during transfer. Verify one download, one open, the correct saved position and an offline checkmark. Reopen in airplane mode.
3. Remove the download, restart and sync twice. Verify the arrow returns, the file stays absent locally and a second device retains the book and reading state.
4. Interrupt an update, lose access to a folder and reconnect. Verify the last good copy remains readable and no remote deletion occurs. Check that offline edits survive.
5. Exercise offline retention, mirror conflicts and a read-only source. Verify that only replaceable cached books are evicted and each error offers a usable recovery action.

## Preferences and implementation

Offer **Small rows**, **Large rows** and **Grid**. Small rows is the proposed initial Library view, replacing the current grid default. Large rows preserves the existing card. Keep the grid's cover options. Preserve a saved grid or list choice as Grid or Large rows respectively. Doxa persists the old boolean alongside other state, so an existing false value cannot reliably distinguish a deliberate grid choice from an old default.

* In `AppUiModels.kt` and `MainViewModel.kt`, replace the Library boolean with a persisted layout choice. Keep the separate shelf preference independent.
* In `MainScreen.kt` and `UnifiedLibraryScreen.kt`, host the four shortcuts and More in the main scaffold and separate the Home and Library routes. Move collection search and its Back handling with Library. Keep the current content-search result rows for matched passages.
* In `SharedAndroidUnifiedLibraryHome.kt`, remove the gap between compact items and avoid stacking outer and inner horizontal padding. The current Continue Reading slot is already optional.
* In `LibraryScreen.kt`, reuse the book title, author, availability, progress and selection logic. Keep `SharedMobileLibraryBookListCardFrame` for Large rows. Check shared callers in shelf and folder views before changing defaults.

Verify on a narrow phone, the Pixel and a tablet. Compare identical books in all three views, including long titles, missing authors, blank covers, pinned books, offline items and active downloads. Check large text, screen-reader order, selection, rotation, reopening a book and restoration after process death.
