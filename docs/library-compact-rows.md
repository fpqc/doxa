# Home, Library and compact rows

Design proposal for Android. No layout or navigation changes have shipped with this note.

![Three Doxa screens showing eight compact book rows, the More sheet and the bottom navigation editor with More locked in fifth place](library-compact-rows.svg)

[Open the full-size mockup](library-compact-rows.svg). From Library, tap **More → Library settings → Bottom navigation** to change the first four shortcuts. The preview shows the default order.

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
| Status | Download or downloaded symbol at the trailing edge | Reserve a 48 dp touch target for a download action when available. Announce status to accessibility services. Keep pin and selection visible. |
| Detail | No permanent tag strip or progress bar | Keep tags, full metadata and progress bar in Large rows and book details. |

The current list spends 132 dp on content, 24 dp on vertical padding and 12 dp between cards. In 680 dp of usable list space that gives four complete rows. Small rows should fit seven, approaching eight, at normal font scale. Keep the whole row tappable and preserve long-press selection.

## Preferences and implementation

Offer **Small rows**, **Large rows** and **Grid**. Small rows is the proposed initial Library view, replacing the current grid default. Large rows preserves the existing card. Keep the grid's cover options. Preserve a saved grid or list choice as Grid or Large rows respectively. Doxa persists the old boolean alongside other state, so an existing false value cannot reliably distinguish a deliberate grid choice from an old default.

* In `AppUiModels.kt` and `MainViewModel.kt`, replace the Library boolean with a persisted layout choice. Keep the separate shelf preference independent.
* In `MainScreen.kt` and `UnifiedLibraryScreen.kt`, host the four shortcuts and More in the main scaffold and separate the Home and Library routes. Move collection search and its Back handling with Library. Keep the current content-search result rows for matched passages.
* In `SharedAndroidUnifiedLibraryHome.kt`, remove the gap between compact items and avoid stacking outer and inner horizontal padding. The current Continue Reading slot is already optional.
* In `LibraryScreen.kt`, reuse the book title, author, availability, progress and selection logic. Keep `SharedMobileLibraryBookListCardFrame` for Large rows. Check shared callers in shelf and folder views before changing defaults.

Verify on a narrow phone, the Pixel and a tablet. Compare identical books in all three views, including long titles, missing authors, blank covers, pinned books, offline items and active downloads. Check large text, screen-reader order, selection, rotation, reopening a book and restoration after process death.
