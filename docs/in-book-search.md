# In-book search · Doxa interaction specification

Implement this flow while extracting search from [EpubReaderHost](../app/src/main/java/com/aryan/reader/epubreader/EpubReaderScreen.kt). The extraction is complete when the book-scoped session drives the new controls and passes the acceptance checks below. Retain the existing search engine and support imported EPUBs. Search only the open book.

Use the measured Play Books hierarchy, spacing, touch targets and keyboard behavior with Doxa’s orange Material primary and uniform slider track. Keep the reader’s typography, page color and layout. Verify the unconfirmed interactions before finalizing them.

## The reading experience

The reader can look up a passage, compare occurrences, and decide whether to keep reading there or return. Preserve the place where they opened search throughout the session. **Done** keeps the selected passage. **Back** lets them retrace their steps. Neither action needs a second confirmation button.

## Reference behavior and geometry

Measured in portrait on a 1,008 × 2,244 px Pixel display at 2.25 px/dp. Use the screenshot coordinates for visual checks only. Respect safe areas, font scaling, RTL and the available width. The app controlled the toolbar and body. Gboard controlled the keyboard motion.

| Region | Observed geometry | Doxa implementation |
| --- | --- | --- |
| Top bar | y 122–248 px, 56 dp high. Field starts at x 144 px. | Replace the ordinary toolbar contents in the same space. Keep a leading collapse arrow, one line of editable text, clear when nonempty, and trailing overflow. |
| Search entry | The central card spans about 70% of the screen. Neighbors remain visible. | Keep the overview stationary. Let the keyboard cover the bottom. Preserve page scale and horizontal alignment. |
| Results header | Count at x 54 px. Web action at x 670–954 px with a 48 dp touch target. | Keep the 48 dp header and 24 dp count inset. Omit the web action in Doxa. Leave the trailing space clear except for progress while searching. |
| Result row | Glyph at the leading side. Text spans x 144–954 px, a 64 dp leading and 24 dp trailing inset. First title y 419, page line y 466, snippet y 533 px. | One full-width tap target. Stack a section title, quieter page label, 12 dp gap and multiline context. Use natural heights. Preserve the match inside the visible excerpt. |
| Match overview | Chapter and page centered around y 1963 px. Bottom buttons y 2082–2190 px. | Place the location below the card. Use a bottom row with 48 dp targets, Done at the leading edge, a centered ordinal, then Previous and Next. Keep the ordinal centered even when one control is disabled. |

The reference showed two complete long snippets and part of a third. A single number used one line. Use the book’s theme on the pages and the app’s Material surface for results and navigation. In the observed dark theme the snippet highlight was blue and the page highlight was translucent blue. Preserve readable text contrast.

## Interaction contract

| Starting state and action | Result | Position and history |
| --- | --- | --- |
| Reading → tap page center → Search | Open overview and focus **Search in book**. Show the IME. | Capture one stable origin plus the visible page thumbnail, when available. |
| Enter or edit text | Show Clear. Keep the preceding body behind the keyboard. | No page motion or history entry. |
| Submit via IME Search or hardware Enter | Hide keyboard and start an in-book search. Keep toolbar and query stable. Indicate progress in the header. | Keep the current page. Do not navigate automatically to the first hit. |
| Response arrives | Replace the body in place with count and ordered rows. Keep one row per occurrence, including repeated hits on one page. | A new query starts its list at the top. Reject stale responses. |
| No matches | Show **No results in this book** and the large search glyph. Leave the field editable. | Preserve the origin and current page. Distinguish a failed search from a successful empty response. |
| Tap a result | Hide the list, retain the query, show match controls and move the overview. Highlight the chosen occurrence once the destination is ready. | Store the list scroll position. Resolve an exact locator before falling back to page or chapter. |
| Previous or Next | Update ordinal and move to the corresponding occurrence. Disable Previous at the first and Next at the last. Disable both for a single hit. | Move only when the destination spread changes. A same-spread step changes the highlight without shifting the page. |
| Tap the query in match mode | Focus the field over the selected passage. Keep the current highlight until a replacement commits. | Preserve the selected occurrence, list and origin. |
| Clear query | Empty the draft and refocus. Keep the preceding response while editing. | Clearing text does not commit another search or dismiss search mode. |
| Done in match mode | Remove search chrome and highlights. Restore ordinary overview with the location and slider. | Keep the chosen passage. Show the original location as Return to previous when different. |
| Return to previous | Use the same paginated jump as search and bookmarks. | Resolve the original locator after any reflow. Retire the return marker on arrival. |
| Pan in overview during search | Keep the highlight on the selected occurrence, even after panning away and back. | Cancel motion. Done accepts the visible location and ends search. |
| Tap any preview page, including one without matches | Read that page full-screen. Keep the selected occurrence marked only at its original location. A center tap restores the same match controls with the keyboard hidden. | Retain the query, ordinal, list and origin. Clear the session on a settled spread change. A cancelled turn keeps the mark. |
| Tap the centered page after Done | Close overview and read at the chosen location. | Commit the settled location through the normal reader position writer. |

