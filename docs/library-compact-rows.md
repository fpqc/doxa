# Home, Library and compact rows

Android design and implementation tracker. Unchecked stages describe planned behavior.

## Implementation stages

- [x] L1 · Small rows, Large rows and Grid. Test preference migration, restart, independent shelf settings and the Android layout picker.
- [x] L2 · Separate Home from Library. Move collection search and Back handling to Library. Verify resume, import, empty results and passage hits.
- [x] L3 · Bottom navigation and Library settings. Verify all destinations, the four editable slots, More, global appearance, mini players and restored tab positions.
- [x] L4 · Scrollable filter strip and full filter sheet. Verify combined filters, counts, Apply, reset and cancellation. Connect storage filters to verified copy state in L7.
- [x] L5 · Collapsed selection sheet, shelf shortcuts and mixed finish actions. Verify gesture direction, accessibility and selection changes. Defer file removal to L7.
- [x] L6 · Copy properties to a book or shelf. Verify single-source eligibility, rule conflicts, review, cancellation and undo.
- [ ] L7 · Track verified local and remote copies, storage filters and transfers. Test on-demand downloads, upload on add, protection of originals and explicit finish cleanup.
- [ ] L8 · Synchronize deletion and handle conflicts. Exercise confirmation, blocked files, retries and offline devices with disposable books.
- [ ] L9 · Validate the complete redesign on phone and tablet, including large text, rotation, process restoration and reader return.

![Three Doxa screens showing eight compact book rows, the More sheet and the bottom navigation editor with More locked in fifth place](library-compact-rows.svg)

[Open the full-size mockup](library-compact-rows.svg). From Library, tap **More → Library settings → Bottom navigation** to change the first four shortcuts. The preview shows the default order.

Tap the up arrow beside *The Odyssey* to **Sync to remote**. Tap the down arrow beside *The Moonstone* to **Download to this device**. A ring surrounds the arrow while *The Time Machine* uploads and *Twenty Thousand Leagues Under the Sea* downloads. The percentages under the authors show reading progress. The pin beside *The Odyssey* is independent of storage.

### L1 validation

The debug build, architecture check and three focused tests passed for migration, layout persistence and independent shelf preferences. Pixel 8 Pro Test sessions #1556 and #1558–1561 verified the picker and all three layouts with the same library. Five full Small rows fit below the existing Home card compared with three Large rows. Grid survived a restart. Restored the original book in overview at page 94 of 271. The import button still overlaps part of the lowest visible row and progress rounding differs between Grid and rows. Check clearance in L3. The rounding fix below resolves the label mismatch.

### L2 validation

The debug and instrumentation builds, architecture check and 39 unit and host tests passed. Pixel 8 Pro Test #1573 passed 24 instrumentation tests, including resume, empty history, import callbacks, scrolling across layouts, filtered empty results and a passage target. Sessions #1574, #1576 and #1578–1580 verified Home → Open library, search, keyboard dismissal, the Reading filter and reader return. Back cleared the query while retaining Reading. Sessions #1582–1583 verified eight Small rows in Library, restored Grid and All, returned through the drawer to Home and resumed the original book at page 94/271 in overview. The import button still overlaps part of the last row. Check this with the new bar in L3.

### L3 validation

The debug and instrumentation builds, architecture check and 41 focused unit and host tests passed. Pixel 8 Pro Test #1593 passed 27 instrumentation tests including large text, overflow selection, shortcut editing and a layout check with a mini player, Import and the book area. The bar, editor and More sheet inherit the global Material theme and typography. Checked the current custom theme on the Pixel without changing global settings.

Sessions #1596, #1599 and #1601 exercised the seven destinations, Back, replacing Library with Tags, swapping occupied slots, restarting, opening Library through More, dragging Listen from fourth to second and restoring defaults. The open shelf and scrolled Library grid survived tab switches. The last row cleared both Import and the bar. Restored Home and the original overview at page 94/271.

