# Home, Library and compact rows

## Using the library

**Home** resumes your current book and shows recent reading. **Library** shows the collection. Use the filters to narrow the list, or choose **Small rows**, **Large rows** or **Grid**. The floating **+** imports books. The cloud icon opens [Cloud Library](../../guides/cloud-library.md). Use **More → Library settings → Bottom navigation** to change the first four destinations. **More** stays at the end.

Long-press a book to select it. Tap other books to extend the selection. Scroll the shortcut row sideways for more actions. Select just one source for **Copy properties to…**. Choose a book or shelf and review the styles or replacements before applying. Less common actions are under **More**. Swipe up to reach **Permanently delete** and review the confirmation.

The rest of this page records the original design and test results. Mockups include proposed providers and preview controls. For current transfers, verification and removal, follow the [v3 guide](../../guides/cloud-library.md).

## Implementation stages

- [x] L1 · Small rows, Large rows and Grid. Test preference migration, restart, independent shelf settings and the Android layout picker.
- [x] L2 · Separate Home from Library. Move collection search and Back handling to Library. Verify resume, import, empty results and passage hits.
- [x] L3 · Bottom navigation and Library settings. Verify all destinations, the four editable slots, More, global appearance, mini players and restored tab positions.
- [x] L4 · Scrollable filter strip and full filter sheet. Verify combined filters, counts, Apply, reset and cancellation. Connect storage filters to verified copy state in L7.
- [x] L5 · Collapsed selection sheet, shelf shortcuts and mixed finish actions. Verify gesture direction, accessibility and selection changes. Defer file removal to L7.
- [x] L6 · Copy properties to a book or shelf. Verify single-source eligibility, rule conflicts, review, cancellation and undo.
- [x] L7 · Preview storage filters, transfer controls, feedback animations and synchronization settings.
- [x] L8 · Preview conflict, retry and remote deletion controls without changing remote data.
- [x] L9 · Validate the complete redesign on phone and tablet, including large text, rotation, process restoration and reader return.

![Three Doxa screens showing eight compact book rows, the More sheet and the bottom navigation editor with More locked in fifth place](library-compact-rows.svg)

[Open the full-size mockup](library-compact-rows.svg). From Library, tap **More → Library settings → Bottom navigation** to change the first four shortcuts. The preview shows the default order.

Tap the up arrow beside *The Odyssey* to **Upload to cloud**. Tap the down arrow beside *The Moonstone* to **Download**. A ring surrounds the arrow while *The Time Machine* uploads and *Twenty Thousand Leagues Under the Sea* downloads. The percentages under the authors show reading progress. The pin beside *The Odyssey* is independent of storage.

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