### Back and collapse

The reference has two different X controls. The top one clears text. The bottom one ends the match session. Give them separate accessibility labels.

Pixel Test sessions 116–125, numbered fixture. With the keyboard hidden on 0018, one Back followed by four seconds at rest restored 0001 with the ordinal and match controls. A second Back restored the list. The top arrow from 0018 went directly to the list. Leaving that list in the reference once showed 0002 with a marker for 0001. Doxa should restore the actual origin reliably.

### Back behavior to reproduce

- With the keyboard open, the first Back hides it and preserves the current body and query.
- From the match view, reproduce the observed reverse movement toward the original place and the return to the submitted results. Retain the query. Keep Done separate, since it stays at the passage.
- From an unselected results list, Back returns to the ordinary overview at the origin. From the returned list in the numbered test, the top collapse arrow restored the ordinary overview on page 1.
- On close, invalidate pending work so a late response cannot reopen the list, move the pager, or install a highlight.

### Open reference checks

Repeat the settled Back and collapse checks after manual page movement and after changing queries. Verify the last item in a multi-hit list and whether the count stays pinned while scrolling. Test full-screen reading separately from panning the overview. Do not add another confirmation step or an extra Back step to fill the gaps.

## Motion

Use the measured position spline for discrete paginated jumps. Count visible spread intervals, including any fractional displacement at interruption. From rest, for start and target indices a and b, let D = min(abs(b − a), 15). At D = 0 update the highlight in place. Otherwise use the cubic Bézier with control points (0.175, 0.5) and (0.35, 1) and duration round(590 × D^(ln(0.9)/ln(0.78))) milliseconds.

| Travel | 1 | 2 | 4 | 15 or more |
| --- | ---: | ---: | ---: | ---: |
| Duration from rest | 590 ms | 792 ms | 1,062 ms | 1,860 ms |

For a long jump show the first eight and last eight spreads in travel order. The first card of the destination group follows the last source card at the same spacing. There is one animation clock and no pause at the join. For example, 0001 → 0417 displays 0001–0008 then 0410–0417. Doxa chooses this route independently of thumbnail availability. A displayed book page number need not correspond to a single spread.

Query edits and response swaps have no horizontal travel. The recorded keyboard transition took roughly 270 ms. Follow Android IME insets instead of imposing that duration. Remove the inherited full-height vertical results slide. Reduced motion and e-ink skip the page animation. Direct drags remain attached to the pointer. Use the same Material primary color along the full slider track.

### Repeated destinations during a jump

A new track tap replaces the destination immediately. Continue from the currently visible fractional spread and start a fresh bounded route toward the new target. A reversal should change direction promptly. Keep the thumb and counter on the newest choice while cards pass underneath. Reserve the width of the full page count so the track and return marker stay put when the digit count changes. A drag takes control once it crosses horizontal touch slop.

Check a second forward tap, an early and a late reversal, and three alternating taps. Step through the recording around each release. A single frame showing a superseded target is a failure. For search, apply the same rule to the selected occurrence and discard stale highlights. Verify search separately when its controls are implemented.

In Pixel Test session 59, the numbered Play Books fixture responded to each tap before the previous animation finished. Early and late reversals traveled about two card widths in the first tenth of a second after the thumb changed. These observations support retargeting without adding a velocity carryover model. They measure visible slider behavior only.

### Continuous vertical reading

For discrete jumps in native vertical reading, aim for a quick macOS-style movement. Use **one symmetric ease-in/ease-out lasting about 250 ms total**, regardless of distance. Accelerate from rest, reach peak speed halfway through, then decelerate to rest. At 125 ms the reader should be halfway to the target. Include any chapter handoff in the same interval. Continuous text exposes a skipped section, so avoid the paginated 8+8 cut. Leave direct scrolling and gesture flings unchanged.