### L4 implementation

The single scrollable strip and full sheet share a draft. Apply counts matching search results. Clear all retains sort and view. Genre / tags uses book tags because the library has no separate genre field. Storage stays on All until L7 can verify copy state.

### L5 implementation

The selection sheet begins at 30% height, with horizontally scrolling actions and manual shelf shortcuts. Only the expanded sheet contains permanent deletion. Manual finish decisions are local and keep the saved percentage. Clearing a finished flag at the last page survives reopening. Automatic download cleanup waits for L7.

### L6 implementation

Copy properties to… opens for a single eligible source. Book and shelf targets use the full collection. Review supports separate style and rule groups, conflict handling and skipping local changes on shelves. A single Undo restores unchanged targets.

### L4–L6 combined validation

Built the OSS debug app and Android tests together. The architecture check, 45 focused unit and host tests and 37 Pixel 8 Pro Test checks passed (#1612). The tests cover filter intersections and cancellation, selection gestures, mixed finish counts, deletion cancellation, single-source eligibility, conflicts, local changes, repeat copies and undo. Transfer tests use separate fixture preferences.

Live sessions #1609, #1610 and #1613 checked the fixed filter footer, collapsed and expanded selection, the empty-shelf shortcut, both destination lists, review and Back. The 17-book library offered 16 book targets. Returned to overview at 94/271. No original files were deleted. Verified storage filters, transfer actions and automatic download removal remain in L7.

### Upstream fixes before L2

* Episteme #655 · Filter options scroll between the title and fixed actions. Debug and Android test builds and the architecture check passed. Pixel Test #1564 passed all four filter tests, including selection of the final tag at 360 × 420 dp. Keep this regression case for L4.
* Percentage labels · Pixel Test #1566 confirmed 34.7% displays as 35% on Continue Reading, Grid, Small rows and Large rows. All four filter tests passed again. Debug and Android test builds, layout unit tests and the architecture check passed with the PDF changes present. The display change leaves saved progress untouched.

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

Home and Library are separate Android destinations on the customizable bottom bar. Existing saved destinations retain their numeric IDs. Library uses ID 6. Import files is the plus button in the top bar on both screens. Listen and the shelf list use that position for Add audiobook and New shelf.

* **Home** keeps Continue Reading, up to five other recent books and a link to the full Library. Put the last book within a single tap. Hide the card if there is nothing to resume.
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

### Play Books filter reference

Observed in Library → Books on the Pixel 8 Pro, Test profile, with five uploads. Swiping left twice exposed the full single-line strip. In order it showed **Filters** (sliders button), **Title A–Z**, **Uploads**, **Format**, **Download status**, **Progress**, **Genre**, **Author name**, **Small grid view** and **Clear all**. Title A–Z and Uploads were filled chips showing the current sort and ownership. The remaining dropdowns were outlined. Genre opened a short bottom sheet with just All in this library.

The sliders button scrolls away. Swipe right to return to it. Tapping it opens a nearly full-height sheet with a handle, fixed Filters heading and fixed **Clear all** and **Apply** buttons. Between them, outlined groups scroll vertically. Each selected row has a filled background. The order differs from the strip.

| Group in sheet order | Choices seen on Test | Selected |
| --- | --- | --- |
| View | List view, Small grid view, Large grid view | Small grid view |
| Sort | Author A–Z, Percent complete 0–100, Percent complete 100–0, Recent, Title A–Z | Title A–Z |
| Format | All, Ebooks, Audiobooks, Comics | All |
| Download status | All, Downloaded, Not downloaded | All |
| Progress | All, Not started, In progress, Finished | All |
| Ownership | All, Purchases, Uploads, Samples | Uploads |
| Genre | All was the only option | All |
| Author name | All, then three named authors with a book count beside each | All |

Back dismissed the sheet with the original filters intact. Reopening started at View. A further left swipe at the end of the strip switched to Shelves. Returning to Books preserved the strip offset.

### Doxa filter strip

Use a single horizontally scrolling row with Filters, Sort, Storage, Format, Progress, Genre, Author name, View and Clear all. Let the next chip peek into view. Keep gestures inside the strip at either end so a swipe cannot switch destinations. Tapping a chip opens its group. The Filters button opens all groups with Storage first and the same fixed footer. Use the same selections in both places. Apply commits the draft and Back discards it. Clear all clears filtering while preserving the chosen view and sort.

Use Doxa’s storage states in place of store ownership and download status. Use supported file formats, the three reading states above plus All, and genre and author values from library metadata with counts. Offer Small rows, Large rows and Grid under View. Keep sort separate from reading status so a manually finished book can retain its actual percentage.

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

[Open the full-size action sheets](library-book-actions.svg). Once expanded, show the selected book’s cover, title, author, reading progress and storage state above the shortcuts. Keep **Add to shelf** and the appropriate finish action after the transfer shortcut. Show **Copy properties to…** last for an eligible single book. Change the first shortcut according to the file’s location.

| Book | First shortcut | Result |
| --- | --- | --- |
| Local only | **Sync to remote** | Upload the existing book or open remote setup. Keep the original on this device. |
| Remote only | **Download to this device** | Save a readable copy without opening the book. |
| Synced with a removable cached copy | **Remove download** | Clear the cache for this book. Keep the remote file, bookmarks and annotations. |

The synced example shows an on-demand download. Disable **Remove download** for a protected copy and explain why. Under the separate red **Permanently delete** action, name the affected copies, bookmarks and annotations. Always show the [confirmation dialog](#permanently-delete) before deleting them.

### Copy properties to…

![Copy properties to… with Both selected, shelf and filtered book destinations, and a review of styles, word rules and TTS rules](library-copy-properties.svg)

[Open the full-size property picker](library-copy-properties.svg). Open **Copy properties to…** from exactly one eligible source book. Keep its cover and title visible. Put **What to copy** above the independent **Shelf** and **Book** destination switch.

| What to copy | Included in review |
| --- | --- |
| **Both** (default) | All available style and replacement groups below. |
| **Styles** | Character, Paragraph and Reading themes. Leave all replacement rules untouched. |
| **Replacements** | Book-specific word replacements and TTS replacements. Leave styles untouched. |

Start each new transfer on **Both**. Preserve the choice across destination changes, filtering and Back from review. Recalculate eligible destinations and counts when the choice changes. Exclude the source from both lists, including when it belongs to a target shelf.

* **Shelf** lists current shelves by name with the number of eligible books directly on each shelf. Exclude tag views. Filter by shelf name.
* **Book** lists eligible titles and authors from the entire library, including books outside the current shelf, search or storage filter. Exclude the source and show each book once. Filter by title or author.
* Match partial text as the reader types, ignoring case and surrounding whitespace. In the example, typing `THE` also finds *Twenty Thousand Leagues Under the Sea*. Keep the filter visible as results scroll. Show the result count, provide a clear button and preserve each list’s query and scroll position when switching. If nothing matches, offer **Clear filter**.

Extend the review in `StyleTransfer.kt` to **Review properties**. Show the source, destination, affected count and only the chosen groups. Include the sample for styles. Give **Word replacements** and **TTS replacements** separate checkboxes with rule counts so either can be copied alone. Disable empty or unsupported groups. Never interpret an empty source as a request to clear destination rules. Disable **Apply** when nothing would change.

Copy only rules belonging to the source book. Keep their order, matching options and enabled states. Append new rules after existing destination rules, skipping exact duplicates. Flag conflicting rules in review and keep the destination version by default. Leave global rules, global overrides, speech settings, reading progress and annotations untouched. For a shelf, skip books with local changes in the chosen groups by default and report the skipped count.

**Back** returns to the filtered list. **Apply** copies the checked groups once with one **Undo** covering the entire transfer. Later edits to the source do not propagate. Verify all three choices on book and shelf targets, including TTS alone, an empty rule list, repeated copies and undo of a combined transfer.

### One or more selected books

![A finished book offers Mark not finished and Copy properties to…. A mixed pair offers both finish actions in a horizontally scrolling row.](library-finish.svg)

Show the selection count and mark selected covers. Taps toggle books while the sheet is collapsed. Keep transfer targets separate. Offer **Sync to remote** for untracked local books, **Download** for online-only books and **Remove downloads** for downloaded books. In mixed selections show each applicable transfer with its eligible count. In one horizontally scrollable row, show applicable transfer actions, **Add to shelf**, then the finish actions. Keep recent shelves and **View all** stationary below the strip. Let the next action peek in when space runs out. Swiping left or right reveals shortcuts without expanding the sheet. Bring each focused action fully into view. Keep permanent deletion out of this row.

**Copy properties to…** requires exactly one selected book with transferable styles or book-specific replacements. Remove it immediately when a second book is selected, even when only one selected book has transferable properties. Recheck the source before opening the picker. Restore it when selection returns to one eligible book.

### Finished status and cached downloads

The supplied Play Books example shows **Mark not finished**. The reported behavior is that explicitly marking a book finished removes its download, while reading to the end keeps it. The following rules adapt that distinction to Doxa’s storage policies.

| Selection | Shortcut | Result |
| --- | --- | --- |
| All unfinished | **Mark as finished** | Finish the selected books and remove eligible downloads on this device. |
| All finished | **Mark not finished** | Clear the finished flag and retain the last reading position. Leave file availability unchanged. |
| Mixed | Both shortcuts | Each acts only on books that need the change. Show the affected count for each action. |

Only a direct **Mark as finished** command may trigger this cleanup. Apply the same eligibility checks as **Remove downloads** below. Limit removal to closed, replaceable on-demand downloads with a verified remote copy and no pending edits. Preserve originals, mirrors and books kept offline. If verification fails, retain the file. Keep the library entry, reading position, shelves, bookmarks and annotations. A removed download moves from Online-downloaded to Online and offers **Download**.

Reading to the end or receiving a finished flag from sync keeps the download. **Mark not finished** restores In progress if reading has started or Not started otherwise. Do not immediately mark it finished again merely because the saved position is at the end.

Test the same cached title by reading to the end and by explicitly marking it finished. Only the second path should remove its download. Repeat with a protected file. Select a finished book and an unfinished book, scroll both ways and verify that each finish action skips the other group, including its downloads. Confirm **Copy properties to…** disappears for the pair and returns for one eligible source.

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

Offer **Small rows**, **Large rows** and **Grid**. Small rows is the initial Library view when no layout preference exists. Large rows preserves the existing card. Keep the grid's cover options. Preserve a saved grid or list choice as Grid or Large rows respectively. Doxa persists the old boolean alongside other state, so an existing false value cannot reliably distinguish a deliberate grid choice from an old default.

* In `AppUiModels.kt` and `MainViewModel.kt`, replace the Library boolean with a persisted layout choice. Keep the separate shelf preference independent.
* In `MainScreen.kt` and `UnifiedLibraryScreen.kt`, host the four shortcuts and More in the main scaffold and separate the Home and Library routes. Move collection search and its Back handling with Library. Keep the current content-search result rows for matched passages.
* In `SharedAndroidUnifiedLibraryHome.kt`, remove the gap between compact items and avoid stacking outer and inner horizontal padding. The current Continue Reading slot is already optional.
* In `LibraryScreen.kt`, reuse the book title, author, availability, progress and selection logic. Keep `SharedMobileLibraryBookListCardFrame` for Large rows. Check shared callers in shelf and folder views before changing defaults.

Verify on a narrow phone, the Pixel and a tablet. Compare identical books in all three views, including long titles, missing authors, blank covers, pinned books, offline items and active downloads. Check large text, screen-reader order, selection, rotation, reopening a book and restoration after process death.
