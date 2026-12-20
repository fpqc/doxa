# Home, Library and compact rows

Design proposal for Android. The layout, navigation and [library synchronization](#library-synchronization) changes below are proposals.

![Three Doxa screens showing eight compact book rows, the More sheet and the bottom navigation editor with More locked in fifth place](library-compact-rows.svg)

[Open the full-size mockup](library-compact-rows.svg). From Library, tap **More → Library settings → Bottom navigation** to change the first four shortcuts. The preview shows the default order.

Tap the up arrow beside *The Odyssey* to **Sync to remote**. Tap the down arrow beside *The Moonstone* to **Download to this device**. A ring surrounds the arrow while *The Time Machine* uploads and *Twenty Thousand Leagues Under the Sea* downloads. The percentages under the authors show reading progress. The pin beside *The Odyssey* is independent of storage.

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
| Transfer | Download arrow with a progress ring | Put [transfer actions](#transfer-actions) at the trailing edge. Give each action a 48 dp target separate from the book row. |
| Detail | No permanent tag strip or progress bar | Keep tags, full metadata and progress bar in Large rows and book details. |

The current list spends 132 dp on content, 24 dp on vertical padding and 12 dp between cards. In 680 dp of usable list space that gives four complete rows. Small rows should fit seven, approaching eight, at normal font scale. Keep the whole row tappable and preserve long-press selection.

## Filters and selection

### Long press

![The Moonstone selected with the drawer at 30% height, then expanded to reveal Permanently delete below recent shelves](library-long-press.svg)

[Open the long-press mockup](library-long-press.svg). Start every new selection with the drawer occupying the **bottom 30%** of the screen, matching the Play Books reference (897 of 2,992 pixels). Keep the library undimmed and scroll the selected row into view if the drawer would cover it. Lifting the finger after a long press must never trigger a shortcut.

Show the handle, quick actions, **Add to shelf**, **View all** and the tops of recent shelf covers. Adding more books keeps the drawer collapsed. Swipe up or use **Expand actions** on the handle to reveal the full sheet. Allow scrolling within it on short screens or with large text.

Keep **Permanently delete** below the fold for every selection, even on a tablet or with no recent shelves. While collapsed, exclude it from display, touch targets and accessibility focus. Verify that collapsing the drawer or starting a new selection resets its scroll position and hides the action again.

### Expanded selection and confirmation

![Storage filter, an expanded two-book selection sheet with shelf shortcuts and a red Permanently delete action, and the confirmation dialog](library-selection.svg)

[Open the full-size selection mockup](library-selection.svg). The example filters the eight books above down to the two remote books that are available offline.

### Storage filter

Put **Storage** first in Filters, above reading status and format. Use text-only options with a highlighted, outlined selection and announce the selected option. Omit transfer icons from both the options and the active filter chip. Choose one option and combine it with the current search and other filters. Show the matching count on Apply and a removable chip above the results. **Clear all** restores All.

| Option | Include |
| --- | --- |
| **All** (default) | Every library entry, including errors and pending transfers. |
| **Local** | Books without a confirmed remote copy, including queued or failed initial uploads. |
| **Online** | Remote books without a verified, readable device copy. |
| **Online-downloaded** | Remote books with a readable device copy, including cached, kept offline, mirrored and successfully uploaded local files. |

Classify books by their stored copies even when the network is down. An in-progress transfer or warning can replace the icon without moving a row to a different filter. Update membership once the copy is verified or removed.

### Single-book actions

![Three expanded action sheets for a local-only book, a remote-only book and a synced book with a removable download](library-book-actions.svg)

[Open the full-size action sheets](library-book-actions.svg). Once expanded, show the selected book’s cover, title, author, reading progress and storage state above the shortcuts. Keep **Add to shelf**, **Mark as finished** and **Copy styles** in the same positions. Change the first shortcut according to the file’s location.

| Book | First shortcut | Result |
| --- | --- | --- |
| Local only | **Sync to remote** | Upload the existing book or open remote setup. Keep the original on this device. |
| Remote only | **Download to this device** | Save a readable copy without opening the book. |
| Synced with a removable cached copy | **Remove download** | Clear the cache for this book. Keep the remote file, bookmarks and annotations. |

The synced example shows an on-demand download. Disable **Remove download** for a protected copy and explain why. Under the separate red **Permanently delete** action, name the affected copies, bookmarks and annotations. Always show the [confirmation dialog](#permanently-delete) before deleting them.

### Copy styles

![Copy to dialog showing the Shelf list, the Book list filtered by THE and the Review style dialog for The Moonstone](library-copy-styles.svg)

[Open the full-size style transfer mockup](library-copy-styles.svg). Offer **Copy styles** when one selected book supports reader styles. Open **Copy to…** with the source cover and title visible throughout selection. **Shelf** and **Book** switch between two lists in the same dialog. Show the active list immediately below its filter.

* **Shelf** lists current shelves by name with the number of eligible books directly on each shelf. Exclude tag views. Filter by shelf name.
* **Book** lists eligible titles and authors from the entire library, including books outside the current shelf, search or storage filter. Exclude the source and show each book once. Filter by title or author.
* Match partial text as the reader types, ignoring case and surrounding whitespace. In the example, typing `THE` also finds *Twenty Thousand Leagues Under the Sea*. Keep the filter visible as results scroll. Show the result count, provide a clear button and preserve each list’s query and scroll position when switching. If nothing matches, offer **Clear filter**.

Choosing a destination opens the existing **Review style** step in `StyleTransfer.kt`. Show the source, destination, sample and affected count. Let the reader choose Character, Paragraph and Reading themes. For a shelf, skip books with local changes by default. Global overrides retain priority. **Back** returns to the filtered list. Only **Apply** copies the chosen settings, once, with **Undo** available afterward.

### One or more selected books

Long-press a row to start selection. Show the count and mark selected covers. Allow taps to add or remove books while the sheet is collapsed. Keep transfer targets separate from selection. For multiple downloaded books, show **Remove downloads**, **Add to shelf** and **Mark as finished**. For untracked local books, replace Remove downloads with **Sync to remote**. In a mixed selection, show applicable actions with eligible counts. Below them, show recent shelves with cover previews and a **View all** link. Hide **Copy styles** when multiple books are selected because the transfer needs a single source.

**Remove downloads** clears only eligible cached files. In a mixed selection, show how many downloads can be removed and leave the others untouched. Disable the action when none qualify. Keep the catalog entries, reading positions, annotations, bookmarks, shelf memberships and server files. Stop keeping a book offline before removing its copy. Never evict a user-owned original or a mirrored file.

### Permanently delete

In the expanded sheet, place a red trash icon and **Permanently delete** below the shelf previews, separated by a divider. Tapping it opens a warning. For one book with both copies, show its title and the following message.

> **Permanently delete this book?**
>
> This will delete both the local and remote copies of this book, along with all its bookmarks and annotations. This cannot be undone.
>
> **Cancel**　 **Permanently delete**

Use a red confirmation button. Cancel, Back and dismiss return to the unchanged selection. For multiple books, show the count and adapt the warning to the actual copies affected. For local-only or online-only selections, name only the copies that exist. Always mention all bookmarks and annotations. Identify any original files outside Doxa that will be deleted.

Before confirming, check access to every affected copy. If a remote is offline or read-only, or a local original cannot be deleted, explain which books are blocked and let the reader revise the selection. Never silently downgrade permanent deletion to removing a download. On confirmation, cancel pending transfers for the selected books, propagate explicit deletion records and remove their files and associated reading data. Report partial failures per book and allow retry. Stale devices must not restore deleted books or annotations on reconnect.

## Library synchronization

**Sync the catalog automatically. Download book files on demand by default.** A reader can browse, search by title or author, organize shelves and see progress before downloading a book. Opening a remote title for the first time fetches the file and resumes at the saved location. Subsequent opens use the readable device copy, including in airplane mode.

### Transfer actions

Use the same controls in Small rows, Large rows, Grid and Shelves. Tapping an arrow transfers the file without opening the book, changing reading progress or selecting the row. The checkmark is the only passive symbol. Keep the selection mark on the cover.

Use the active Material theme’s **primary** color for the checkmark when both file copies are verified in sync. Use the same neutral gray for local-only upload and remote-only download arrows. Both actions remain enabled. During transfer, keep the arrow gray inside a primary-colored progress ring.

| Trailing control | When shown | Behavior |
| --- | --- | --- |
| Up arrow | Untracked local file, with or without a remote library attached | **Sync to remote** uploads the book or opens destination setup. Tap the row to read locally. |
| Down arrow | Online book without a usable device copy | **Download to this device** saves the file. Tap the row instead to download and open. |
| Arrow inside a progress ring | Upload or download in progress | Keep the arrow pointing in the transfer direction. Tap for progress details. Repeated requests join the same transfer. |
| Checkmark | The readable local file matches the verified remote revision | Announce “File synced and available offline.” Give the checkmark no separate tap target. Tap the row to open. |
| Warning | Missing file, failed transfer, lost access or unresolved sync conflict | Tap to see what happened and choose Locate, Retry, Reconnect or Review conflict. |

Fill the ring clockwise by bytes transferred. Use an indeterminate ring until the total is known. Announce the title, direction and transfer percentage separately from reading progress. Keep the arrow visible through verification. If one copy changes, offer the arrow for the required update. If both change, offer conflict review. Keep a readable copy usable during updates and after a failed refresh. Losing connectivity alone leaves the last verified state intact. The checkmark describes the book file independently of reading progress and annotation sync.

#### Sync to remote

* With a writable destination already selected, tap the up arrow to start the upload. If multiple destinations exist without a default, choose one. The same action in the selection sheet applies only to untracked local books.
* Without an attached remote, keep the same up arrow. Open **Library settings → Synchronization** to connect a writable library, then return to the chosen titles and ask the reader to confirm **Sync to remote**. Cancel leaves the files local. If the only destination is read-only, offer another destination.
* Reuse the upload queue even when **Always sync new local books** is off. A manual upload leaves that setting unchanged. Keep the book in Local until the remote copy is verified, then bind its existing book ID to the remote entry, show the checkmark and move it to Online-downloaded. Sync later changes under the chosen source policy.
* When offline, queue uploads to an already chosen destination. Explain the connection requirement for downloads. On failure, keep the original intact and offer Retry. A missing or disconnected source for an already tracked book requires reconnection before creating any new remote copy.

### Library settings → Synchronization

Configure sources and their storage policy here. Apply storage choices per device. Allow individual books in an on-demand source to be kept offline. Preserve explicitly configured mirrors and offline folders when upgrading.

| Mode | File behavior |
| --- | --- |
| **On demand** (default for new remote libraries) | Fetch on open or explicit download. Retain a reusable copy in Doxa’s cache. Under storage pressure, evict only replaceable copies that are closed and have no pending local changes. |
| **Keep offline** | Fetch the selected book or folder immediately, refresh changed files on sync and exclude them from automatic eviction. Show pending downloads until verified. |
| **Mirror** | Maintain a complete local folder and reconcile file changes in both directions. Require an explicit folder binding and write access for two-way changes. |

Only an explicit [permanent deletion](#permanently-delete) may delete the remote book. Never infer deletion from cache eviction, a failed scan, lost permissions or a disconnected server.

#### Always sync new local books

Under **Library settings → Synchronization**, offer **Always sync new local books**. Default it to off. Show the helper text “Upload local files to the selected remote folder when you add them to your library.” Require a writable destination before enabling it and show the selected account and folder under the switch.

* Apply the setting to future local additions on this device. Leave existing books alone. Skip remote downloads, restored catalog entries and files already managed by a mirror.
* Keep the original readable while uploading. Queue offline additions across restarts and retry interrupted uploads without duplicating books or overwriting an unrelated file. Keep each queued upload bound to the destination chosen at import.
* Verify the remote copy before switching from Local to Online-downloaded. Preserve the original book ID, reading state and local file. A successful upload never makes a user-owned original eligible for cache eviction.
* If the reader disables automatic uploads, stop pending automatic transfers and keep the originals. Leave confirmed remote copies intact. Explain failures and offer Retry or a different destination.

### Data and provider behavior

* Keep a stable Doxa book ID across devices, renames and downloads. Bind it to a source ID, remote item identifier or mapped path, and remote revision. For SFTP, retain a mapping in the catalog so a rename can preserve identity. Flag ambiguous matches for review.
* Sync titles, authors, cover references, shelf membership, tags, reading positions, bookmarks and highlights independently of book transfers. Queue offline edits durably. Merge independent changes on reconnect, preserve explicit deletions and surface competing edits when they cannot be resolved safely. A file refresh must preserve newer reading state.
* Keep local URI, verified revision, storage policy, transfer progress and failures on the device. Verify a staged download against the requested revision and available size or hash before replacing a good copy. Keep interrupted transfers retryable. Never open a partial file.
* Use one provider interface for listing changes, fetching a revision and publishing supported changes. SFTP is the planned first provider. A future Drive adapter should use the same library behavior. Expose read-only sources explicitly and keep unsupported writes local. The reader receives a local document and book ID.

### Existing code and migration

Episteme’s `BookMetadata.toRecentFileItem()` already permits metadata without a local URI. `MainViewModel.downloadBook()` can download on open, but full sync also retries missing content automatically. Gate those paths by storage policy so an intentional eviction survives the next sync. Track remote origin separately from `isAvailable` and `isDeleted`. A missing local file alone cannot establish a remote source.

The existing `CloudFolderMaterializationMode` values describe whole roots. Reuse the manifest from `CLOUD_ONLY` for browsing and add per-book fetching and cache state. Preserve `KEEP_OFFLINE` and `LOCAL_MIRROR` behavior. Keep cached files outside the mirrored folder scan. The Android OSS Drive repository is a stub, so this design does not assume working Drive access.

### Synchronization checks

1. On a fresh device, sync a mixed library. Confirm that catalog refresh alone fetches no on-demand book files. Verify the text-only filter options and the mockup counts of eight total, three Local, three Online and two Online-downloaded.
2. Open one remote title twice during transfer. Verify one download, one open, the correct saved position and an offline checkmark. Reopen in airplane mode.
3. Remove the download, restart and sync twice. Verify the arrow returns, the file stays absent locally and a second device retains the book and reading state.
4. Interrupt an update, lose access to a folder and reconnect. Verify the last good copy remains readable and no remote deletion occurs. Check that offline edits survive.
5. Exercise offline retention, mirror conflicts and a read-only source. Verify that only replaceable cached books are evicted and each error offers a usable recovery action.
6. Import with automatic uploads off, then on while offline. Restart, reconnect and verify exactly one upload for the second book. Confirm the Local and Online-downloaded results change only after verification.
7. With disposable books, test single and mixed selections. Cancel permanent deletion and verify both copies and annotations survive. Confirm it and verify that files, bookmarks and annotations disappear across devices. Check a blocked deletion, an interrupted batch and retry.
8. Tap the up arrow without a remote, cancel setup and verify no upload. Connect a writable destination and retry with automatic uploads off. Verify the up arrow remains inside the ring until verification. Repeat with a mixed selection and check that only eligible books upload once.
9. Tap the down arrow and verify the download ring surrounds a down arrow. Confirm the book stays closed, its reading position stays unchanged and the synced checkmark appears only after verification.

## Preferences and implementation

Offer **Small rows**, **Large rows** and **Grid**. Small rows is the proposed initial Library view, replacing the current grid default. Large rows preserves the existing card. Keep the grid's cover options. Preserve a saved grid or list choice as Grid or Large rows respectively. Doxa persists the old boolean alongside other state, so an existing false value cannot reliably distinguish a deliberate grid choice from an old default.

* In `AppUiModels.kt` and `MainViewModel.kt`, replace the Library boolean with a persisted layout choice. Keep the separate shelf preference independent.
* In `MainScreen.kt` and `UnifiedLibraryScreen.kt`, host the four shortcuts and More in the main scaffold and separate the Home and Library routes. Move collection search and its Back handling with Library. Keep the current content-search result rows for matched passages.
* In `SharedAndroidUnifiedLibraryHome.kt`, remove the gap between compact items and avoid stacking outer and inner horizontal padding. The current Continue Reading slot is already optional.
* In `LibraryScreen.kt`, reuse the book title, author, availability, progress and selection logic. Keep `SharedMobileLibraryBookListCardFrame` for Large rows. Check shared callers in shelf and folder views before changing defaults.

Verify on a narrow phone, the Pixel and a tablet. Compare identical books in all three views, including long titles, missing authors, blank covers, pinned books, offline items and active downloads. Check large text, screen-reader order, selection, rotation, reopening a book and restoration after process death.