Start with cubic Bézier (0.42, 0, 0.58, 1) as a Doxa approximation. The macOS comparison describes the desired feel. The curve and duration have not been measured on macOS. Verify nearby matches, several screens of travel, chapter crossings and beginning-to-end jumps in both directions on each renderer. Check for visible cuts, pauses and a second settling animation.

## Rendering and responsiveness

Use the measured timing for deliberate movement only. Let the renderer finish earlier. There is no minimum spinner time, artificial delay, simulated blank card or wait for the whole book to repaginate.

- Present the draft immediately. On submit start work alongside IME dismissal. Commit the current response on the next available frame. Preserve the measured row geometry as content arrives.
- Resolve the chosen occurrence and prepare its spread first. Reuse the live page renderer for the visible neighbors on each side of the join. Skip the omitted interior entirely. A cache miss must never change the route.
- Prepare the highlight as soon as matching layout coordinates are available. Reveal it with the selected page at settle, without an extra timer. For a match already on the centered spread, apply it immediately.
- Validate on the same EPUB and device with warm and cold caches. Record submit to first useful row, selection to first moving frame, time to readable destination, missing visible cards, and frame intervals. Report latency separately from the programmed spline duration. The aim is zero visible blank cards and a legible target by settle. These are acceptance goals, not measured performance claims.
- Confirm that no query leaves the open book. Omit the reference app’s web search action.

## Integration boundaries

- In [EpubReaderSearch.kt](../app/src/main/java/com/aryan/reader/epubreader/EpubReaderSearch.kt), retain the existing EPUB search and location engine. Use the persistent bottom row for match navigation. Keep draft text separate from the submitted query so typing cannot invalidate the displayed result set.
- In [EpubReaderScreen.kt](../app/src/main/java/com/aryan/reader/epubreader/EpubReaderScreen.kt), let the overview remain visible during entry and match navigation. Gate toolbar and slider visibility by the search state so hidden controls cannot receive touches or accessibility focus.
- Keep session state scoped to the book. Store origin, committed query, draft, ordered hits, active occurrence identity, list offset, and current request generation. Identify each occurrence by its book location and within-location occurrence index. Page numbers are presentation data.
- Reuse [PaginatedJump](../app/src/main/java/com/aryan/reader/epubreader/PaginatedJump.kt) for actual movement. Only the newest navigation request may commit its highlight. A manual drag interrupts motion. On layout change resolve the stable locator again. Use one history entry for a completed search excursion.
- Announce the result count after submission and the ordinal with location after selection. Keep controls reachable with large text. Move focus to the selected row when returning to results. Preserve the visible reading order in two-page or RTL mode.

## Acceptance checks

1. From page 20 in the reference *Pride and Prejudice*, submit **netherfield**. The reference gave 73 hits and rows at pages 18 and 19. Compare occurrence order and context when Doxa pagination differs.
2. Replace **bingley** with **netherfield**, then submit an unmatched term. Verify that typing preserves the earlier body, loading is distinct from no matches, and only the latest response wins.
3. Select the first hit, move forward and backward, and check both endpoint buttons. Try two occurrences on one spread. Ensure only the active occurrence is highlighted after each settle.
4. Compare Done and Back. Done keeps the chosen passage and offers Return to previous. Verify the Back sequence against the settled-state reference check above. Reflow before returning and verify the original text still appears.
5. From rest near the beginning, search **warmest gratitude** in the last narrative paragraph. Compare the motion with a far slider tap and a return jump. Test both directions, rapid retargeting and a mid-flight drag.
6. Confirm disabled motion, e-ink, large text, two-page layouts and RTL. Open a second book while a query is pending and confirm the first book cannot change the second.

The paginated motion controller and uniform track are already in Doxa. The session, controls and selected-occurrence painting are implemented. [EpubSearchSession](../app/src/main/java/com/aryan/reader/epubreader/EpubSearchSession.kt) owns preview entry, interruption and return. See the [reader tracker](epub-reader-refactor.md#native-search-display-and-interruption) for acceptance evidence. Recreate the active search from a book-scoped query and occurrence after configuration changes. Resolve the location again after pagination starts. The reference measurements cover portrait Android. The shared workspace keeps the illustrated original in `local-tools/play-books-search-flow.md` and detailed observations in `local-tools/play-books-search-spec.md`.