Play Books reference on Pixel 8 Pro Test (#1770, #1773, #1776) showed direct dragging in both directions, reversals, and short upward flicks. In #1773 the last 22 px after a partial pull fit a 600 ms quintic ease-out within 0.6 px. The reference stops reflect the available shelf content and do not determine Doxa’s heights.

Pixel 8 Pro Test #1765 passed 15 library tests. In #1766 a slow single-book drag moved the handle at most 8 physical pixels between recorded frames in either direction.

The selection sheet begins at 30% height, with horizontally scrolling actions and manual shelf shortcuts. Only the expanded sheet contains permanent deletion. Manual finish decisions are local and keep the saved percentage. Clearing a finished flag at the last page survives reopening. Automatic download cleanup waits for L7.

### L6 implementation

Copy properties to… opens for a single eligible source. Book and shelf targets use the full collection. Review supports separate style and rule groups, conflict handling and skipping local changes on shelves. A single Undo restores unchanged targets.

### L4–L6 combined validation

Built the OSS debug app and Android tests together. The architecture check, 45 focused unit and host tests and 37 Pixel 8 Pro Test checks passed (#1612). The tests cover filter intersections and cancellation, selection gestures, mixed finish counts, deletion cancellation, single-source eligibility, conflicts, local changes, repeat copies and undo. Transfer tests use separate fixture preferences.

Live sessions #1609, #1610 and #1613 checked the fixed filter footer, collapsed and expanded selection, the empty-shelf shortcut, both destination lists, review and Back. The 17-book library offered 16 book targets. Returned to overview at 94/271. No original files were deleted. Verified storage filters, transfer actions and automatic download removal remain in L7.

### L7 implementation

Library and shelf rows, cards and selections offer transfer controls. Unavailable or streamed books show Download. Available books show Upload to cloud. Only verified copies can receive the passive checkmark, demonstrated in Library settings → Cloud Library. The animated ring acknowledges a tap. Doxa-tan explains that synchronization is under construction.

### L8 implementation

Recovery controls in Cloud Library and confirmation for remote, sync-enabled and mixed selections open the construction popup. No partial deletion is attempted. Local-only confirmation uses the existing deletion path. Remote verification, conflict resolution, durable tombstones and retry queues belong to the separate online project.

### L9 implementation

The combined OSS debug build, architecture check, 45 unit and host tests and 43 Pixel 8 Pro Test checks passed (#1615). Compose exercised Small rows, Large rows and Grid at 360 × 740, 860 × 1280 and 1280 × 860 dp with 135% text, including the independent transfer target. Tablet dimensions and orientation changes were simulated on the Pixel. Saved-state restoration reopened Cloud Library. Live sessions #1616–1617 verified the construction popup, settings, selection, process restart and reader return. Restored page 94/271 in overview. No live provider or destructive remote action was tested.

### Demo animations

Agent δ offers a session-only transfer demonstration on Home, Library and Shelves.
It defaults off in every build. The Storage · Demo label identifies the simulation.
Upload and download show a 2.2-second progress ring followed by a checkmark.
Remove download restores the download arrow. Reset demo clears simulated states.
These actions never transfer or delete files or change the catalog.

The OSS debug build, architecture check, 45 unit and host tests and 46 Pixel
tests passed (#1621). Verified the hidden panel in the installed app (#1622)
and restored overview at page 94/271 after a cold restart (#1625).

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

Home and Library are separate Android destinations on the customizable bottom bar. Existing saved destinations retain their numeric IDs. Library uses ID 6. Every normal section header opens Cloud Library from a grey slashed cloud while disconnected or a primary-colored cloud while connected. Home and Library have a floating plus button for import. Listen and the shelf list offer Add audiobook and New shelf there. The floating action stays above the mini-player and bottom navigation and disappears during selection.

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
| Transfer | Download arrow with a progress ring | Put [transfer actions](../cloud/library-synchronization.md#transfer-actions) at the trailing edge. Give each action a 48 dp target separate from the book row. |
| Detail | No permanent tag strip or progress bar | Keep tags, full metadata and progress bar in Large rows and book details. |

The current list spends 132 dp on content, 24 dp on vertical padding and 12 dp between cards. In 680 dp of usable list space that gives four complete rows. Small rows should fit seven, approaching eight, at normal font scale. Keep the whole row tappable and preserve long-press selection.

## Filters and selection

### Long press

![The Moonstone selected with the drawer at 30% height, then expanded to reveal Permanently delete below recent shelves](library-long-press.svg)

[Open the long-press mockup](library-long-press.svg). Start every new selection with the drawer occupying the **bottom 30%** of the screen, matching the Play Books reference (897 of 2,992 pixels). Keep the library undimmed and scroll the selected row into view if the drawer would cover it. Lifting the finger after a long press must never trigger a shortcut.

Show the handle, quick actions, **Add to shelf**, **View all** and the tops of recent shelf covers. Adding more books keeps the drawer collapsed. Drag up or down from the handle, action row or shelf area. Tapping the handle does nothing. Keep accessibility Expand and Collapse actions and let Back collapse the sheet. Follow the finger to either stop. On release use the system fling threshold to choose direction, otherwise settle to the nearer stop. Use quintic ease-out over 600 ms for the remaining travel, finishing when less than half a pixel remains. Skip settling animation with reduced motion. Stop at the last row plus navigation padding. Cap the height at 76% and scroll longer content.

Pixel 8 Pro Test passed all 12 selection, transfer, demo and navigation tests (#1754). On the three-book selection (#1756), swiping up over the action row moved the handle from y = 1616 to 1493 on a 2244 px display, with the final action just above system navigation.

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
| **Local only** | Books without a confirmed remote copy, including queued or failed initial uploads. |
| **Cloud only** | Remote books without a verified, readable device copy. |
| **Downloaded** | Remote books with a readable device copy, including cached, kept offline, mirrored and successfully uploaded local files. |

Classify books by their stored copies even when the network is down. An in-progress transfer or warning can replace the icon without moving a row to a different filter. Update membership once the copy is verified or removed.

### Single-book actions

For a Calibre book with multiple readable formats, include **Choose format** in the single-book sheet, including for a downloaded book. Long-pressing the down arrow opens the picker directly. Preserve ordinary row long-press selection and omit the picker action from multi-selection. Follow the [Android format selection rules](../cloud/library-synchronization.md#android-format-selection) for tap defaults, replacement and advanced offline storage. Keep the compact row free of extra controls.

![Three expanded action sheets for a local-only book, a remote-only book and a downloaded book with a removable download](library-book-actions.svg)

[Open the full-size action sheets](library-book-actions.svg). The earlier illustration includes a book header. Omit it in both positions. The highlighted row identifies the book. Keep the shortcuts directly below the handle throughout the drag, preserving their horizontal position. Follow the finger and settle on release, stopping just below the last action. Keep the delete action inaccessible while collapsed. Keep **Add to shelf** and the appropriate finish action after the transfer shortcut. Show **Copy properties to…** last for an eligible single book. Change the first shortcut according to the file’s location.

| Book | First shortcut | Result |
| --- | --- | --- |
| Local only | **Upload to cloud** | Upload the existing book or open remote setup. Keep the original on this device. |
| Remote only | **Download** | Save a readable copy without opening the book. |
| Synced with a removable cached copy | **Remove download** | Clear the cache for this book. Keep the remote file, bookmarks and annotations. |

The synced example shows an on-demand download. Disable **Remove download** for a protected copy and explain why. Under the separate **Permanently delete** action, name the affected copies, bookmarks and annotations. Always show the [confirmation dialog](#permanently-delete) before deleting them.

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

Show the selection count and mark selected covers. Taps toggle books while the sheet is collapsed. Keep transfer targets separate. Offer **Upload to cloud** for untracked local books, **Download** for online-only books and **Remove downloads** for downloaded books. In mixed selections show each applicable transfer with its eligible count. In one horizontally scrollable row, show applicable transfer actions, **Add to shelf**, then the finish actions. Keep recent shelves and **View all** stationary below the strip. Let the next action peek in when space runs out. Swiping left or right reveals shortcuts without expanding the sheet. Bring each focused action fully into view. Keep permanent deletion out of this row.

**Copy properties to…** requires exactly one selected book with transferable styles or book-specific replacements. Remove it immediately when a second book is selected, even when only one selected book has transferable properties. Recheck the source before opening the picker. Restore it when selection returns to one eligible book.

### Finished status and cached downloads

The supplied Play Books example shows **Mark not finished**. The reported behavior is that explicitly marking a book finished removes its download, while reading to the end keeps it. The following rules adapt that distinction to Doxa’s storage policies.

| Selection | Shortcut | Result |
| --- | --- | --- |
| All unfinished | **Mark as finished** | Finish the selected books and remove eligible downloads on this device. |
| All finished | **Mark not finished** | Clear the finished flag and retain the last reading position. Leave file availability unchanged. |
| Mixed | Both shortcuts | Each acts only on books that need the change. Show the affected count for each action. |

Only a direct **Mark as finished** command may trigger this cleanup. Apply the same eligibility checks as **Remove downloads** below. Limit removal to closed, replaceable on-demand downloads with a verified remote copy and no pending edits. Preserve originals, mirrors and books kept offline. If verification fails, retain the file. Keep the library entry, reading position, shelves, bookmarks and annotations. A removed download moves from Downloaded to Online and offers **Download**.

Reading to the end or receiving a finished flag from sync keeps the download. **Mark not finished** restores In progress if reading has started or Not started otherwise. Do not immediately mark it finished again merely because the saved position is at the end.

Test the same cached title by reading to the end and by explicitly marking it finished. Only the second path should remove its download. Repeat with a protected file. Select a finished book and an unfinished book, scroll both ways and verify that each finish action skips the other group, including its downloads. Confirm **Copy properties to…** disappears for the pair and returns for one eligible source.

**Remove downloads** clears only eligible cached files. In a mixed selection, show how many downloads can be removed and leave the others untouched. Disable the action when none qualify. Keep the catalog entries, reading positions, annotations, bookmarks, shelf memberships and server files. Stop keeping a book offline before removing its copy. Never evict a user-owned original or a mirrored file.

### Hide from library

Offer **Hide from library** for one or more books, including books on a read-only Calibre server. Put it above the deletion divider in the expanded sheet. Hide immediately with **Undo**. Keep the file, download policy, shelf memberships, progress, bookmarks and annotations. Never close an active reader or interrupt playback.

Exclude hidden titles from Home, normal Library results, shelves, search and their counts. Offer **Hidden books** in Library’s overflow menu even when the visible library is empty. Support search, multiple selection and **Unhide** there. Restoring a title puts it back on its existing shelves. Keep visibility independent of the Storage filter. See [visibility across refreshes](../cloud/library-synchronization.md#visibility-and-deletion-permissions).

### Permanently delete

Keep this action below the fold. Choose the dialog by counting distinct remote destinations holding copies of the selected books. A device copy does not count as a second destination. Six connected servers with the selection on just one still get the simple warning.

#### Zero or one remote destination

If a selected Calibre book lacks delete permission, show the trash icon and label in muted gray with a lock. Keep the row focusable and tappable for an explanation. Give it the accessible action **Explain why deletion is unavailable**. Tapping opens the following dialog without invoking deletion.

> **Access Denied**
>
> You don't have permission to delete content from this Calibre server.
>
> You can hide this book and remove its download from this device. The server copy, reading progress, bookmarks and annotations will stay intact.
>
> **Cancel**　 **Hide and remove from device**

Cancel, Back and dismiss leave the selection unchanged. For a mixed selection, block permanent deletion for the entire selection. Identify the denied Calibre titles and show how many will be hidden and how many downloads will be removed. Leave all other titles untouched. If none of the denied books has a removable download, offer **Hide from library** instead and explain any protected copies. Follow the [local removal rules](../cloud/library-synchronization.md#visibility-and-deletion-permissions).

If the server is offline or permission is unknown, explain that access could not be checked and offer **Retry**.

When deletion is allowed, in the expanded sheet place a red trash icon and **Permanently delete** below the shelf previews, separated by a divider. Tapping it opens a warning. For one book with both copies, show its title and the following message.

> **Permanently delete this book?**
>
> This will delete both the local and remote copies of this book, along with all its bookmarks and annotations. This cannot be undone.
>
> **Cancel**　 **Permanently delete**

Use a red confirmation button. Cancel, Back and dismiss return to the unchanged selection. For multiple books, show the count and adapt the warning to the actual copies affected. For local-only or online-only selections, name only the copies that exist. Always mention all bookmarks and annotations. Identify any original files outside Doxa that will be deleted.

#### Multiple remote destinations

Open **Choose copies to delete** directly. List only locations holding selected books. Give **This device** and each remote library a checkbox, a book count and an expandable list of affected titles. Distinguish accounts and folders on the same host. Show external originals explicitly. Never preselect an unmanaged remote copy. Lock read-only copies with an explanation. Show **Retry** for unknown permissions or unavailable servers. Never silently exclude a blocked title from a batch. Require the reader to review and explicitly select a narrower scope. If nothing is writable, offer the applicable hiding action above.

Show **Delete bookmarks, annotations and reading progress** separately. Default it off whenever any copy will remain. Offer **Hide from library** for surviving titles so a refresh does not bring them back. Show the final number of copies, books and locations above **Cancel** and the red **Delete selected copies** button. Disable confirmation until at least one copy is selected. The [deletion rules](../cloud/library-synchronization.md#deleting-across-destinations) apply to both dialogs.

#### Confirmation and recovery

Before confirming, check access to every affected copy. If a remote is offline or read-only, or a local original cannot be deleted, explain which books are blocked and let the reader revise the selection. Never silently downgrade permanent deletion to removing a download. On confirmation, cancel pending transfers for the chosen copies and remove only the confirmed files and reading data. Report partial failures per book and location and allow retry. Stale devices must not restore deleted books or annotations on reconnect.

## Cloud Library

[Cloud Library v3](../../guides/cloud-library.md) supports one primary library, including verified download removal and confirmed remote deletion. Multiple writable destinations and the Calibre actions in these proposals are outside the current implementation.

[Cloud Library v4](../cloud/doxa-remote-v4.md) is planned for 1.0. Profiles let readers share one catalog while keeping personal reading data separate.

## Preferences and implementation

Offer **Small rows**, **Large rows** and **Grid**. Small rows is the initial Library view when no layout preference exists. Large rows preserves the existing card. Keep the grid's cover options. Preserve a saved grid or list choice as Grid or Large rows respectively. Doxa persists the old boolean alongside other state, so an existing false value cannot reliably distinguish a deliberate grid choice from an old default.

* In `AppUiModels.kt` and `MainViewModel.kt`, replace the Library boolean with a persisted layout choice. Keep the separate shelf preference independent.
* In `MainScreen.kt` and `UnifiedLibraryScreen.kt`, host the four shortcuts and More in the main scaffold and separate the Home and Library routes. Move collection search and its Back handling with Library. Keep the current content-search result rows for matched passages.
* In `SharedAndroidUnifiedLibraryHome.kt`, remove the gap between compact items and avoid stacking outer and inner horizontal padding. The current Continue Reading slot is already optional.
* In `LibraryScreen.kt`, reuse the book title, author, availability, progress and selection logic. Keep `SharedMobileLibraryBookListCardFrame` for Large rows. Check shared callers in shelf and folder views before changing defaults.

Verify on a narrow phone, the Pixel and a tablet. Compare identical books in all three views, including long titles, missing authors, blank covers, pinned books, offline items and active downloads. Check large text, screen-reader order, selection, rotation, reopening a book and restoration after process death.
