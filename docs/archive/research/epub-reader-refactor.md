# Doxa EPUB reader host refactoring guide

## Rolling Curl on dark paper

Play Books single-page checks on the numbered fixture (Pixel Test #2606, #2609–2612) showed a moving highlight on black and a shadow on white. The initial fix (#2597–2599) also removed the moving highlight. Both Doxa renderers now keep that highlight only beyond the single-page tip. Shading on the turning sheet and in spreads stays black. No Play Books spread comparison was made.

Libre Debug #2614–2616 passed six viewport and two adapter tests. On uniform black and white pages the sampled left edge stayed at 0 and 255. The tip reached 28 and 189 respectively, compared with 34 and 154 in Play Books at a different drag distance. The check covers highlight placement, not exact contrast or trajectory.

## Overview bookmarks and return navigation (validation pending)

- Space visible ribbons and return previews by their rendered widths plus 2 dp. Split overlapping tap regions at the midpoint. A hidden return leaves the bookmark slot available.
- In paginated overview, accept the current page to clear the origin. Back retraces a jump within overview. Chapter selection stays in overview. A full-screen search preview remains resumable until the first page turn.
- Play Books reference checks on the numbered fixture covered slider taps, dragging, flings, search, chapter selection and Back (Pixel Test requests #2454, #2457-2464 and #2466). Doxa compilation, automated tests and device checks remain pending.

## Speed Read and word highlighting (PR #4)

- Adapted randoomdude’s tokenizer, timing, ramp and word model from [PR #4](https://github.com/fpqc/doxa/pull/4) at ef5b162c. RSVP owns its cursor. The speech controller remains responsible for Sync, overview, manual turns and return to speech.
- Shared Android host tests passed for 14 tokenizer and 10 timing cases, including punctuation, source offsets and normalized preferences.

- Android session and paginator adapter passed 18 session tests, including cancellation, seek and resume, source boundaries and end of book.

- Read Aloud defaults to an orange word over its original yellow band. Voice and speech controls the setting. Only exact single-word device ranges qualify. Replacement speech, missing timing and authored narration retain the original paint path. DirectLocalTtsPlayerTest and SharedPlaybackFragmentTest passed (26 tests).

- Speed Read lives in Reader controls under Words. The gear shares the settings page. The attached panel returns to the current word. The detached band leaves browsing independent and preserves the browsed page on close. The first debug checkpoint passed 151 targeted tests and Pixel Test request #2378 (two fixture checks of settings, scrolling, Letter Lock, dock placement, play and pause).

- Outer Speed Read buttons now use the authored TOC with readable file fallback when no TOC exists. The debug build passed 162 automated tests. Pixel request #2382 lost its launcher precondition before instrumentation and is excluded. Pending owner testing, repeat the TOC fixture, investigate playback reports and review the attached and detached styling against Doxa controls.

- RSVP requires measured pagination in both modes. Its page buttons skip illustration-only pages. The single book slider seeks physical pages, while long presses seek exact source words. Orange follows the cursor through the existing paint paths. The dock uses ReaderMinimalSlider and no chapter track. Debug build passed 163 targeted tests including immediate reverse after a seek.

- Jump history now pairs each return with its captured thumbnail. A page turn dismisses the active history marker and preserves Back and Forward. Debug passed 183 targeted tests and both Pixel Test fixtures (#2384). In War and Peace, overview showed the page 35 thumbnail on page 454, returned to page 35 and showed no stale marker after turning to page 36 (#2393). Restored page 35. Continuous word tracking and long presses still need real-book device coverage.

- Manual taps, keys and swipes use Read Aloud’s page turn boundaries. RSVP holds advancement until settling, keeps the current word on a canceled turn and retargets a completed turn to the first readable word. Single taps on text replace long presses in both modes. RSVP and ReadAloudSyncController unit suites passed.

- Speed Read now uses only the fixed word band. The bottom player owns Settings, Close and the same size controls as Read Aloud. Removed the top bar and obsolete layout preferences. 184 targeted tests and three Pixel Test fixtures passed (#2395), including tap versus hold in TextWithEmphasis. War and Peace checks (#2397–2399) verified a tap on Pierre, first words on manual turns 42 to 43 and back, all three sizes and a return to paused playback on “was” at 400 WPM. Continuous scrolling was not exercised on device in this pass.

- Continuous drag regression reproduced in War and Peace with Speed Read closed (#2407). Keep the zoom pointer handler attached and reset its transform in place. The LazyColumn zoom fixture passed on Pixel Test #2409 and the full swipe across the Chapter VIII break worked in #2411.

- Continuous Speed Read no longer waits for page counts or projects words to physical pages. Its native proportional slider seeks the flow. Manual scroll selects the first fully visible line, both directions count one viewport of complete lines from the active line and playback aims two thirds down the viewport inside the measured gap. Paginated mode still uses physical pages. 188 targeted tests and three Pixel Test checks passed (#2409). War and Peace #2412 advanced from “to” to “which” and back, #2413 verified word following below the band, and #2414 restored the passage and reader controls.

## Overview slider and library Back checks

- Keep one EPUB track and thumb geometry through marker changes. Clip the animated row above the footer and let unused marker space pass taps through. The combined debug build passed 246 targeted tests. Pixel Test #2418 passed 11 checks, including footer pixels sampled at 32 ms intervals in both directions, marker geometry, tapping through and thumbnail navigation. War and Peace #2420–2424 checked vertical mode, dismissed and reopened overview, jumped 54 to 454 and returned via thumbnail, then restored the vertical passage. The footer test does not sample Android’s top system status bar.

- The unified library drawer consumes Android Back while opening or open. The library Back unit tests passed. Pixel Test #2426–2431 confirmed the original view after closing the menu in Home, Library, Shelves, Listen, Tags, Folders and Catalogs. Back on Home with the menu closed returned to the launcher (#2432).

- Read Aloud shows only the long-press Sync hint on explicit Play with Sync enabled in all three player sizes. A tap preserves the held passage and overview. Headset Play keeps its separate policy. ReadAloudSyncControllerTest covers the hint and state. Earlier visual validation follows. Debug build and 246 focused tests passed. Verified the packaged string with aapt2. Pixel Test #2445 confirmed “Long-press Play to toggle sync.” on the full player in War and Peace. Playback stopped and the passage and launcher were restored (#2446–2447).

- Pixel #2434 reproduced a 21 px horizontal shift on the first exit frame on the previous APK. Keep the visible mapping through dismissal and limit the slide to 12 dp. Debug passed 246 focused tests. Pixel Test #2441 passed 12 checks including the thumb center and height on eight consecutive exit frames at both ends and among clustered bookmarks.

## Compose Content experiment

See the [integration and validation tracker](compose-content.md) for the Agent δ viewport, renderer revision and remaining work.

## Live voice changes

Reader voice changes keep the current speech cursor and play intent. Invalidate queued audio before continuing. Device-to-device switches retain the reported range offset. Cloud or engine changes rebuild the current unit. Listen uses its own preferences and checks the book ID before applying a change. See [Voice and speech](../../guides/voice-and-speech.md).

Keep the word highlight at the resume offset during loading, audio focus waits and utterance start. A paused device voice change only refreshes the engine voice. Preserve the paused cursor until the reader presses Play.

Validated with LiveVoiceTest on Pixel 8 Pro Test using two installed Google US English voices. Run with `-e liveVoice yes` and repeat with `-e pageSync off`. Both runs stayed in the same passage. Google confirmed each selected voice and playback stayed paused for four seconds after the second change.

- Sync on (1857) continued at character 10. Opening the controls holds speech, so the active switch used the service command with controls hidden. The paused switch used the picker. Dismissing the controller kept the reader paused at 22 and Play restarted at 22.
- Sync off (1858) continued at character 153. Both changes used the picker. Pause and explicit resume both reported 174.

With TTS Server Android as the system engine, use `-e liveVoice server`. Pixel Test 1860 (Sync on) and 1861 (off) switched from Read to the system default and back while paused. Both stayed in the same speech unit and waited for Play. The engine reported no advancing word position during these runs, so both restarts began at offset zero. These selections may resolve to the same narrator.

## EPUB bookmark markers

The Android EPUB slider is always enabled with the reader controls. The PDF visibility preference is independent. The slider replaces the separate jump history bar. Paginated chapter and search returns keep their overview marker. Vertical jumps use a return arrow at the saved compatibility page and navigate through the full text locator. History offers the previous position first, then the next position when there is no previous one.

For vertical jumps, check that the requested flow item key is visible before trusting attached layout coordinates. The Pixel reproduced a jump from item 15 toward item 19 when returning to item 0. OSS Debug and 115 targeted JVM tests passed. Pixel Test #2372 verified the vertical chapter round trip on a temporary EPUB, the marker without a thumbnail and removal of the visibility setting. Pixel Test #2368 verified the slow and cached reflow overlay states.

The overview packs pip centers at 5 dp and independent 48 dp bookmark targets above the track. Use three slots below 360 dp smallest width, four from 360 dp and five from 400 dp. One slot belongs to the starting position. A bookmark there shows its ribbon until the reader moves away, then the return thumbnail takes its place. An unmarked starting position has only a pip until the reader moves away. Show a return arrow while the thumbnail is unavailable.

When space is tight, drop lower priority positions before sorting by page. Merge overlapping groups around their current mean center, clamp the group to the track and check its neighbors again. Apply the same rule separately to the pips for the retained positions.

Capture the first page in reading order, including its margins, before zoom and page curl. Fit that page inside 44 by 40 dp. The frame follows the image aspect ratio with 2 dp borders and a 4 dp point. Align the point with the bottom of the 48 dp target in either orientation.

OSS Debug, architecture checks and 29 host tests passed. Pixel Test #1863 passed five slider checks including wide-page padding and frame alignment. LandscapeReturnTest opened a temporary EPUB, jumped to chapter two and returned to the opening page in landscape with `-e landscapeSpread SINGLE` (#1864) and `TWO_PAGE` (#1865). The device logs confirmed one and two pages per spread respectively.

The 14 by 18 dp solid ribbons point toward the track. Seek within 15 dp to snap to a marked position. Drag the thumb 13 dp to begin scrubbing.

OSS Debug, architecture checks and 18 focused host tests passed for the shared origin slot. Pixel Test #1862 passed all four slider tests, including the ribbon and thumbnail exchange with fixed neighbor bounds.

OSS Debug, architecture checks and 15 host tests passed. Pixel Test #1841 passed all ten bookmark, return, zoom and overview checks.

During a scrub the thumb follows the finger. Above 20 dp/s previews update immediately. Slower movement shows the first target, then the newest target each second. Releasing flushes the final target. OSS Debug, architecture checks, 17 host tests and all ten Pixel Test checks passed (#1842).

## Overview return thumbnail

Pixel 8 Pro Test #1829 captured a 49 by 99 px frame and 9 px point at 360 dpi in Play Books. Doxa uses a 44 dp body, 4 dp point, 2 dp frame, fine inner gap and 48 dp tap target. Keep the tip 24 dp above the track and reserve the same height before the first scrub. Nearby bookmarks avoid the entire hit area.

OSS Debug and the architecture check passed. Pixel Test #1834 verified the tapered point, touch size and return destination at both endpoints with nearby bookmarks.

## Rolling page viewport

The pager translates each slot. Apply the compensating translation and turn effect to the reading frame before the zoom clip. The zoom transform, page preview capture, paper, texture and page content all belong inside that frame. Keep the overview layout separate. Both the single page and the paired row must follow this order.

The earlier paper fix kept an opaque child inside the turn. Adding a clip to the moving parent later caused a different failure with a similar appearance. At 1x zoom that clip still moved with the slot, uncovering the pager background between the leaf and the stationary page. A reverse drag at 0.162 exposed 162 of 1008 columns on Pixel Test #1867. The mirrored case exposed 162 and a paired turn exposed 61. Geometry-only tests cannot detect ancestor clipping.

The Android shader projects horizontal positions relative to the measured layer width and scales vertical positions around the layer midpoint. Keep shader coordinates and viewport in matching layer pixels at the sampling boundary. The half-texel offsets address bitmap samples. The pose lookup indexes material columns and animation frames. None of these are physical layout distances. The fallback projects the same profile into the current layer dimensions. PDF already compensates for slot motion outside its clip.

OSS Debug, architecture checks and 39 host tests passed, including 101 poses at widths of 360, 1008, 1344, 2244 and 2992 pixels in both modes. Pixel Test #1869 passed 15 tests covering rolling and classic turns, zoom, tap timing and overview. RollingViewportTest samples the middle row during held drags against a contrasting pager background. Pixel Test #1871 verified a chapter jump and return in a landscape two-page EPUB.

## Ebook illustration zoom

Double tapping the center half toggles between 1x and 2.5x about the touch point. Any pinch magnification resets on double tap. The physical viewport records the down position before transformed children see it. Only ordinary center taps defer controls. Both recognition and overview default to two thirds of the system double-tap timeout, bounded by the system minimum. Pixel Test #1869 verified the delay with 300 ms and 450 ms configurations (200 ms and 300 ms respectively). The zoom animation remains independent. Links and edge taps keep their own handling.

Settings → Reader controls → Gestures → Advanced contains **Double tap to zoom** and **Overview timeout**. These apply to paginated and continuous EPUB reading. With double tap disabled, a center tap opens the controls immediately and pinch zoom stays available. The slider retains its value while disabled. Reset restores the default timing. The range is one third to four thirds of the system timeout in twelfths, or 100–400 ms in 25 ms steps for a 300 ms system timeout.

The active reader caches gesture preferences and listens for changes to the two keys. A change cancels pending tap recognition while preserving the handler used by text blocks. The slider saves on release. The animation, drag and drawing loops do not read preference storage.

OSS Debug and architecture checks passed with 78 focused host tests. Pixel Test #1873 passed 18 device tests covering live preference updates, reset, retained timing, immediate taps with zoom disabled, pinch, page turns and overview. These are functional checks. Frame times have not been compared for this option.

On Pixel 8 Pro Test, Play Books 2026.11.13.0 enlarged the numbered fixture by 2.5x. Request #1832 measured about 300 ms for each zoom animation. Comparing frame starts relative to the end of each input command suggests roughly 300 ms more waiting for a single tap than a double tap. This is an estimate, not exact touch latency. Doxa OSS Debug and architecture checks passed. Test #1835 passed all five zoom tests including single tap timing, both double tap directions and pinch reset.

The active reading spread or vertical viewport owns a temporary 1x to 5x transform. A single finger pans until it passes the edge by two touch slops. Releasing then turns one page or scrolls by the excess distance. A pinch cannot turn a page. Changing spreads, entering overview or starting vertical scrolling drops the transform without changing pagination.

OSS Debug and the architecture check passed. Pixel 8 Pro Test #1794 passed three Compose gesture tests using the overview pager in normal and reverse layouts and a vertical list. They cover pinch, pan, edge navigation and reset. These isolated tests did not open a book.

## Heading font variants

R7 applies small caps to headings and later resets the variant when selecting Cormorant SC. On Pixel 11 the introduction used the embedded face with the earlier OpenType switch still active. In this font that switch maps the default small capitals to lowercase. Preserve an explicit normal variant as an explicit smcp off when merging styles. Generation 48 includes both typography fixes.

The Android host tests cover shorthand and longhand resets. A local check parsed the introduction and all 47 numbered chapters from the R7 EPUB. With a stand-in family it verified the selected family and heading feature settings on fresh blocks, restored semantic blocks and restored pages. The same check before the change recorded smcp on for the introduction and Chapter I.

Pixel 8 Pro Test #1785 passed the R7 rendering check and three library selection tests on OSS Debug. The isolated test loaded the real R7 TTF, stylesheet and chapter files, restored semantic blocks, reloaded measured content with a fresh font map, then drew the excerpt through Compose. The introduction and chapter I and XVII titles showed small capitals. Wrapped links for chapters XVII and XVIII had distinct baselines. This checks the rendering pipeline in isolation. The signed release has not been checked on the Pixel 11 with these fixes. The cache DAO suite passed all eight tests.

## Nested list typography

The Android parser now resolves relative font sizes on nested lists and their items before computing line height. The R7 contents fixture reproduced 1.3912sp leading instead of 22.2592sp at a 16sp base. Processing generation 48 discards previously parsed lists and dependent page caches. The Android host regression test covers both nested em and percentage sizes. The focused styling and font serializer suites and architecture check passed.

## Embedded fonts on cached pages

Page cache version 21 invalidates pages that lost embedded typefaces on reload.
The paginator stores the CSS family name and resolves it through the current
book's font map on reload, including in the background worker. Two books may
use the same name for different fonts. Missing fonts retain the reader fallback.

All five Android host font serializer tests passed, including a small-caps
heading reopened with a different book's font map. A local Robolectric probe
using R7 excerpts and no embedded fonts kept the colophon on one page at
350 × 640, 320 × 550, 420 × 780, 320 × 480 and 640 × 320. This checks
pagination and fallback text. Physical-device typography remains unverified.
The three native layout and eight cache DAO tests, architecture check and
OSS debug build also passed. Both ARM variants contain the Office Oxide bridge.

## Reading during pagination

**Leviathan R7 regression, Pixel 8 Pro Test.** Hold turns until the previous nonempty document is ready and the restored text and visible spread are present. Once readable, keep the origin and drag offset stable as prefix counts change. Yield background pagination through finger contact and settling. Invalidate a turn if its pages disappear.

From 766/799 at original size, raise the font three steps and drag during reflow. With signed Libre 422e10b2, request #3025 stayed on the same passage in all six samples. Repeating after pagination (#3026) turned 1267 to 1268 of 1321. With Fast and compose-content cd50619, #3031 matched the completed-layout control in all six 1008 × 1900 reading crops at (0, 170) during reflow. A reverse drag returned to the original text and settled at 1267/1321. The footer was excluded. These captures test gesture continuity only. They do not measure frame times.

In Debug, request #3048 reopened the same text at 766/799 after a force-stop, turned back to 765 and returned to 766. The test used the existing layout cache. Host tests cover waiting across empty predecessors, a missing facing page and an odd prefix correction. Changes to the gap between facing pages use the same delayed anchor capture as font changes.

1. The shared horizontal page builder exposes an optional callback after closing each page. The callback observes the exact immutable page added to the result, including split blocks and final margins. It does not start a second traversal or change cache formats. The shared host suite, SourceNativeLayoutTest, architecture check and OSS debug build passed. Partition tests compare emitted pages in order across batch sizes and worker counts. No Android surface consumes these pages yet.

2. BookPaginator prioritizes nearby files. OpeningPages holds committed pages outside the final page cache and matches a source block and character range. ReadingSpreads keeps a presentation origin separate from the stored layout. Focused paginator and spread tests, architecture and OSS debug build passed. The tests cover both signs of prefix corrections, RTL, first and last singletons, explicit retargeting and split paragraphs. Surface activation follows separately.

3. Reconfiguration resolves the saved source point against the new layout and waits for the previous file, if any, and the visible spread. A single page can open as soon as its target text range commits. Only the first half of a pair needs a following page. Publish the first two additional pages promptly, then batch updates. The host covers reflow immediately and shows Loading page after 150 ms if still waiting. TOC and drawer jumps retain their navigation guard without triggering the spinner. Horizontal source files can open on a committed prefix. Other layout types use completed file output. The spread origin absorbs changes to earlier counts. Renumber at idle, carrying an odd offset until explicit navigation. Overview remains interactive with the normal slider replaced by progress. The reader hides bookmark ribbons during this interval. Pending background work yields during gestures. No page generation or cache key change.

Architecture, both debug APKs, 1,796 app and 3,223 shared tests passed. Queued Pixel 8 Pro Test #1221 passed all three OverviewTextLayoutTest cases, including the no-jump check. #1216 exercised a 600 to 900 page font resize. #1223 showed the large single-file overview before completion at the same text as page 579/957, then returned to the original source offset 637199. #1227 turned into the next document and back during Auto landscape pagination, retaining pages 3–4 when counts settled. #1228 confirmed that the blank fifth page at that boundary also occurs in the cached canonical pairing, where the same document opens on pages 2–3. These are functional observations, not frame benchmarks.

4. One waiting label at a time. Keep the page information area empty during the initial centered wait. Once the anchor is readable, show “Paginating…” in the footer and use the slider area for progress. The focused open-state and spread tests, debug build and architecture gate passed.

5. The page slider now draws progress on its own canvas. Both states share the chapter button, thumbnail inset and a measured count slot with tabular digits that scales down for long counts. While counting, mute the remaining track, suppress the thumb, markers and input, and expose progress semantics. Show a truncated whole percentage with Paginating… and omit the bar in immersive mode. Architecture, the full app and shared suites (1,798 and 3,223 tests), and subsequent focused progress, spread and slider tests plus debug and optimized builds passed.

Signed Pixel Test 300-file reflow from 600 to 1,200 pages, four font increases around passage 1826, reset gfxinfo before input and poll final counts. Reference 70efdc41 #1235–36 took 16.00/15.29 s with 61/1377 and 91/1220 janky frames and p99 21/21 ms. Readable 886393f9 #1238–39 took 13.18/13.87 s with 119/612 and 143/626 janky frames and p99 24/26 ms. The reference renders an animated wait while the candidate draws live pages. These are pagination-window samples only. Both landed on 730 and restored 366. #1245–46 backgrounded and force-stopped the app during another resize and verified the same passage on reopening and after font restoration.

Signed 335fe48b on Pixel 8 Pro Test. #1249 showed Paginating… (27%) with the chapter button and two-tone track. At 49% immersive mode had no bar. Full-resolution track bounds were x 135–821 with center y 2006.5 in both states. The central reading crop (x 160–849, y 480–1889) matched exactly after completion. This interactive capture was excluded from timings. #1250 600→1,200 took 14.12 s, 79/601 janky, p99 24 ms. #1252 and #1254 took 3.12 and 2.42 s on repeat layouts and are treated as warm only. Separately, #1253 and #1259 600→900 took 13.03 and 12.59 s, 157/566 and 164/558 janky, p99 29 ms both. #1260 restored War and Peace at 7%, leaving Test active.

Follow-up: trace the cost of updating the live overview as preceding files finish, especially host reads of total pages and page offsets. The page-count updates and spread corrections invalidate UI during active layout. The timing evidence does not isolate their CPU cost. Do not claim a scrolling performance improvement. Repeat on uncached matched layouts before drawing a conclusion about the final track. Still outstanding on signed builds are in-flight margin and spacing changes, rotation, search, TOC and bookmark jumps, deliberately slowed hardware, and continuous frame-by-frame verification.

6. Active reflow. Repeated 335fe48b on SpeedA/B, two fresh copies of the 300-spine-item fixture. #1270/1272 landed at River 182, 547/900, in 13.23 and 16.66 s. Android reported 170/563 and 181/580 janky frames, p99 27/29 ms. The earlier slow samples flagged main thread work and showed repeated animation and drawing costs. A separate observer copied layout generation, loading and total into three more Compose states although the renderer was already observing the same paginator. Read the source state in one composition, retain page-scoped data and drop unused release diagnostic effects. Checkpoint whole-book page counts on first, every 16 subsequent files, last and dispose. Serialize these durable writes, keeping individual pages and live count corrections immediate. 64 focused unit tests, architecture, both app builds and device tests APK passed. Queued Pixel Test #1275 passed three layout tests and the corrected progress instrumentation test, which now checks hiding the bar and keeping the percentage. Signed measurement follows.

Next, verify remaining signed reflow cases, distinguish spine file names in the paginator from TOC chapters without changing serialized fields, then finish the drag proxy, Auto order and settings entry in the reader shade.

7. #1277–78 repeated the same workload on 50c84bd2 in 13.51/14.04 s, 146/557 and 182/575 janky frames, p99 27/27 ms. The count write reduction was insufficient. Retain stable CSS block modifiers, and for plain overview text with no selection, annotations, ruby, diagnostic bounds or color overlay, use the same shaping input without registering interactive text callbacks. Detach stale coordinates across preview changes. The revised test swaps content in an unchanged slot and toggles preview twice. #1285 exposed a detached coordinate on the second exit, fixed and rechecked in #1295 (all four tests passed). Debug, release, focused tests and architecture passed. #1279 retained River 182 over a line-height change, #1284 over a warm horizontal margin change, and #1288 landed at River 6 from the TOC at 41% and remained there. Discarded the attempt that opened the font picker.

8. Physical naming checkpoint. Pagination requests, worker and cache locals use spineIndex. ensureSpineItemPaginated, paginateSpineItem, findStableSpineStartPage and the spine block helpers describe the physical file, including their uses by speech and navigation. Keep existing chapterIndex names on serialized locators, DAO arguments, shared types and public contracts. The threading guard now checks the actual internal declaration. Architecture, both debug APKs and 99 targeted app tests passed. No data or cache changes. #1296 confirmed bookmark navigation at 38% onto River 6 through settlement. Search reached the correct words but retained an obsolete provisional page label after the interrupted run. Repeat after guarding the label.

9. Signed e008d736 on two fresh copies of the same 300-file fixture. #1305–06 took 12.08/13.28 s, 33/570 and 64/576 janky frames, p99 23/23 ms at 900 pages. #1307–08 at 1,200 pages took 12.46/12.29 s, 51/599 and 45/588, p99 23/21 ms. The four-increment workload starts one page earlier than the historical reference due to the wider count slot. Each pair landed at the same source and finished with an empty queue. These small samples support a reduction in UI cost, not a guarantee that every run matches the hidden-page reference.

Do not resolve or display provisional hit page numbers in search. Keep source navigation live and resolve the label after counts settle, resetting it across changes to the paginator or selected hit. Architecture, debug APKs, 122 targeted tests and #1309 (four device tests) passed. Signed verification follows.

10. The shade gear opens the same application Settings route as the library. Show Auto first where supported, keeping enum storage and two-choice surfaces unchanged. Architecture, debug and instrumentation builds, focused app and shared host tests passed. On signed e008d736 #1310 and #1311 retained River 182 through margin and font changes. The 427 and 315 encoded frames stayed within six mean grayscale levels of the final reading crop from frame 37 and 35 respectively. #1312 rotated at 36% in single-page mode, advanced while paginating and returned to the same passage. Restored rotation and font. These captures are functional checks only.

11. The floating editor preview springs between its shade dimensions and the bar icon size, following the existing placement candidate. Keep the gesture and drop geometry stationary. Queued Pixel #1313 passed 14 instrumentation tests including an intermediate frame, both bars, expansion and cancellation. Architecture, 1,800 app tests, 3,224 shared host tests, debug and optimized assemblies passed. The final central reading crops of the six 900-page comparisons match pixel for pixel in the reduced captures.

12. Signed e42e87c3 #1315 showed passage 1826 and Paginating… at 40%, then page 731 in both search and the 1,200-page slider. #1318 opened app Settings and returned to the book. #1319 confirmed Auto first. #1320 exposed a repeated left page on the right at 36% during Auto landscape reflow. A one-page prefix change lets a numeric page key cross slots. Bind remembered content to the spread origin too and reject a fetch after that mapping changes. No persistent cache change. #1321 passed 15 instrumentation tests including both directions of one-page corrections. Full 5,024 unit tests, architecture, debug and optimized builds passed.

13. Signed 750f22b7 installed and hash-verified in Pixel 8 Pro Test (#1322). #1323 and #1324 rotated during reflow at two different font sizes with Auto. River 182 started on the right and then on the left in separate runs. For each half of the 1122 × 504 recording compare the top 450 rows excluding the gutter and outer edges against the last frame. Across 309 and 359 encoded frames, worst mean absolute grayscale differences were 4.16 and 4.26 out of 255. No duplicated half observed. The captures sample the screen and do not test every display refresh. After advancing and returning, portrait restores the leading page of the spread, which can belong to the previous file. #1325–26 restored Single, font, rotation, War and Peace at 7.9% and the Test launcher. No artificial CPU throttling. Timing comparisons above use the earlier optimization revision, separate from these functional recordings.

## Explicit Sync starts on silent pages

In paginated Sync, explicit Play probes forward across confirmed silent spreads and animates directly to the first readable spread. Manual browsing onto an illustration still waits for the next manual turn. Natural playback keeps its one-second dwell. A newer request supersedes a pending jump. Preparation is shared for one layout, cancellable on layout disposal, and shows a dismissible status while the service is starting. Cancelling the request prevents playback but allows the layout to finish preparing for reuse.

Pixel 8 Pro Test, debug, local speech on a private 265-file EPUB. Queue #1071 restarted on the cover, jumped without a turn and highlighted the first heading. #1073-1074 repeated on fresh import with a distinct ZIP comment. Both started at chunk zero. Discard #1070 because duplicate detection restored page two. The engine started roughly 20 seconds after the restarted request and 73 seconds on fresh import. These are diagnostic observations, not matched benchmarks. Architecture, both debug builds, 1,774 app and 3,223 shared tests passed. The cache deletion regression test requires revalidation after suspended layout work.

### Progressive local speech startup

Build the first queue from the requested document using its live pagination, source projection, inherited and inline TOC markers, normal grouping and replacements. A partial queue has no book progress percentage. Continue preparing the verified stream in the layout scope. At an utterance boundary remap by source range, release the temporary queue and restore normal lookahead when there are no dynamic masks. Reflow supersedes a pending handoff. A failed binding uses full preparation. Cloud keeps the original full queue because prefetched audio has index-based identities.

Pixel 8 Pro Test, local engine, same Arc 4 cover. Fresh import #1083 started at chunk zero in 3.667 s with 170 units. Reopen #1085 started in 2.898 s. The trace advanced from 0 through 16 in sequence and paused at 16/38006 after the handoff. Times measure input command to engine start in debug, one observation each. The restart included the scoped TOC lookup. Tests cover reflow, stale and failed work, earlier chapter titles, continuation offsets, normal grouping and forward/reverse joins. Architecture, both debug builds, 590 focused app and 3,223 shared host tests passed.

### Early speech across short documents

While the full queue is pending, a forward or reverse edge request races the background result against a binding of the adjacent document. Cross only confirmed silent files. Reader disposal closes the request channel. An unavailable binding falls back to the verified complete stream. Startup still requires one document's page bindings, so an exceptionally large single-file book may take longer. No live cloud test.

Pixel 8 Pro Test #1089 used a 176-file synthetic EPUB opening with two single sentences, two images and two more sentences. The engine started in 2.042 s from a single ready unit but the buffering cursor could bypass Sync dwell. Treat loading book speech as advancing for automatic illustration handling. #1095 repeated on fresh import after the fix. Engine start 2.322 s. The service paused at 21:44:55.109 and requested the following sentence at 21:44:57.181. Captures confirmed both illustration pages and the following text. The local queue joined the full 6,124 units at index 3. Arc 4 reopen #1091 took 3.211 s before the dwell adjustment. Full suite before that adjustment passed 1,781 app and 3,223 shared tests. The final build passed architecture, both debug APKs, 593 focused tests and 3,223 shared tests. Unit coverage includes reverse requests during preparation, missing bindings and the race with the complete queue.

## Native host extraction after the book-wide stream

```mermaid
flowchart TD
    A["Native modes, search and book-wide stream"] --> B["Package reorganization and warm reopen"]
    B --> C["Heurisplit integrated on Doxa"]
    C --> D["TOC rows and landing points"]
    D --> E["Bookmarks and highlights"]
    E --> F["Vertical restore at short document endings"]
    F --> G["Image and chapter navigation"]
    G --> L["Reader lifecycle"]
    L --> P["Position capture"]
    P --> T["Tab changes"]
    T --> R["Read Aloud notification prompt"]
    R --> X["Annotation export"]
    X --> Y["Book and global themes"]
    Y --> V["Display preferences"]
    V --> Q["One highlight palette editor"]
    Q --> U["Font selection and reset"]
    U --> W["Format persistence"]
    W --> H["Top progress label"]
    H --> I["Signed validation in both modes and settled performance"]
    I --> J["Document boundaries and close the refactor"]
    J --> K["AOSP study and exclusive placement across both bars"]
    K --> M["Quick settings shade and editor"]
    M --> N["Optimization pass on the signed reader"]
    N --> O["Unify the settings menu and entry points"]
    classDef done fill:#d9f4ea,stroke:#14876b,color:#083e32
    classDef next fill:#ffebcc,stroke:#c46b0c,color:#6b3806,stroke-width:3px
    class A,B,C,D,E,F,G,L,P,T,R,X,Y,V,Q,U,W,H,I,J,K,M,N done
    class O next
```

1. **TOC destinations.** EpubTocJump owns row fallback, source markers and native landing lookup. Only missing documents allow parent or adjacent rows. Exact offsets win, vertical can use inline anchors and paginated can land on a page start. The screen owns the current paginator check, scroll, overlay lifetime, spread mapping and jump history. A suspended lookup cannot apply to a replacement paginator or a changed mode. Screen budget reduced from 5,567 to 5,508 lines.
2. **Saved destinations.** EpubSavedJump replaces the four duplicated bookmark and highlight lookup paths. The screen keeps drawer closing, history and scrolling. Preserve the legacy bookmark locator, vertical locator without a known page, paginated document-start fallback and each mode's chrome behavior.
3. **Mode handoff.** The active section follows the exact entry until the viewport moves. At a short ending, delay accepting the initial scroll while a visible preceding placeholder loads. A successful load changes the flow and reruns placement. A failed one leaves the fallback usable. When loading a document above a stationary viewport later, retain the first block and scroll offset across the insertion. Only adjust a matching live key. A placeholder becomes one empty item or N blocks and the document gap stays in place. Avoid interrupting an active scroll.
4. **Drawer navigation.** DrawerContents keeps original file indices alongside synthesized rows. Hidden files and repeated paths no longer redirect a tap or select a different row. Publisher rows retain their original order and fragment priority. Image resolution uses path, element and ordinal. A missing image falls back to page scrolling vertically and document start in the pager. The screen retains the same-document guard, TTS relocation cancellation, history writes, scroll execution and overview return.
5. **Lifecycle.** ReaderPositionEffects uses current book callbacks even on disposal. ReaderPositionObserver flushes on pause before starting any attached speech save, retries on stop, cancels obsolete work on resume or detach and locates only followed speech. A lifecycle owner change detaches the observer without running the separate book cleanup. The independent Sync binding stays in place.
6. **Position capture.** EpubPositionCapture resolves the first page of a spread, final-spread progress and the vertical viewport. A missing percentage means exact text lookup on exit and no guessed autosave. Reflow bypasses transient pager reads. The host still emits on the UI thread through the producing layout, with EpubPositionWrites retaining a CFI only in its own source. No persisted format changes.
7. **Tab changes.** Drawer, strip and picker use switchReaderTab. Dismiss the picker, capture annotations, drain writes and capture the viewport before switching. An unrestored pager flushes the in-memory position. Cancellation prevents the switch. MainViewModel drains queued writes and mirrors the outgoing progress into recent_files once at tab departure. A fresh database read on reopen otherwise gets the previous library position even after the queue has finished. EpubNewTabSheet owns filtering, ordering and display of unopened text books.
8. **Read Aloud notification prompt.** EpubSpeechPermission owns the launcher and explanation. PendingSpeechPermission keeps the explanation with the book request, so dismissal or disposal clears both. A running reader session or an existing grant bypasses the prompt. Either Android result and Not now resume the queued start only once the lifecycle is resumed. Keep the service generation check and Sync detach handling.
9. **Annotation export.** EpubAnnotationExport keeps the four Android document launchers registered after the format dialog closes. Both entry points use the same selection, annotation drain, snapshot and completion. PendingAnnotationExport drops cancelled or unavailable picker requests and prevents duplicate writes.
10. **Book and global themes.** EpubTheme owns theme and texture preferences for a book, the custom list and the panel. Load each local field independently. Seed missing fields on first switch and keep prior choices when returning to global settings. The host still applies e-ink, system and marketing overrides.
11. **Display preferences.** EpubDisplaySheets renders visual options, orientation and perception lines. EpubReaderReadingPrefsState now owns the updates alongside the existing loads. Sheet visibility is transient and perception lines remain a draw-only preference.
12. **Highlight palette.** EpubHighlightPalette holds the book session's copy of the global ARGB list. Drawer, notes and both native selection menus open one dialog. The renderers read colors and request editing. A changed palette writes one complete snapshot. Dismissal, invalid lengths and unchanged colors do not write. Individual annotation color changes remain separate.
13. **Font selection and reset.** EpubFormatPanel and EpubFontPicker keep the typography controls together. EpubReaderFormatState owns the font family and optional path as a pair and resets all twelve fields. Retain the file importer, preview, two-page controls and paginated-only justification warning.
14. **Format persistence.** EpubReaderFormatState owns one book and preference scope. Observe complete FormatSettings snapshots away from the host. Flush before switching or leaving the book. Local settings inherit missing global fields, then keep their own snapshot. Stored keys, custom font paths and renderer properties are unchanged.
15. **Top progress label.** The same toolbar and tab visibility now control the label padding and actual controls. Include SharedReaderTabStripHeight only with visible tabs. Search hides tabs. The two modes reserve the same page space as before.
16. **Host extraction complete.** The screen budget fell from 5,567 to 4,834 lines in this round. Keep live composition, Android lifecycle wiring, the active pager or vertical viewport, overlay visibility and execution of scroll and history changes together. Recheck the current book, renderer and paginator after suspended lookups. A destination resolved against a discarded layout cannot authorize a jump.
17. **Quick settings.** The [Pixel study](../design/quick-settings/Pixel-editor-study.md) and owner review settled exclusive placement. Track the live shade, editor and remaining acceptance checks in the [implementation record](../design/quick-settings/README.md#implementation-record).
18. **Signed optimization pass complete.** Compare a344d120 with b5fc065a in [benchmarks.md](benchmarks.md). On the 300-file fixture, median PSS near the final count dropped by about 50 MiB. Early peaks remained variable. Median cold time rose by 0.35 seconds. Reopen remained near one second. The single-file sample was slower, with a lower memory peak. Recheck both at release qualification. The updated worker avoids a second decode and skips MathJax startup for ordinary text. Keep the original degree of file parallelism.

    - Rejected experiment 9b54d308. Saving the aggregate at powers of two and completion reduced the 300-file case to ten aggregate writes and cleanup pairs. Architecture, 712 EPUB and pagination tests, 3,223 shared Android host tests and debug assembly passed. Rejected after signed comparison. Two fresh 300-file imports on a344d120 versus 9b54d308, reversing order on the second pair (#1123, #1132, #1139, #1140), sampled peak PSS of 322/270 versus 411/318 MiB, with no consistent cold latency win. Retain per-file aggregate writes. The early peak is noisy, and these samples cannot isolate a cause. Both revisions reopened in about one second.

    - Index worker anchors directly from the semantic blocks already used for encoding. Keep per-file order, duplicate IDs and publication in the same generation-checked batch. The new test compares paragraph and inline IDs with the previous protobuf round trip using the production serializer module. Debug APKs, architecture and cache tests pass. The first run used an unregistered test serializer and failed before the comparison. No measured speedup claimed.
    - Reference measurements in [benchmarks.md](benchmarks.md). Discarded #1119–1120 during picker setup and a full tab list. Valid reference requests #1113, #1116, #1123–1126, #1130 and #1140. The rejected experiment also produced 13/593 ordinary turn janks, 11/5,018 overview and 4/1,057 vertical (#1141, #1142, #1136). Rechecked the original page crop after overview.
    - Demand-driven background math. BookProcessingWorker used to start a MathJax WebView and wait for readiness even for entirely cached books and fresh prose. Check actual math elements and non-empty legacy TeX before requesting readiness. Share a single initialization result across concurrent files. A failed setup fails the worker. Keep the existing renderer disposal and Markdown import path. WorkerMathStartupTest exercises the prose fast path, concurrent demand and failure. Architecture, debug APKs, 18 targeted host tests and 3,223 shared tests passed. Pixel Test #1165 verified actual MathML and legacy TeX SVG output after prose.
    - Final signed validation b5fc065a. Architecture, 721 reader, EPUB and worker tests, 3,223 shared tests, both debug APKs and optimized assembly passed. Verified official signing certificate, package, 16 KiB alignment, both ARM libraries and installed hash. Queue #1167–1170 covered cold and warm preparation, #1171 local TTS, #1172 vertical, #1174 normal turns and #1175 overview. Matched the original War and Peace reading crop after the final run. #1162–1163 supplied the extra reference and intermediate cold pair. Keep the intermediate a1208482 measurements separate from the final report.
    - Rendering follow-ups before the editor. During paginated restoration, display the existing localized loading message with progress while the pager is hidden. As soon as the anchor resolves, allow reading and show linear progress instead of an estimated slider until the initial queue drains. The slider guard also covers new paginated opens. Later cache loads leave seeking available. Vertical mode and position persistence are unchanged. EpubPaginatedOpenStateTest checks restoring, counting and ready states. Pixel Test #1148–1153 verified a font-size change and return, portrait to landscape and back, with separate settled layout sessions, the original profile settings and identical reading pixels on returning to page 94/271. This verifies restoration, not the duration of the transient indicator. Two-page Classic Curl now reuses the next spread's display list. Clip its leading page to the reflected sheet and align its outer edge to the dragged corner. The same fold runs in reverse on backward turns. Dispose layers with pager slots and skip capture for single pages, overview and Rolling Curl. Debug builds, architecture, 26 focused host tests and 3,223 shared tests passed. Pixel Test #1143 passed three mid-turn pixel checks for forward, backward and RTL using contrasting page faces.

    - **Measured pagination progress.** Show Preparing stream without a bar until layout begins. Paginating credits finalized files once, using counts of logical sentences from an optional summary keyed by book, text inputs and spine. Older or missing summaries fall back to extraction lengths. Give silent files at least one unit. Within a file, use the fraction of source blocks drained at horizontal batch boundaries. This approximates stream coverage, not wall time. A final batch needs a committed count. A pending landing after counts finish displays Loading page. Reuse progress in the slider area without delaying the first readable page. No persisted reading coordinates changed.
    - Architecture, debug APKs, 37 focused and 3,223 shared tests passed, including unchanged page output across batch sizes. No new localization issues. Pixel Test #1187 passed nine checks including preparation, determinate 75% progress and final landing.

19. **Quick settings editor follow-up complete.** See the [editor record](../design/quick-settings/README.md#implementation-record) for resize arrows, spring resizing, bar drag, wide tile values, optional compact labels and validation. Animated insertion previews, nearest-slot drop targeting and overhanging resize handles passed Pixel Test before unified settings.
    - **Auto page spread.** Android paginated ebooks and PDFs default to Auto for unset or invalid preferences. Keep explicit Single and Two pages. Use two pages for windows wider than tall and one otherwise. Resolve before computing pager, slider and render geometry. During reconfiguration wait for finalized counts before the target source, preserving the pinned character across parity changes. Stop waiting if the initial queue drains with a failed file.
    - Pixel Test #1189 confirmed an explicit Single selection in landscape. #1191 exposed drift during Auto reflow. After the fix #1194 and #1196 verified Accel World 28 at 34.7% through portrait, landscape and portrait at two font sizes with identical portrait reading crops. Nine instrumentation checks, 56 focused tests, 3,223 shared tests, both debug APKs and architecture passed. Physical rotation covered EPUB only.

20. **Next, unified settings.** Review the [settings inventory, hierarchy and single-column actions](../design/settings-unification.md) before implementation. Under the existing app Settings root, propose Formatting options → Character, Paragraph and Reading themes. The proposal uses those sections as tabs behind one Aa button with last-tab memory and local editing by default. Keep a single home for each setting and allow multiple entry points. At unification, reset existing shade configurations once to the newly agreed default tools. Before implementing the reset, review the tap or toggle action of every control in single-column mode. For shortcuts that only open settings, decide whether each belongs in the shade and whether its appearance should be neutral or reflect an active setting. Keep catalogue and placement independent. Smoke-test interaction smoothness after integration.

**Settings checkpoint 1 complete.** Combined Aa drawer, placement-aware handles, Gestures, Visual options, global navigation slider, Read Aloud hold and large controller gear. See the settings inventory for retired actions and destinations. Architecture and debug assembly passed with 83 focused unit tests and 17 queued Pixel Test instrumentation checks (#1329), including all three drawer edges. Main-menu grouping and catalogue reset remain deferred.

**Settings checkpoint 2.** One Replacements tool, local editing on entry, optional local rules after library rules, shared global confirmation and one text layout update on exit. Corrected orientation state so only locked axes show as active. Architecture, debug assembly and 90 app plus 40 shared focused tests passed. Pixel 11 debug package verified by digest through queue #1331. Pixel 8 instrumentation pending. Shelf scope remains deferred.

**Settings checkpoint 3.** Visual options now starts with orientation and spread. Page turn style uses Rolling Curl, Off, Classic Curl. Navigation slider uses On then Off. The reading information strip is called Status bar. Long-press destinations receive one temporary highlight after expansion. Architecture, debug assembly and 90 app plus 40 shared focused tests passed. The multi-rule test needed to scroll the Save action into view before tapping. Repeat #1338 passed.

**Classic Curl comparison and seam correction.** The owner confirmed the corner tilt in two-page Classic Curl. Episteme upstream `a52badd6` uses the same fold geometry, touch height, 35% corner influence and spine sweep as Doxa. Rolling Curl is a separate Doxa path. Only the front spread now draws the fixed crease, below the leaf. It fades to zero at half sweep and stays hidden as the leaf crosses the gutter. Architecture, debug assembly, 91 app and 71 shared focused tests passed. Pixel Test #1338 passed all 24 checks including midpoint pixels and reverse-side print in forward, backward and RTL turns. This also completes the multi-rule scroll retry and Visual options layout checks.

**Backlog for animation polish.** Study Apple Books and older iBooks page turns from recordings. Start by screening the [iPadOS demonstration](https://www.youtube.com/watch?v=F2jUvw_OprI) and [curl example](https://www.youtube.com/watch?v=FvUFFGvsui4) for usable footage. Prioritize a controlled iPad landscape recording with a two-page spread, corner and center drags, a pause at mid-turn, reversals and canceled turns. Compare hinge, tilt, reverse print, shadow, timing and seam occlusion frame by frame. Document observations separately from implementation. The candidate clips have not yet been verified for two-page coverage.

**Settings checkpoint 4.** Put Visual options first and wide by default, preserving saved layouts. Aa keeps the paginated overview and its slider visible. On the Pixel 8 Test profile in landscape the old drawer switched to immersive (#1337). With the correction (#1340), the exposed strip including the slider was pixel-identical during the drawer and the full overview crop matched after dismissal. The final debug build passed architecture, 103 app and 71 shared focused tests including both bar capacities, and all 24 Pixel checks (#1341). The Pixel 11 received the earlier replacements and orientation build only.

**Settings checkpoint 5.** Android Settings and the shade pencil share the EPUB control editor and persisted layout. Changes propagate to an open reader. Architecture, debug APKs, 104 app and 71 shared focused tests, 24 Pixel Test checks passed. Queued gear to editor and Back restored Chapter 4 pages 4-5 at 35.7%, with the custom layout intact.

**Settings checkpoint 6.** Formatting options opens Character, Paragraph and Reading themes using the same panels as Aa. Library edits are global. Reader settings use the active book and saved scope. Architecture and debug builds passed with 105 app, 128 shared and 25 queued Pixel tests, including all three pages in both scopes.

**Settings checkpoint 7.** Reader controls groups pages, controls and words. Custom fonts moved to Formatting options. Direct links use the same dialogs as the reader, preserve the drawer tab and open global rules from the library. PDF direction round-trips independently. Architecture and debug APKs, 105 focused app tests plus the two Android settings classes by exact name, 129 shared tests and 26 Pixel Test checks passed. All three formatting pages opened from the gear and Back restored the same spread.

**Settings checkpoint 8.** [Android settings guide](../../guides/settings-guide.md) documents the menu and suggested layout. Only fresh text layouts start with labels and the suggested placements. Restore in the editor previews the change. Keep Screen On shares a Settings panel with brightness. Architecture, debug APKs, 129 app and 129 shared focused tests, 28 Pixel Test checks passed. Discarded interrupted library run 1356. The repeat showed Global Format and reopened the same spread. Queued editor preview and Undo restored the custom layout and the reader returned to pages 4-5 at 35.7%. Review the defaults before any forced reset.

**Settings checkpoint 9.** Settings rows and search results share destination-specific icons. Labeled rows retain a single accessible target and Paragraph mirrors in RTL layouts. Architecture and debug APKs, 129 app and 130 shared focused tests and 37 Pixel tests passed including nine settings semantics checks. The preceding signed 48c88ce3 build opened War and Peace in production on the Pixel.

**Settings checkpoint 10.** Quick controls distinguish portrait and landscape locks, stopped and active speech, and active keep-awake and guide states without relying solely on color. Bar orientation reports a switch with a separate hold action. Architecture and debug builds, 129 app, 130 shared and 38 queued Pixel tests passed. Request 1369 opened the shade, previewed the layout, undid it and returned to the original spread.

**Settings checkpoint 11.** Release-only label fix. While testing signed 907d6010 on the Pixel, the editor link fell back to Reader toolbar. Preserve settings_hub_* resources resolved by name. Release lint, architecture, 10 app and 59 shared settings tests passed. The optimized APK now includes all 270 Settings strings and the expected Customize reader controls title.

**Settings checkpoint 12.** The default shade groups Rotation and Spread, Reading mode, Bookmark and Keep awake under Brightness. Vertical replaces Spread with access to Auto-scroll. Hold Rotation or Spread for the matching Page layout & display field. The title opens File information. Keep saved placements and filter only the live layout. Architecture, 101 app and 70 shared tests, debug APKs and 24 Pixel checks passed (#1379).

**Settings checkpoint 13.** Wide Brightness previews directly in the shade window and saves on release. The start follows System. The icon opens full controls. Compact tiles show labels and values in the button. Architecture, both debug APKs, 102 app and 70 shared tests passed. Pixel #1383 passed 25 tests, including full-track and partial drags, accessibility progress and System. #1384 opened both default layouts and restored the original customized spread. In landscape the last row needed scrolling.

**Settings checkpoint 14.** Keep compact names in the editor and drag preview regardless of the pending shade label preference. Done applies the choice, Cancel discards it. Architecture, 102 app tests, 70 shared tests and debug builds passed. Pixel #1385 passed 25 tests, including saved-off editor labels, invariant switch geometry and the final shade.

**Settings checkpoint 15.** Compact labels move beside their icons when space permits. Only the brightness track requests Android gesture exclusion. System shows a track and handle. Architecture, both debug APKs, 102 app and 70 shared host tests passed. Pixel #1389 passed 26 checks including the exact exclusion rectangle. #1390 verified the default shade in portrait and landscape, a right-edge swipe to 62%, restored preferences and a matching two-page reading crop.

**Settings checkpoint 16.** BookStyles models 13 independent fields, sparse global overrides and reversible local copies. Resolve direct shelf members once by stable ID. Skip the source, children, unsupported formats and duplicates. One preferences edit, no background pagination. Tested override removal, custom fonts, skips, conflicts and restoring missing fields. Architecture, debug APKs, 144 app and 70 shared tests passed. UI follows.

**Settings checkpoint 17.** Styles separates editing scope from rendering in both native modes. A Global override affects only the fields changed or pinned. Local edits are preserved under visible override markers, with a debounced notice. Clear individual fields or the current tab. Architecture, both debug APKs, 145 app and 70 shared checks plus 27 queued Pixel checks passed (#1391).

**Settings checkpoint 18.** Aa copies a style to another book or a shelf. The shelf menu also offers a source picker. Preview direct members, skip existing local changes by default on shelves and undo the batch from the receipt. Copies exclude Global overrides and never follow later edits. Architecture, debug APKs, 145 app, 70 shared and 28 Pixel checks passed (#1392), including Apply and Undo for all three routes.

**Settings checkpoint 19.** Put overrides inside scrollable controls, clarify the scope labels and verify that edits to the source or one recipient cannot propagate to another. The landscape reading crop matched after closing Styles (#1395). Architecture, 146 app and 70 shared tests, debug APKs and 28 Pixel checks passed (#1396).

**Settings checkpoint 20.** Local edits to a shared custom theme create a separate swatch. Delete is only available outside the local editor. Library theme management still edits shared definitions. Updated the copy and Global overrides guide. Architecture, 146 app tests, 71 shared tests including a custom theme ID collision, both debug APKs and 28 Pixel checks passed (#1397).

### Reader ownership at closeout

| Change | Start here | Host integration |
| --- | --- | --- |
| Resolve a destination | EpubTocJump, EpubSavedJump and DrawerContents | Apply to the active viewport and maintain history |
| Save or leave a book | ReaderPositionEffects, ReaderPositionObserver, EpubPositionCapture and EpubPositionWrites | Supply the latest viewport and callbacks. Drain writes before switching tabs |
| Change appearance | EpubFormatPanel, EpubFontPicker, EpubReaderFormatState, EpubTheme and EpubDisplaySheets | Apply effective settings to both modes. Keep temporary UI visibility separate from saved settings |
| Launch an Android action | EpubSpeechPermission and EpubAnnotationExport | Supply the book request and lifecycle. Keep launchers alive across dialog changes |

For upstream renderer fixes, start at the corresponding file under `app/src/main/kotlin`. Changes to the former `com/aryan/reader/epubreader/EpubReaderScreen.kt` now span [EpubReaderScreen](../../../app/src/main/kotlin/epubreader/EpubReaderScreen.kt), the owners above, EpubSearchSession, ReadAloudSyncController and [EpubReaderRenderSurfaces](../../../app/src/main/kotlin/epubreader/EpubReaderRenderSurfaces.kt). Keep EpubRenderState and the separate render callback for optimized Android builds. Map the former `paginatedreader` files directly to [BookPaginator](../../../app/src/main/kotlin/paginatedreader/BookPaginator.kt) and [PaginatedReader](../../../app/src/main/kotlin/paginatedreader/PaginatedReader.kt). Check source offsets and cache-only previews when porting changes. SharedNativePaginatedReader lives in `modules/shared/src/commonMain/kotlin/shared/ui`. WebView reader fixes have no Android destination.

The host still coordinates several asynchronous operations. Test tab departure with outstanding writes, destination changes during reflow and the last edit before disposal when changing those boundaries. Keep the shade editor separate from settings persistence.

### Validation for this round

Signed production verification. Pixel 8 Pro Test #1023-1031, War and Peace at page 172/2097. Verified the installed reference and replacement by SHA-256. The optimized f1aa02e0 build passed architecture, signing, alignment and both ARM library checks. Preserved Doxa-0.9.5-f1aa02e0.apk, checksum and revision metadata in the workspace releases folder. The new build opened the same text, switched to vertical at 7.7% and returned to the starting page. Restored the original paginated view and matched the reading crop after testing.

Each run reopened a warm cache in a fresh process. Verify final counts, empty queue and stable layout identity. Warm up four batches, reset frame statistics before each of four measured 20-swipe batches and alternate direction. Thermal status stayed at zero. Local evidence under build/sbd in refhost, newhost and rephost respectively.

| Signed build and queue request | Janky frames | Batch p99 (ms) | Mean / final PSS (MiB) | Pages after each batch |
| --- | --- | --- | --- | --- |
| 1d57add8 #1025 | 7/4925 (0.14%) | 12, 12, 14, 15 | 177.0 / 164.6 | 250, 112, 221, 81 |
| f1aa02e0 #1030 | 9/4988 (0.18%) | 13, 12, 13, 13 | 206.0 / 155.9 | 243, 106, 216, 74 |
| f1aa02e0 #1031 | 8/5081 (0.16%) | 13, 14, 14, 14 | 190.5 / 155.7 | 248, 109, 220, 81 |

All twelve batch-end previews contained text. Frame times overlap. Mean PSS rose in both runs, especially in the first batch (158 MiB reference, 263 and 219 MiB current). The first comparison showed most of that difference in the Java heap. Both runs finished below the reference. Keep transient heap usage open for matched allocation profiling before attributing it to this extraction. This comparison covers settled navigation only. It does not measure cold pagination, every intermediate preview or imported font files.

Progress label validation. Architecture (4,834 screen lines), debug and instrumentation builds, 1,760 app tests and 3,223 up-to-date shared tests passed. Pixel Test #1021-1022 showed chapter and progress at 34.7% below the tabs in both modes. Returned to paginated Bottom on page 94/271. Both switches resolved source 12 offset 34,535 and the 336px reading crop matched before restoring production focus.

Format validation. Architecture (4,834 screen lines), both debug APKs, 690 reader tests and 3,223 up-to-date shared tests passed. Three Robolectric cases cover switching before the next observation, reopening, reset isolation and flushing the final edit. Pixel Test #1016-1019 showed Lora only in the local profile of Source continuity pages. Switching back to Global showed Original and returning to Local restored Lora. Restored Original and Global, matched the starting reading crop and returned production to the foreground.

Font validation. Architecture (4,852 screen lines), both debug APKs, 687 reader tests and 3,223 up-to-date shared tests passed. Robolectric checked imported to built-in selection and reset. Pixel Test #1013-1015 inspected the empty Imported tab, changed Original to Lora and back, and matched the opening 336px crop at page 94/271. Reflow returned to source 12 offset 34,535. No font file was added. Restored production focus.

Palette validation. Architecture (4,913 screen lines), both debug builds, 1,754 app tests and 3,223 up-to-date shared tests passed. JVM tests verify one copied snapshot per changed palette, dismissal and invalid edits. Pixel Test #1005-1008 captured the prior paginated editor. #1009-1012 on the final debug APK matched the prior selection, dialog and dismissal at 336px. Vertical Save without edits retained the same selection. Returned to paginated Opening, page 94 in the original book and production focus.

Display validation. Architecture (4,932 screen lines), both debug builds, 682 reader tests and 3,223 up-to-date shared tests passed. Robolectric checked live and reopened settings, sanitized values and transient sheets. Pixel Test #1003-1004 opened all three sheets and changed progress placement to Top and back. Overview remained on 94/271. Top moved the overview down but the label was not visible with tabs open. Check possible toolbar overlap at host closeout. Restored Bottom, original reading crop and production focus.

Theme validation. Architecture (4,996 screen lines), both debug builds, 680 reader tests and 3,223 up-to-date shared tests passed. Robolectric verified first switch, independent books, partially populated preferences and switching back and forth. Pixel Test #998-1002 switched System to Sepia at page 94 of 271 and restored System. The original 336px reading crop matched. Restored production focus.

Export validation. Architecture (5,074 screen lines), both debug builds, 677 reader tests and 3,223 up-to-date shared tests passed. Robolectric covered four formats, duplicate results, cancellation, unavailable picker and empty exports. Pixel Test #990-997 verified the empty drawer, four choices in overflow and the empty JSON banner on Source continuity pages. No external document was written. Restored page 94 and production focus.

Permission validation. Architecture (5,146 screen lines), both debug builds, 673 reader tests and 3,223 up-to-date shared tests passed. Four new JVM tests cover bypass, system completion, deferral and cancellation. Pixel Test #988–989 verified an existing grant, started device speech on Opening, observed the highlight and active session in the controls, stopped playback and restored page 94 and production focus. Rationale and denial paths have JVM coverage only. No permission settings changed.

Tab validation. Architecture (5,199 screen lines), both debug builds, 1,738 app tests and 3,223 up-to-date shared tests passed. Pixel Test #980–985 exposed a stale library row. The picker was empty and dismissible, and switching back to the fixture reopened Opening after saving Middle. Added a Room regression test. On the fixed APK #986–987, the same trip restored offset 2,313 (block 1, character 2,394). Both books matched their 336px reading crops. Restored Opening, page 94 of the original book and production focus.

Position validation. Architecture (5,247 lines), both debug builds, 664 reader tests and 3,223 up-to-date shared tests passed. Pixel Test #976–979 moved off the original page, exited to the library and reopened separately in paginated and vertical mode. Both 336px reading crops matched, including the paginated round trip. Vertical reopen and return to paginated both resolved source 12 offset 32,812. Restored the starting page and production focus.

Lifecycle validation. Replaced two assertions tied to the old observer location with wiring checks and added four lifecycle tests covering suspended saves, detachment, callback freshness, stop and resume. Architecture (5,309 screen lines), both debug APKs, 659 reader tests and 3,223 up-to-date shared tests passed. Pixel Test #967–975 matched the original reading crop at 336px width after Home, process restart and a tab round trip. Attached speech retained the highlight. Detached browsing stayed on Final while device speech was in Opening. Restored Sync, stopped speech, restored both pages and returned production to the foreground.

TOC validation passed architecture, debug and instrumentation builds, 1,712 app tests and 3,223 shared host tests (up to date). Five new tests cover broken paths, missing anchors, two headings on a shared page, mode-specific landing and cancellation. Pixel Test #930 verified the installed debug digest. #931 and #934–935 reached Final with the correct drawer row in both modes. #937–939 restored Opening, paginated mode and the original active book at chapter 3 page 21/22, then restored production focus. Excluded failed setup #925 (incorrect activity namespace).

Saved destinations passed architecture (screen limit 5,424), debug and instrumentation builds, 648 reader tests including four new cases and 3,223 up-to-date shared tests. Pixel Test #942–946 verified the installed digest, bookmarked Opening in Source continuity pages, advanced to Final, jumped back through Bookmarks, checked the return to Final was offered and removed the temporary mark. Highlight conversion and vertical fallback covered on the JVM. No schema changes.

Vertical restore evidence. Pixel Test #933–934 switched from Final to Opening in Source continuity pages. #936 reproduced after plain edge turns. #940–941 showed the right source point followed by placeholder expansion. #947–948 restored the viewport, but the top line still supplied the wrong label. #949–950 verified Final at 100% in both modes after honoring the stationary entry. #951 exposed an additional shift into source 11 when 378 blocks replaced a preceding placeholder while reading source 12. #952–954 restored page 94 of 271 for the repeat. The intermediate build passed 1,718 app tests and 3,223 up-to-date shared tests.

Final vertical build passed architecture, debug and instrumentation builds, 651 focused reader tests and 3,223 up-to-date shared tests. #955 verified the installed debug APK and retained source 12 offset 34,535 across both switches despite the same 378-block prefetch. The 336px-wide reading crop matched the starting page exactly after returning to paginated. #956 repeated the short case and kept Final 1/1 at 100% both ways. No performance claim or active-fling test in this functional pass.

Drawer validation. Architecture, OSS debug and instrumentation builds and 1,723 app tests passed with 3,223 up-to-date shared tests, no failures or skips. The screen fell from 5,567 to 5,350 lines across these navigation checkpoints. The architecture cap follows the measured size. The 655 focused tests include repeated file paths after hidden rows, published fragment priority, image identity and missing targets. Pixel Test #958–964 verified the installed debug digest, Chapter 3 selection, paginated frontispiece and vertical map jumps. Both history returns reached the original passage. After switching back to paginated, the reading area matched the original downsampled capture at page 94/271. Production focus restored. Hidden fallback rows were covered on the JVM only.

## Paragraph playback

1. Group existing projected ranges at playback time without rerunning sentence detection. Paragraph mode bypasses the 250-character grouping target, retains logical sections and uses a 4,000-character ceiling. The default still caps individual requests at 2,000. SourceSpeechTest checks matching text and highlight offsets, page continuations, local and whole-book parity, switching back, and both limits on a 4,500-character paragraph.

2. The Android text reader and library voice settings share a persistent opt-in switch. Only the playback queue depends on grouping. The verified book stays scoped to the layout. The first visible file, adjacent files and full queue use the same choice. On Doxa, 468 reader and speech tests, architecture verification and OSS Debug passed. Both ARM Office bridges were packaged.

3. The chapter-seekbar merge at b05566b9 passed 469 app tests, 46 shared tests, architecture verification and OSS Debug with both ARM bridges. Pixel 8 Pro Test #1440–1445 checked the starting page, installed the matching Debug build, opened voice settings, enabled paragraph mode, reopened the sheet and started playback. The visible paragraph was highlighted together. After stopping, the restored switch and page 94 overview matched the original crops. The 4,000-character boundary was checked in automated tests.

4. The paragraph option now opens under Advanced below the voice list. The disclosure closes on dismissal, independently of the saved preference. The switch defaults off. Doxa passed 468 app tests, architecture verification and OSS Debug. The 4,000-character bound describes Doxa's grouping, not the capacity of an external speech engine.

5. SharedMobileReaderTtsSettings owns the voice settings sheet and its panels. SharedMobileReaderTtsControls owns the local and cloud playback controls. SharedMobileEpubChrome keeps the toolbars and their Read Aloud entry state. Reassembling the moved declarations reproduced the original bodies exactly. All three files meet the regular 1,500-line limit. Removed the old exception. Architecture, OSS Debug with both ARM bridges, 468 app tests and 174 shared tests passed on Doxa.

6. The merged Debug build at 7d851c7e passed architecture verification, 469 app and 178 shared tests. Pixel Test #1446–1449 verified the installed APK, expanded Advanced and reopened the sheet. The collapsed controls and restored page 94 overview matched their starting crops. External TTS Server plugins were not tested.

7. Ignore footnote references starts disabled in the global TTS rules. The example removes digits after a letter and period before whitespace or the end of the spoken chunk. Existing rules keep their order and a saved deletion persists. The OSS debug build, both packaged ARM bridges, 10 replacement engine tests and 2 Android chunk tests passed.

## Integrated sentence boundaries

Doxa fast-forwarded through [c173356b](https://github.com/fpqc/doxa/actions/runs/50361648497) and consumes [Heurisplit 489c144](https://github.com/fpqc/heurisplit/commit/489c1449b4131fd016e8ce7ec335c7fc33708ba8) via a [pinned Kotlin module](../../../modules/heurisplit/README.md). The [upstream parity run](https://github.com/fpqc/heurisplit/actions/runs/50353551357) checks Kotlin against Rust, C, Zig and Odin. Android packages only the Kotlin library.

SourceText uses one platform sentence iterator per partition with the book language. Heurisplit filters starts and restores selected missing breaks. In English it also folds decorative punctuation into adjacent speech within the same block. It never sees layout, text replacements remain upstream and the original UTF-16 source offsets remain authoritative. Generation 47 rejects older logical and page artifacts. Warm reflow restores stored IDs. Short sentences may still share one synthesis request while Previous and Next use the individual logical sentences.

The architecture check, both OSS debug APKs and 1,707 app tests passed. Gradle reused 3,223 passing shared host tests. New regressions verify source offsets across parallel partitions and Next, Previous and utterance assembly after warm reflow through decorative punctuation.

The Pixel 8 Pro Test profile passed all three Doxa Debug instrumentation tests in queue request #924. All 136 marked examples across 18 languages passed through SourceText. On the separate 64-case English challenge, both Heurisplit revisions produced zero extra splits and four misses for all four locale tags. Android ICU alone produced 35 extra splits for en, en-US and en-GB and 25 with en-US-u-ss-standard, with no misses.

Local JVM replay used the same compiled Doxa SourceText and 347,551 private English web-novel paragraphs with each pin. On JDK 24, punctuation-only spans within paragraphs containing letters or digits fell from 6,377 to zero. Source text matched exactly, ranges stayed ordered and only whitespace fell between them. Entirely nonverbal paragraphs were excluded from this count and remain separate blocks. These are structural checks, not an accuracy score. Different platform iterators produce different raw splits.

Earlier baseline (05c39b5, generation 46). Validation passed for the architecture gate, 1,705 app tests, 3,223 shared host tests (up to date), and both OSS debug APKs. The speech regression covers forward and reverse navigation through a legal citation after warm reflow while preserving short-sentence grouping. The Pixel 8 Pro Test profile passed queue request #922 on Doxa Debug. All 68 marked examples across 18 languages passed through SourceText. On the separate 64-case English challenge, standard Android ICU made 25 extra breaks and missed none. The integrated splitter made zero extra breaks and missed four on each English locale tested. The English GUM test on desktop instead had 29 extra splits and 43 misses. These checks exercise text and boundaries. They do not assess voice quality or Android throughput. See [the probe guide](../../../tools/scripts/sentence_probe/README.md).

## Book-wide source stream (completed)

Baseline c17bbbf4. This replaces the standalone chapter-boundary Previous project and precedes host extraction. Keep search, both native presentations, MathJax and authored narration. **Run-specific exception:** The owner accepts breaking changes to saved data for this stream conversion. The usual migration rules remain in force for other work. Steps 1 and 2 still leave runtime behavior and storage unchanged. Later changes may start a new coordinate namespace without translating legacy records. Reject incompatible caches and avoid attaching stale records to unrelated text. Previous and Next move by speakable item in stream order. Explicit chapter commands move by TOC markers. Do not ship the staged per-chapter workaround.

## Book-wide stream · Stage 3

**At stream closeout.** Stage 4 structural retirement and Sync correction complete. See 4h for remaining memory work and 4i for the final verification. The source reorganization and host work are recorded above.

Work on Doxa in small, independently tested commits. Update the tracker and report each completed step in chat. Schedule ordinary bugs at the relevant step and tell the owner where they fit. Interrupt for an explicit urgent request. Resolve regressions introduced by the current change before accepting it.

- 3.1 Replace chapter-based service transport. Keep the playback cursor independent of the viewport.
- 3.2 Connect continuous speech, play-time utterance assembly and reverse skip across files.
- 3.3 Fix [issue #1](https://github.com/fpqc/doxa/issues/1). With Sync off, follow speech even in overview until manual browsing detaches the view. Back to Read Aloud reattaches it without enabling Sync.
- 3.4 Verify Sync retargeting, silent illustrations in both directions and authored media overlays.
- 3.5 Move positions, persistence and progress to source coordinates.
- 3.6 Move search, selection and annotations to the same coordinates.
- 3.7 Finish TOC navigation, logical chapter labels and section boundaries.
- 3.8 Validate the complete flow in both modes with automated tests and queued Pixel Test interactions.
- 3.9 Run the first performance comparison on signed optimized production against the retained reference before deleting old infrastructure. Separate cold import and pagination from warm reopen. Include a large single file and hundreds of tiny files, peak memory and the repeated overview swipes. Confirm final page counts and an empty pagination queue, warm up and reset before measuring jank, p99 and PSS. Discard interrupted samples. Investigate repeatable regressions before Stage 4. Run a short confirmation after removal.

**Source tree brief (completed).** Review the source tree. Inventory active Gradle targets and source-set consumers. Consider flattening redundant directories and moving owned Kotlin packages from com.aryan.reader to io.github.fpqc.doxa in reviewable steps. Keep production and debug application IDs unchanged. Audit manifest components, saved component and worker names, serialization, reflection, JNI, R8, tests and tooling. Preserve licensing, attribution, shared code still in use and practical renderer integration. Verify an in-place upgrade before accepting a rename.

**3.9 ordinary reading sample.** Report isolated page turns, steady vertical scrolling and Read Aloud following separately from the overview stress run. Record refresh rate and frame distribution for each after settlement.

Use the separate OSS debug app for functional checkpoints through 3.8. This schedule supersedes earlier validation dates below.

### 1. Inventory and corrections

**The current Android reader index is neither an OPF spine number nor a TOC ordinal.** `EpubParser.parseUsingSpine` starts with spine order. With TOC processing enabled the parser prefers EPUB 3 nav, falls back to NCX and calls `materializeTocSections`. Two or more distinct fragment references to one file can produce synthetic `.episteme-section-*` files. It finds the enclosing body child, can fold short sections (under 400 characters without media), clones body ranges and rewrites TOC paths. An inline target can be inside a child. Generated paths and block paths are not original publication paths. Both `chapters` and `chaptersForPagination` receive the resulting list. Unsplit files can still span one logical section. A heading count cannot recover either numbering.

**P** means a physical source, stored coordinate or processing boundary. **P legacy** means index in the materialized list above. Do not feed its numeric value to a raw spine lookup. **L** means a reader-facing section. Where a routine mixes these, the two operations have separate rows. Page and chunk ordinals are projections, never section IDs. Reproduce the symbol sweep on the baseline with `git grep -inE 'chapter|spine|locationInSource|occurrenceIndexInLocation|chunkIndex|TocEntry|tableOfContents|sectionPath' c17bbbf4 -- 'app/src/main/java/**/*.kt' 'modules/shared/src/*Main/**/*.kt'`. Include count, start, current/last/next, title and index aliases. Use the following classification by operation across those call sites.

| Domain and code | Class | Meaning and boundary |
| --- | --- | --- |
| EpubParser, MobileEpubPackageModels, EpubBook, EpubChapter, EpubXMLFileParser, SharedEpubPackageLoader | P | OPF itemrefs, archive path, actual HTML, language, CSS and resource resolution. Preserve repeated spine occurrences. Other importers such as FB2, HTML, ODT and MOBI can synthesize inputs without an OPF. |
| materializeTocSections, extraction cache, MobileEpubChapter, SerializableEpubChapter, BookProcessingWorker | P legacy | Ordered reader files, serialized titles, lengths, paths, worker start index and parsed block batches. Use the original order for the new stream. |
| EpubTocEntry / MobileEpubTocEntry, SharedEpubTocNavigation, SharedEpubTocProjection, EpubDrawerModels, EpubReaderDrawer, ChaptersList | L | Label, depth, row order, active section, previous/next section and jump menu. Resolve each href and fragment physically. Several labels may share a location. |
| EpubFragmentLookup, SharedEpubLinkResolution, ReaderHref, footnotes, images, page-list targets and ReaderCfiPaths | P | Resolve relative to the referring file, then local id/name and exact text point. Page labels and non-TOC links are not section starts. |
| EpubReaderMediaOverlay, SharedEpubMediaOverlay, SharedMediaOverlay*, MediaOverlayPlaybackService | P | SMIL references and clips are authored against manifest IDs, paths, fragments and timing. Preserve the file lookup independently of UI section names. |
| BookPaginator, IPaginator, Paginator, PageCountEstimator, PageCountCacheCodec, StablePaginatedNavigation | P legacy | Per-index locks, caches, estimates, measured counts, chapterStartPageIndices, chapterPageCounts, findStableChapterStartPage, chapter/page conversions and invalidation refer to layout partitions. Do not use TOC length for allocation or page math. |
| NativeVerticalChapterPolicy, NativeVerticalFlowCore, NativeVerticalReaderScreen, NativeVerticalLocatorConversions, VerticalPageContent, EpubRendererSwitch | P legacy | Loading windows, visible ranges, list keys, scroll targets and restore need stable source identity through reflow. |
| EpubReaderScreen, EpubReaderHostState, EpubReaderRenderSurfaces, EpubReaderOverlayLayers, EpubOverviewReturn, EpubReaderSliderMapping | P legacy | Current/settled page, spread, preview, thumbnail, slider step, page offset and return anchor. A source can occupy many spreads. No section lookup in motion loops. |
| EpubPageInfoRow, SharedReaderPageInfoBar, EpubReaderControls, EpubReaderScreen footer and drawer | L | Titles, active row and displayed page within section use marker intervals. Whole-book page total remains a layout result. A page can contain two sections. |
| EpubBookProgress, EpubPositionSaveLog, RecentFilesRepository | P legacy | Prefix sums of plainTextCharacterCount, offset bounds, completion and book percentage. These are not native block indices or exact generated-text lengths. |
| Section progress and player context labels in TtsPlaybackManager, TtsService, EpubReaderControls | L | Derive title, section ordinal/count and section-relative progress at the read head. Do not change persisted whole-book progress to a TOC fraction. |
| BookPaginator.getTtsChunksForChapter, paginatedTtsChunks, LocatorConverter.getTtsChunksForChapter, TtsUtils, EpubSpeechStart, EpubTtsChunkMatching | P legacy | Source CFI, offsets, first visible suffix and queue indexing. The semantic converter and paginated splitter are distinct. Preserve source spans when applying replacements. |
| EpubReaderTts, EpubSpeechPages.nextSpeechChapter, ReaderTtsChapterChain, SpeechChapter, TtsController, TtsPlaybackManager | P legacy | Current forward handoff follows files. Completion count, chapter validation, queue indices, transport skip and silent-file scans are implementation details. Replace with bounded neighbours and retain cancellation checks through suspension. |
| ReadAloudSyncController, EpubSpeechBinding, ReaderSpeechRequests, EpubSpeechPages, SpeechReturn, TtsHighlightHandler | P | Passage identity, viewport, page, spread, waiting, manual turns, dwell and follow are source or presentation facts. Waiting itself is page-based. Never treat unavailable text as an illustration. Cover reverse movement over two images. |
| Section commands and end-of-section timer intent | L | No active EPUB end-of-chapter timer found. The minute timer in TtsService belongs to book listening. Treat section-end stopping as new behavior when wiring speech. Preserve distinct audiobook and PDF transports. |
| EpubReaderSearch, EpubSearchWindow, EpubSearchSession, EpubSearchRestore, EpubSearchMark, LibrarySearchDeepLink, SharedGlobalSearchIndex, SharedSearchChunkIndexer | P legacy | In-book locationInSource and occurrenceIndexInLocation identify a hit within a reader file. Android in-book chunkIndex is **zero**, not a speech ID. Index chunks and quotation matching have separate roles. Keep whole-source hit counts across display groups. |
| EpubSearchControls, SharedLibraryContentSearchRow, UnifiedLibraryContentResults, EpubReaderAi | L | Group and label results or summaries by section without changing ordering, quote context or selected occurrence. Raw extracted text and summary cache identity remain physical. |
| LocatorConverter, ReaderNavigationTarget (Android Locator), ReaderLocator, EpubRestore, EpubPositionWrites, EpubQuoteMigration, QuotationOffsets | P legacy | Resolve CFI, block/character and text offsets in their original partition. Retain same-partition CFI checks, tab flush ordering, exact versus fallback rules and both quotation directions. |
| EpubReaderAnnotations, EpubBookmarkPolicies, ChapterHighlightIndexes, EpubHighlightAnchorResolver, HighlightPageScoping, PaginatedReaderSelection, ReaderAnnotationSerializer | P legacy | Key ranges by reader partition plus local anchor. Validate selected text, endpoints and notes. Repeated ids and CFIs are not globally unique. Only presentation titles use L. |
| EpubJumpHistory, EpubHistoryJump, ReaderJumpHistory, ReaderJumpPositionCapture, NativeSearchJump | P legacy | Back/forward destinations, android-locator and android-chapter strings, text quote and library origin. Resolve a TOC marker once, then retain the underlying point. History is not uniformly a serialized generation-37 offset. |
| MainActivity, MainViewModel, RecentFileDao, AppDatabase, GlobalSearchIndexWorker, FolderSyncWorker, LocalFolderSync, SharedLibrarySnapshot, MobileHandoff, TtsNotificationIntent | P legacy | Cross-screen extras, saved file identity, structured positions, annotation payloads, search targets and sync. No in-place reinterpretation. |

**Persistence and API ledger.** ReadingProgressEntity and RecentFileEntity expose lastChapterIndex, lastPositionCfi, locatorBlockIndex and locatorCharOffset alongside progress and timestamps. Bookmark and highlight payloads including notes, IDs, href, quoted text and endpoints, synced library snapshots, reading position writes and notification deep links depend on that numbering. Generation 37 describes the durable quotation parse. It does not version every record. EpubQuoteMigration maps supported live and stored offsets within a reader partition. It cannot map newly joined files. The later run-specific waiver above supersedes the earlier browser-only exception. Public and shared contracts include EpubBook, MobileEpubChapter, MobileEpubTocEntry, ReaderNavigationTarget, ReaderLocator, SearchResult, Bookmark, UserHighlight, IPaginator and the TTS state and handoff fields. Shared browser readers, standalone PDF and audiobook chapter identifiers retain their own semantics.

**Map audit.** Page in PaginatedReaderData contains content blocks, with no sentence or chunk IDs. The current paginated speech call awaits ensureChapterPaginated, retrieves chapter blocks and calls splitTextIntoChunksWithSourceOffsets at request time. The split itself groups short sentences by a length budget. A later explicit page start uses rendered fragments to clip the first chunk. Pagination does not consume a persisted logical map today. Vertical handoff can instead traverse semantic blocks through LocatorConverter. Book replacements affect the parse and speech replacements run on assembled chunks. Do not conflate the two, or project spoken length back onto the displayed text.

Room BookCacheDatabase version 12 uses processing 40 and page cache 16. ProcessedChapterMetadata and ProcessedChapterChunk use book, reader index and styleConfigHash. The DAO reassembles a whole chapter blob. The style hash includes viewport, fonts, margins, language, CSS and book replacements. ConfigurationCache, PageCacheMetadata/Chunk and PageIndexEntry are layout artifacts. AnchorIndexEntry keys book and anchor id, insufficient for repeated file-local ids or inline character offsets. A warm page hit can bypass semantic loading. These caches are regenerable. None is an independent windowed sentence store.

**Order.** Inventory and fixtures, then unused source and TOC types, then an explicit compatibility and cache design gate before map construction. Stream playback includes reverse skip. Only then convert live locators, progress, search, highlights and labels. Remove dead paths and size limits last. Keep the existing physical-device and performance gates. Do not pool interrupted samples or compare a cold import with a warm reopen.

SourceFixtureTest generates eight small EPUBs in memory and exercises the real parser. One spine file with three long sections produced three reader indices. Two files with one marker stayed two reader indices. Nav won over disagreeing NCX. Inline, missing and reversed targets, front matter and no TOC are fixtures for the overlay. Architecture, instrumentation compilation, 681 selected Android app tests and 3,220 shared host tests passed. The signed optimized APK matched c17bbbf4 byte for byte. Verified its installed digest and opened Sync Contrast in Pixel Test session 462. No runtime files changed.

### 2. Source coordinates and TOC overlay

SourceDocument identifies a reading-order occurrence. SourcePoint uses the original source index and a UTF-16 offset into its full logical text including conditionally hidden content. Its sparse Long ordinal compares across documents without prefix lengths. Never use that ordinal as a percentage. SourceToc accepts already resolved archive paths and exact offsets from a source anchor producer. It prefers nav, then NCX, then file starts. Keep drawer order and depth, sort separate reading markers, keep the deepest coincident label, use first duplicate id in source order, and mark missing fragments at file start. Unmatched file paths have no destination. Unlisted front matter precedes the first marker. These types do not yet replace live reader inputs.

**Correction to layout independence.** The logical text and its coordinates never read layout. Visibility alone depends on the media environment. Current coordinates fail this test. HtmlParser skips display:none before nextBlockIndex is assigned, including suppressed inline text. LocatorConverter.getTextOffset calls semanticTextOffset over the surviving blocks, normally adding each prior text length plus one. Neither that prefix nor rendered block order is a full-source coordinate. Quotation translation cannot restore content omitted by conditional CSS. Establish full-source offsets before attaching a map, cache or saved position to them.

Prepare the entire book. BookPaginator already prioritizes the opening file then queues all unfinished files. BookProcessingWorker prepares batches on up to four workers. Use separate files as independent work units and combine results in spine order. Keep page-count completion and bounded concurrency. No neighbourhood restriction on preparation.

Use one mask per source keyed by the ordered truth values of the publication's actual conditions, including width, height, orientation and scheme where tested. No conditions means a constant mask. Only changed outcomes rebuild it. No font or pixel dimensions in logical keys. Speech, page projection and search consume visible ranges. Hidden matches stay out of results without renumbering the underlying occurrences. A hidden bookmark retains its point. Do not re-chunk on ordinary reflow. Document evidence before any fallback. Use a new processing generation before accepting source caches and reject legacy section keys.

688 selected app and 3,220 shared tests passed with architecture, instrumentation compilation and signed optimized assembly. Same signed hash as step 1. Pixel Test 463 verified the digest and returned to War and Peace XXVI 6/7.

### Approved stream sequence and validation gates

This supersedes the 3a pause below. Keep the reader on the legacy path as the reference while building the replacement. The saved-data waiver applies only to this conversion. Never reinterpret an old section number as a source occurrence. No stripping media rules, fallback re-chunking or chapter-based skip workaround.

1. **Dormant runs.** Capture decoded UTF-16 source intervals before suppression, including inline text, whitespace changes, image anchors, generated content and quotation boundaries. Scope fragments to each spine occurrence. Store effective nested media conditions in publication order and evaluate the cascade using only relevant conditions per element. Width, height, orientation, scheme and print outcomes determine the visible projection. Preserve hidden bookmarks. In a local-only comparison, check every library EPUB against the existing parser across narrow and wide screens, both orientations and schemes and the pixels surrounding every breakpoint. Require equal visible text and mapped offsets and identical logical sentence points across environments. Keep reports ignored and reduce discrepancies to synthetic tests.
2. **Independent artifacts and work partitions.** Reject generations through 40 in extraction, DAO reads including fallback, counts and late worker writes before enabling new keys. Keep logical blocks and sentences keyed by book, processing generation, language, quotation generation and replacements. Cache visibility separately by outcomes. Page maps depend on logical identity and layout and refer to sentence and chunk IDs. Assemble utterances at playback. Continue whole-book preparation with bounded workers and ordered assembly. Reflow reuses logical work. Keep live consumers unchanged.

   Existing TOC materialization can incidentally divide a large source when multiple usable fragments occur. It gives no general bound for a large file without those anchors. Replace this work distribution with internal block-boundary partitions sized from measured time and memory budgets for parallel parsing, pagination and loading. Preserve inherited styles, quotation depth, sentence continuity and page fill across seams. A worker boundary must never force a page break. Only original spine occurrence and full-text UTF-16 offset identify a point. Partition choices must be invisible to cache identity, persistence, search, labels and TOC markers.

   Compare identical large single-file inputs with partitions disabled and enabled, varying worker count and budget. Require exact text, sentence IDs and projected pages including boundary offsets in every run. Include a multi-anchor source that exercises the old split and an unsplit control, plus hundreds of tiny files. At Stage 3.9, compare baseline and candidate cold import time and peak memory separately from warm reopen and settled overview. Preserve the signed reference for that comparison.
3. **Consumer checkpoints.** First switch speech and transport, including notification actions, manual and automatic Sync, both directions over two illustrations, media overlays, request validation and return. Check rotation, resize and font changes during playback. Preserve the sentence unless hidden, then advance once without rewinding. Next switch positions, progress, history, bookmarks and notes. Then switch search, highlights, section labels and drawer. Search only visible text and preserve whole-source occurrence numbers. SourceToc supplies logical chapters.
4. **Removal gate.** Retain materializeTocSections, synthetic files and cloning and folding until Stage 2 partitions are in place and single-file correctness checks pass. Require Stage 3.9 validation before removal. After consumer cutover remove obsolete visible-offset calculations, chapter queues and size limits. Update architecture notes and report production and test deltas separately.

Each checkpoint requires unit tests, the architecture guard including qualified layout references, the applicable APK and exclusive queued Pixel Test validation. At Stage 3.9, measure the same long book cold and warm, then the established overview workload with jank, p99, PSS and thermal state. Discard interrupted samples. Keep all library material outside Git.

### 3a. Full-source coordinates and the visibility boundary

SourceText accepts **full** pre-filter blocks, separates them with one newline and keeps UTF-16 offsets, sentence spans and stable sentence start IDs. It does not choose a voice or assemble utterances. SourceVisibility is a bit set of hidden blocks. SourceVisibilityCache compares evaluated condition vectors and retains only the current mask. An empty vector has a single lifetime per source. The cursor keeps a containing sentence or advances past a hidden one. The architecture check restricts stream imports. This is a tested model, not an active replacement for the reader.

SourceProjectionTest runs the Android HTML parser on a synthetic publisher rule `@media (max-width: 400px) { p.x { display: none } }`. At 400px the middle paragraph disappears and both the next block index and semanticTextOffset differ from 401px. Feeding the unfiltered text into the model kept the point for "after", its range and the inline TOC span stable at widths 320/400/401/900 and font sizes 14/16/24. The test supplies the known query outcome, compares the mask to actual rendered CFIs and simulates the speech cursor at the change. It does not exercise a persisted Android bookmark or real service playback. The responsive body and embedded CSS can be packaged with SourceFixtures.responsive.epub().

**Historical 3a finding, now authorized for stage 1.** A second parser test hides just the inline span. Both layouts have exactly the same number of paragraphs, with different text in the last paragraph. A block mask cannot represent that result. A second text split on media changes alone cannot reconstruct the lost source offsets either. HtmlParser.processElement drops hidden descendants before emitting text, inline whitespace and generated quote runs. SemanticSpan has offsets in the projected string. BookProcessingWorker further reduces the anchor to a block number. The current Page and Room index contain no mapping from a visible substring back to the full source. Even the unfiltered fixture shortcut of stripping the media rule fails for content hidden by default and revealed by a conditional override. Reusing that shortcut in production would misaddress selections.

The newly required change spans the shared HTML producer, both parsers of cached text and the persisted page projection. It is larger than attaching sentence IDs to existing pages. No fallback re-chunking or live cache writes in this checkpoint. No stream cache exists yet. Processing stays at 40 until the incompatible writer and all readers change together. Do not accept version 40 section rows as source rows.

1. Introduce stable source runs before conditional suppression, including inline nodes, with source-to-visible interval pairs for collapsed spaces, conditional generated text and quotations. Distinguish file-local fragments from identical names elsewhere. Preserve non-text image anchors. Test hidden-by-default overrides and an inline target after a hidden span.
2. Have the publisher CSS evaluator expose ordered outcomes once, with effective nested conditions. CssParser currently handles width, print and preferred color scheme but lacks full height and orientation checks. Reuse this evaluator for the projection and mask. Use sparse run exceptions within affected blocks. Search only visible ranges. When the current sentence disappears, advance once from its source point. Do not restart an unchanged utterance.
3. Gate the extracted-book cache and Room logical/page artifacts with a processing generation newer than 40. Reject old extraction paths, exact and fallback DAO reads, page counts and worker writes before accepting a new key. Keep the migration waiver. Produce independent per-file text maps and assemble the book in source order. Link rendered fragments through the run mapping. Validate large single-file and many-file books, cold import, warm reopen and settled overview before switching the reader.
4. Stream playback then removes chapter handoffs. Recheck Previous with Sync on/off and the notification, including two picture pages in reverse. Keep TOC jumps distinct. Exercise actual playback during resize and font changes, saved bookmarks, highlights, history and notes. Subsequent consumer conversion and dead-code deltas remain open.

The architecture check, 692 selected app tests including four new projection checks, 3,220 shared host tests, instrumentation compilation, optimized assembly, signer, both ARM libraries and alignment passed. Release bytes stayed identical to c17bbbf4. Pixel Test 464-466 verified the installed digest, overview, fixture, original controller size and restored page 172. No performance or live playback claim for dormant code.

### Stage 1 investigation and expanded projection requirement

The local dormant recorder captures full UTF-16 text, first file-local IDs, image anchors and paired source/display intervals during semantic emission. Equal strings in different positions are kept distinct. Collapsed whitespace and length-changing case transformations map indivisibly. Generated glyphs have zero authored width. An optional media collector records nested outcomes in stable order. No live reader, storage or processing generation switch.

**Stop before committing the implementation.** Two minimal synthetic cases in SourceRangeMappingTest establish why the original per-element visibility formula and the legacy oracle need more work.

* An earlier paragraph has a conditional display rule and a `::before` with `content: no-open-quote`. A later, unconditional `<q>Later</q>` gets double marks at 400px and single marks at 401px. Its source text, local conditions and every interval pair are identical. The earlier pseudo emits no glyph. Per-run hide predicates over already materialized strings cannot recover the later glyph. Preserve ordered quote operations even when they emit nothing, then replay CssQuoteDepth on visible operations before producing the final intervals. Work partitions must propagate entry depth and underflow across boundaries. Exercise this case with a seam between the paragraphs. This is a stateful generated-content projection in addition to local cascade formulas.
* A portrait 400 by 800 screen with `@media (orientation: landscape) and (max-height: 500px) { p {display:none} }` loses the paragraph in the legacy parser. The extended evaluator correctly displays it. CssParser.mediaQueryApplies ignores both features. HtmlParser also hardcodes light mode for embedded CSS and BookPaginator disables scheme adaptation. Universal equality would preserve these errors. Keep the legacy path unchanged during staging. Establish an independent expected-result oracle for newly supported features and require exact parity everywhere else. Do not silently waive mismatches.

The recorder still depends on fresh parser emissions for each environment. It cannot yet project a standalone stored artifact. Ten focused Robolectric tests and the architecture guard passed after fixing an extra newline following a final image. The initial broader run had that one failure. This is investigation evidence only. Repeat full tests, optimized signing, alignment, queued device and performance validation before committing code. No stage 2 cache activation.

**Local-only validation.** A one-time baseline scanned 198 library paths (194 distinct EPUBs). Four environments per book compared visible text with recording disabled and enabled, sentence identities, coverage of non-whitespace text and interval stability. All 194 passed after the harness adopted Doxa's manifest and archive CSS ordering. No viewport breakpoint occurs in those scanned stylesheets. This does not prove independent offset parity or live playback. Keep publisher files, paths, digests and reports outside Git.

Use a fresh random development sample of up to 12 library and 12 Gutenberg titles, record the seed and exact paths, and keep the small W3C set fixed. Reserve full-library profiling for release candidates. Treat Gutenberg errors as failures. The initial public comparison passed import order and mapping on Gutenberg 11, 1342 and 2600. W3C epub-tests at a5cbe27869c1dcf5c93f28852d89f735a38e14c7 supplied eight fixtures. All eight preserved spine order including repeats. Six produced comparable HTML text. This test does not verify actual MathML, RTL, link or image rendering.

| W3C surface under review | Evidence and disposition |
| --- | --- |
| cnt-svg-css | SVG spine resource classified as an image. No semantic HTML text. Check the rendered SVG and its CSS separately before deciding whether to add renderer work. |
| pkg-spine-order-svg | Four ordered image entries imported. No semantic HTML text. Verify displayed order on the device. Treat SVG text exposure as a separate scope decision. |

Neither SVG case demonstrates a visual failure. Keep the gaps open for review. Do not count them as HTML passes or promise SVG text extraction.

The first random development run found a missing interval for Gutenberg 54405. Ebookmaker's image placeholder is generated when a figure lacks an image. Anchor the generated label at the marker without consuming source characters and map the caption separately. The new synthetic regression and a repeat of seed 5224389768479649179 passed all 12 Gutenberg and 12 local books, with the two SVG gaps above. Keep the initial failure in the local report. Transport failures are acquisition errors, recorded separately from parser failures. Do not treat unavailable titles as tested.

Local handoff for this investigation only. The six-file dormant change is saved in the workspace as `local-tools/source-runs-stage1.patch` and in the isolated staging snapshot. It applies to 13bb41c3. No production code shipped. Local sampling uses `local-tools/check-reader-corpus.ps1 -Mode dev`, optional `-Seed` to replay an existing list, and `-Mode rc` for a full snapshot. The mirror is independent of the Android build. It validates files under `local-tools/reader-corpus`, reserves transfer headroom below the owner's decimal 50 GB cap and checks for a `pause` file before each transfer.

### Stage 1 checkpoint • conditional replay and media evaluation

The owner approved both changes identified above. The dormant source producer records decoded text and image anchors before suppression. A constant screen projection uses ordinary semantic emission once, including print exclusions. A responsive document retains matching conditional rules per element, including ancestors and pseudo-elements. It selects the local cascade from effective nested outcomes, in document order, carrying CssQuoteDepth even across silent operations. One cached result per document. Source identity is independent of projection. No fallback re-chunk. Do not persist transient media slots in the semantic cache. The active reader retains its existing navigation and speech pipeline. It uses the corrected height, orientation and query list evaluator. Physical partitions are still pending.

CSS auto has its own sentinel. Explicit language follows publication and ancestor language, never system locale. CLDR 48 delimiter pairs, Doxa French spacing, fixed English fallback. Tests cover English under French, Japanese and Turkish locales. Generation 41 and page version 17 invalidate old rendered text. **41 still means materialized sections. Reserve a new generation for source artifacts.** The new condition evaluator does not turn on UI theme adaptation in the existing reader.

The development samples compare compiled projections, interval pairs and sentence identities across four environments. Seed 4561053954596291508 exposed Gutenberg 78133 with a print-only sheet. Fixed the screen-constant path and added a break and print regression. Repeat passed 12 library and 12 Gutenberg titles with two SVG cases still outside text coverage. No full collection run on a development build. Dynamic coverage is synthetic. Validate responsive structural content including generated image labels, tables and ruby before wiring consumers. Currently the responsive tape operates on text and pseudo-elements and does not replace structural page layout.

709 selected app and 3,220 shared tests passed, architecture guard and instrumentation compilation passed. Optimized production 0.9.5 signed, verified and aligned. Pixel Test 475 verified installed digest 4d880e04b1d3bfc1bb32bec1ca9341b0a1d61f3645648233550c9522cb193239. Session 485, fresh million-word 160-file import first settled screenshot by 2.024 s, warm reopens 1.649 and 1.704 s. Differences from 373 below capture cadence, not isolated parser timings. Failed setup 481 excluded. Session 487 restored the starting War and Peace passage on page 172.

| Pixel Test | 80 measured flings after 80 warmup | p99 by batch, ms | PSS MiB |
| --- | --- | --- | --- |
| 470 prior | 16/4984 | 13/14/15/14 | 159–193 |
| 471 prior | 13/4894 | 13/14/13/15 | 172–187 |
| 476 updated, cache rebuild process | 19/5098 | 15/13/15/15 | 225–256 |
| 477 same process | 17/4950 | 15/14/14/15 | 217–244 |
| 479 updated, restarted with warm cache | 15/4915 | 14/14/14/14 | 174–187 |

Thermal status 0. Initial cache preparation has a higher process footprint. Do not infer a leak from comparing it to the warm baseline. Keep tracking cold footprint separately. **Overview follow-up:** 472 and 480 each sampled 24 interrupted pairs. At 120 Hz each build had 5/144 display intervals over 12.5 ms in the first six frames at new input, versus 2/288 immediately before, with one approximately 25 ms gap on each build. Investigate input handoff and rendering work at onset. No fling changes here.

### Stage 1 structural parity gate • stop before artifact integration

The authorized quote-depth and media work is committed. **Stage 1 does not yet pass the structural differential.** A no-op condition on an absent selector must leave the same text and ranges. The dormant responsive path changes text even when the selector matches nothing. The normal reader and constant screen path still use semantic emission. Do not activate or persist the responsive result. Do not work around this by ignoring no-op media rules. A real condition on an unrelated sibling has the same effect.

Minimal synthetic probes for both widths use `<p class="lead">First</p>` before each body and `@media (max-width:400px) { .lead {display:none} }`. Compare the remaining text at 400 and 401 with the semantic parser.

| Body | Semantic result | Responsive discrepancy |
| --- | --- | --- |
| `<p><ruby>base<rt>reading</rt></ruby></p>` | base, with a separate ruby annotation | appends reading to the authored display |
| `<div class="figcenter"><span id="img_a">Sea</span></div>` | [Illustration] Sea | drops the generated label |
| `<p>A <br> B</p>` | space on both sides of the newline | trims the preceding space |
| `<pre> abc` then newline then `    def</pre>` | original spacing | control passed |

A fourth probe isolates a dependency outside display and quotes. Give only the figure above `@media (max-width:400px) { .figcenter { padding:1px } }`. At 400 the semantic tree is a styled container with “Sea”. At 401 the same source becomes “[Illustration] Sea”. No display declaration changes. HtmlParser.elementToSemanticBlocks checks hasOwnBoxStyles and chooses a container before foldMissingFigureContainer. That fold also inspects the emitted children. The inline walker handles ruby, explicit breaks and CSS-induced breaks differently. Tests of the oracle confirmed both outputs. The separate responsive walker has no equivalent child reduction or annotation semantics.

**Larger change required under the checkpoint rule.** Share structural emission decisions across semantic layout and source projection. Preserve source-backed runs, generated operations, explicit breaks and annotation-only text through container reduction. Evaluate condition-dependent structure outside the immutable logical map and replay quote operations in source order. Avoid duplicating the native renderer in ConditionalSource. Validate all four probes, including exact range endpoints and the no-op condition comparison, before stage 2 keys, worker partitions or speech cutover. No change to stored formats for this investigation.

### Stage 1 structural parity restored

The authorized fix removes the independent responsive walker. The native parser now exposes its existing semantic emission step after document preparation. Static documents discard the DOM. Active responsive documents keep the prepared structure and its immutable node offsets while in use. A changed outcome vector selects nested CSS branches before custom property resolution and reuses native emission for all containers, ruby, explicit breaks, generated figures and quotes. A fresh parser resets document depth for each projection. Repeated outcomes return the cached projection. No logical sentence splitting happens here. Scope this object to an active source or worker, never keep a book of DOMs. Screen projection is dormant in the shipping reader.

The synthetic structural probes now pass, including padding-only caption folding and returning through the same breakpoint. A local-only differential with a nonmatching rule gave identical visible text and intervals in every comparison. Random development sample 1734337452799280385 passed library and Gutenberg. Two known SVG fixtures remain outside HTML text coverage. No full-library release profiling. Architecture, 715 selected app tests including the local harness, 3,220 shared tests, instrumentation compilation, signed optimized APK, ABI and alignment passed.

Pixel Test 488 verified installed digest 10b7582265bf1fd9bff0c20e2144ca07bc20d4faa26299f5a6af7cef59e275e6. War and Peace 80 warmup and 80 measured flings gave 13/5059 janky frames, p99 14/14/14/13 ms, PSS 162–182 MiB and thermal 0. Session 490 million-word fixture first settled screenshot 1.884 s cold and 1.674/1.535 s warm, within sampling cadence of baseline. Session 491 restored page 172. Next gate legacy extraction, exact and fallback DAO reads, page counts and worker publication before adding independent source artifacts. Never reinterpret a generation 41 materialized index.

### Stage 2a · generation checks

Generation 42, page generation 18 and extraction 9 reject stale materialized content. Single-file and Office metadata now have versioned names. Require a current parent for exact and fallback reads, anchors, counts and page indices. Worker generation must match both scheduled input and current parent in the publication transaction. Missing worker generation fails closed. This generation still contains materialized sections. Never use those rows as original source records.

Architecture, instrumentation compilation, 735 selected app tests including local sample 3170146205776364257, 3,220 shared tests, optimized production signing and alignment passed. Pixel Test 492 verified 1b11961eeafaea27f47482f470212d2875f0191f1623ac4bb0a7bb4ad84b1706. First process after rebuilding caches had a slow warmup, then 19/4901 jank, p99 16/15/15/14 ms, PSS 228–252 MiB. Discarded 493 before measurement (unsupported command). Same process 494 gave 14/5081 and 230–257 MiB. Million-word fixture 496 settled by 1.858 s cold, 1.636/0.965 s warm. Fresh process with warm cache 498 gave 16/4987, 14/14/14/15 ms, 178–180 MiB, thermal 0 and page 172 restored. Track rebuild memory separately from steady state.

**Partition design correction.** EpubParser currently replaces both lists with materialized files. Retain original occurrences and unresolved publisher rows before cloning. The worker input only carries the substituted list. SharedPaginatorTest.chapterOpeningKeepsItsTopMarginButABrokenPageStartsFlush demonstrates two blocks sharing the last page. Splitting between them flushes the first prematurely. Each call resets remaining height, margin collapse and opening state. Paginator also dispatches several Compose measurements to Main. Parallelize independent preparation and measurement where safe, then fill pages in source order across worker boundaries. Do not concatenate independently paginated fragments. The owner authorized continuation through this change.

### Stage 2b · retain original occurrences

Extraction generation 10 records original ordered paths and unsplit navigation before materialization. No second copy of chapter text. Warm reads verify the original files as well as reader sections. A nested fragment fixture checks cold and cached identity and re-extraction after a missing original. Live reader and worker still consume materialized sections.

Architecture, instrumentation compilation, 736 selected app tests including dev sample 6021079792278813594, 3,220 shared, production signing and alignment passed. Pixel Test 499 verified 0f361df92927b8149a6855d79945dbe3cabd1699bd3249f20aa45b5d651fbd5c, 21/5031 jank, p99 15/14/14/14 ms, one retained 48 ms frame, PSS 175–195 MiB, thermal 0. Million-word fixture 501 and 505 settled by 1.877/1.898 s cold. Setup failures 503, 507, 508 and 516 excluded. Fresh-process comparison in order old/new/new/old (510, 513, 517, 520) gave cold screenshots 1.894/1.929/1.890/2.646 s, new warm 1.568/1.867 and 1.633/1.858 s. PSS after about 14 s was 249/288/354/247 MiB, after two reopens 217/209/210/232 MiB. Higher cold snapshots both times, no persistent increase here. These are samples, not peak memory measurements. Session 521 restored this APK and page 172.

Per owner decision, keep collecting evidence and defer tuning the transient increase until the partition and page-map checkpoint. Compare cold allocation and peak PSS from fresh processes before removing synthetic sections. Correctness and device checks remain required.

### Stage 2c · ordered partition inputs

The dormant sentence index shares one full string across bounded worker batches. Newline-delimited source blocks retain absolute UTF-16 points. Tests compare the existing splitter on 24,000 paragraphs, an oversize block, empty lines and 500 tiny files across budgets and 1/2/4 workers. The shared page filler accepts ordered batches including empty ones, carrying page state and pending fragments across boundaries. A 4,096-block synthetic test compares complete page values including split offsets and margins across nine batch/worker combinations. These are independent correctness tests. End-to-end partitioned XHTML parsing, vertical writing, real book page identity, measured budgets and independent artifacts are still outstanding. No consumer switch.

Architecture, instrumentation compilation, 738 selected app tests (development sample 7649675403016955673), 3,221 shared tests and aligned signed release passed. Pixel Test 522 verified 73ac758ae66a2d92fd1bfa3bd9450bde3da2dc9a52e0aa3b139a59c400cd01cd. Only 522 qualified under the explicit completion rule. Previous runs based solely on warmup count cannot establish settled performance. Confirm final counts and drained queue, run warmup without frame logging, then reset and measure. Discard any interrupted run. 523 lost confirmation. 526 stopped by owner, queue recovered. Device state after interruption unverified.

**Historical direction, superseded by Stage 3.9.** Stop performance runs. Defer optimization and further timing, memory and swipe profiling until Stage 3.9. Continue correctness work without benchmark loops. Next connect the worker and independent artifacts, then check integrated partition equivalence before consumer cutover. Do not delete synthetic sections.

### Stage 2d · worker text and visibility records

The three paginator construction sites pass the original spine to the background worker independently of reader sections. The worker prepares immutable per-occurrence files in the private cache, bounded by the worker pool, and publishes an ordered manifest key as WorkManager output after checking generation. This shadow pass runs only when existing semantic processing is scheduled. A cancelled or stale pass cannot switch the reader. Cache eviction is possible. The live reader still uses materialized sections. Neither fallback chapter indices nor estimated page numbers identify source records.

Logical records hold the original text after replacements, UTF-16 block and sentence boundaries, anchors and nested condition definitions. Visibility records hold projected text and interval pairs keyed on effective outcomes. Cache hits restore sentence boundaries without splitting again. The working batch budget is provisional. Verify integrated partition equivalence before cutover. Next bind measured page fragments to source sentences and store page maps under a distinct layout key. Address cache-miss scheduling for warm books, the original-document layout path and non-EPUB adapters before switching consumers.

Architecture and instrumentation compilation passed. 741 selected app tests including random sample 3496026047304848643 and 3,221 shared tests passed. Tests cover worker serialization, repeated occurrences, stale publication, crossed identities, layout-only reflow, breakpoint changes, inline anchors, language and replacement changes. Signed aligned production APK digest 1a9ea0f170b7b3cf2fb5a58d0825fcbde46cc70ccc198b079807e4f80d88a3c9 verified on Pixel Test 529. Sessions 530–534 opened a synthetic two-file three-marker EPUB, navigated forward and back, restored the middle marker on reopen and returned to the previous book on page 172. This confirms live reader behavior, not private cache contents. No profiling.

### Stage 2e · bind compatible measured pages to logical sentences

The worker can attach measured native pages to original source occurrences. Require an exact original path and backing path with known occurrence rank, current layout, generation and matching content version. Validate every nonblank fragment against the projected block and interval. Reject incomplete text, mismatches and synthetic sections. Preserve blank pages and zero-width generated marks. Each split fragment references the same 64-bit source ordinal, including across illustration pages. Logical chunk identity currently derives from sentence identity. Voice-dependent utterances stay out of the page cache. A layout change invalidates the page artifact independently.

The worker uses already measured pages when available. This is a partial shadow index. It cannot assume the final page write precedes indexing. A synthetic section cannot supply original layout. Next provide the independent original-file preparation and layout route, including eventual completion after a page cache miss. Verify the full map before switching speech. Boundaries within the original document still need coordinated structural parsing. Keep the live pipeline unchanged until then.

Architecture, instrumentation compilation, 745 selected app tests with sample 4672084019129632391, 3,221 shared tests and signed aligned release passed. Pixel Test 535 verified 4ab30a2f1c362fef643674262f1c6ebc387f8c53e4c88fa4e8457e6765ac4700. Sessions 536–540 verified quoted text spanning pages, the continuation, navigation across files, reverse turn, reopen on the continuation and return to page 172. Automated tests verify private page artifacts, including exact fragment source offsets, separate layout identities, no duplicated chunk field, generated marks and synthetic rejection. No profiling.

### Stage 2f · complete original layout on demand

The staged BookPaginator.prepareSourceBook entry point uses the measured cache when compatible and otherwise invokes native layout on the original file. Reading or writing section rows is disabled on this path. Only return IndexedBook after rebuilding all missing page bindings, resolving the raw TOC and rechecking generation and disposal. Ordered page prefixes permit lookup across sources without treating a reader section as a source. The source map remains independent of layout.

An Android parser integration test caught a media discrepancy. With color rewriting disabled the dark media branch was ignored even for a dark environment. The explicit SourceMedia path now evaluates the scheme independently and embedded CSS receives the same environment as linked CSS. The standard reader path remains unchanged. Tests exercise height, orientation, dark, inline TOC preservation, repeated files, partial and warm caches, invalidation across suspension and incomplete binding rejection. Source-level dispatcher checks cover the extracted identity helper and isolated original layout.

Architecture, instrumented test compilation, 748 selected app and 3,221 shared tests passed (development sample 5515402657231288341). Signed aligned optimized APK digest d56abd1872c3ed28859a99d72a266a52861c8601ae5e960fb228a39d19f490b1 verified in Pixel Test 541. Sessions 542–543 checked both fixtures against their prior pages in each direction and restored page 172. The new entry point is tested at its component boundaries and remains dormant. Device checks cover existing UI. No profiling.

Next verify original document partition equivalence through the real native layout path. In particular, parsing the DOM still precedes the parallel sentence pass and blocks are still supplied as a single list for native measurement. Address non-EPUB inputs and unresolved projections before switching consumers. Keep the signed reference and do not enable a partial consumer switch.

### Stage 2g · original layout work batches

Staged original layout now styles complete semantic blocks on bounded workers, assembles them in source order and groups floats across batch boundaries. Horizontal page fill spans all batches in a writing-mode segment. Vertical writing retains its existing continuous column traversal. A float preceding two paragraphs and a clearing block, forced breaks and anchors retain exactly the same styled blocks and pages across nine combinations of budget and worker count. The Android fixture uses a single XHTML string of 720 paragraphs with quotes, three TOC markers and a real Compose text measurer. Every sentence, page and mapped interval matched the unpartitioned reference for one, two and four workers. This test starts from the same parsed semantic tree.

**Outstanding structural work.** SemanticHtmlParser.parseContainer buffers adjacent inline nodes and joins parent pseudo-elements to the first and last run. A shared quoteDepth and nextBlockIndex advance across subtrees. CssQuoteKeywordsReproTest.blockAndInlineQuotesShareDepthInReadingOrder depends on this. Cutting XHTML strings, cloning a wrapper for each batch or resetting parser instances would duplicate generated marks and alter depth, IDs and CFI sibling ordinals. The DOM parse and semantic emission have not been parallelized. Separate preparation of independent nodes from ordered stateful emission before introducing any parallel parser. Keep the unpartitioned path as an oracle and keep the provisional budget out of artifact identity.

Architecture, instrumentation compilation, 749 selected app and 3,222 shared tests passed with development sample 2841845054674533114. Signed aligned production APK digest 16c8ee49967e3e6ce6fa71b8de0698625f1dea4b38772bf471e8e3188f0dc8d9 verified in Pixel Test 544. Session 545 checked the original continuation, generated quotes and turns in both directions across page and file boundaries. Restored the original passage on page 172. No performance tests.

### Stage 2h · parallel paragraph parsing

Keep one Jsoup tree per source. Match CSS against the original siblings and ancestors before scheduling independent paragraph bodies. Bounded workers emit text, inline spans, ruby and source runs using private parser state and the same frozen node boundaries. The ordered pass retains container buffers, links, CFI, numbering and line height. Reuse a paragraph only if it starts and ends at root quotation depth. Replay open or inherited quotations in reading order. Other block types, HTML tokenization and DOM construction stay serial within each document. Only original layout and source projection opt in. The live materialized reader is unchanged.

The 720-paragraph fixture now reparses from XHTML for each worker count before comparing semantic blocks, measured pages and projected sentence references. Additional checks cover actual worker dispatch through whitespace, sibling selectors, inline targets, nested containers, an oversized paragraph, quotes across blocks, ruby, visibility changes and source runs. Development sample 136385368937950369 compared parallel projection against serial parsing on 12 local and 12 Gutenberg books and six W3C HTML examples. Both known W3C SVG cases still lack comparable HTML text.

Architecture, instrumented test compilation, 751 selected app and 3,223 shared tests passed. Signed aligned optimized APK ee8662cacf545b59d3365c625ca5ab56d51f088ca63c55c546b065b8313ad486 verified on Pixel Test 546. Session 547 checked continuation and both directions across the page and file boundaries and restored War and Peace page 172. This verifies the existing reading UI. Parallel equivalence was tested on the host. No performance testing until after Stage 4.

Next supply the original source order for generated HTML imports without treating materialized EPUB sections as documents. Check incomplete page projections before switching speech.

### Stage 2i · structurally generated HTML sources

Markdown headings, FB2 sections and MOBI TOC slices or page breaks now supply ordered files to the staged index. Preserve navigation depth and keep unlisted documents in reading order. Derive the same Markdown index from lightweight cached metadata. Do not serialize a duplicate file list there. Metadata-only imports have no index. No changes to the live reader or EPUB materialization.

Development sample 5110959224827766776 passed all local and Gutenberg comparisons and six W3C HTML cases with the same two SVG gaps. 760 selected app and 3,223 shared tests passed, including actual FB2 file indexing, Markdown cold and cached order and the MOBI HTML page-break decoder with empty parts. The native MOBI binary decoder was not exercised. Architecture, instrumentation compilation, optimized signing and alignment passed. Pixel Test 548 verified 7b0b2b148c1f0941be117cf23b3ed7ae7c2c04dbd989bedc59947bc08eb17301. Session 549 verified the live EPUB continuation in both directions and restored page 172. No profiling.

### Stage 2j · larger importer change required before speech

Stop before applying a generic file adapter. SingleFileImporter.parsePlainText flushes at 64 Ki characters and forces a paragraph closed at twice that threshold. OdtParser.saveChapter flushes after a paragraph once the same 64 Ki threshold is reached. SingleFileImporter.parseHtml may cut an open paragraph at its 8 MB budget, then writeHtmlChapter sanitizes and trims each piece separately. The existing large TXT and long-line HTML tests explicitly require bounded files. A new source per piece would put storage choices into bookmark identities and the fallback TOC. Concatenating sanitized fragments later cannot reliably recover lost whitespace, wrapper context or the original paragraph. HTML-derived Office imports also need their authored outline targets preserved.

Proposed next checkpoint: capture one canonical stream during conversion, before size-based flushes. Keep storage bounded and the live files intact. Track ranges over that source for loading, including paragraph continuation across writes. Preserve the HTML sanitizer and script exclusion. Invalidate earlier import artifacts before reading the new representation. Vary write budgets around a long paragraph, inline markup, whitespace, supplementary characters and an Office outline target. Require identical text, offsets, IDs, anchors and projected pages on cold and cached reads. Verify incomplete projections and original layout across formats before enabling Stage 3a. No consumer fallback to generated part numbers.

### Stage 2j.1 · TXT and ODT conversion

Processing generation 43 rejects the previous metadata and worker rows. The Android epub.source package writes one canonical UTF-8 file with buffered writes and atomic publication. The filesystem already supports sequential reads from that file, so there is no second manifest of storage parts. TXT emits paragraph boundaries from decoded blank lines before the legacy writer can force a close. ODT appends generated markup before each part gets wrapped, preserving list nesting. The live reader still uses the existing bounded files. The staged parser still builds a DOM per original source.

Four buffer sizes produced identical bytes, projected runs and sentence IDs across supplementary characters. A forced TXT split, warm reopen, missing source, interrupted publication and an ODT list crossing a part all passed. Architecture, instrumentation compilation, 768 selected app and 3,223 shared tests passed with development seed 1540695413061181351 and the two known SVG limitations. Signed aligned APK d173027f6ee98cb226007f3b2fbf0cba8521dd0df7a3c40680cb84e821a0ebed verified in Pixel Test 550. Session 551 checked EPUB continuation and both directions across pages and files and restored the original passage. Import checks ran on the host. No profiling. Next capture HTML before line and chapter splitting, apply the existing sanitizer and preserve Office outline anchors.

### Stage 2j.2 · HTML and Office conversion

Capture the decoded characters before the legacy line limiter inserts newlines. For Office use the original ordered slices with the outline's injected heading IDs, preserving all fragments on one source. The temporary decoded file is removed in a finally block. Apply the existing sanitizer to the parsed document and serialize the cleaned body directly to the atomic writer. The HTML metadata namespace advances independently to v2 within generation 43. Keep the current live chapter files as the oracle.

The importer now performs a whole-document DOM and cleaner pass alongside the legacy path. Buffering bounds file writes, not DOM size. Include large markup-heavy inputs in the memory review after Stage 4. Authored page-break markers currently mark the next element. A marker followed only by raw text needs separate coverage. Office checks use converter fixtures and generated outlines, not a physical-device DOC import.

The long-line fixture preserves all 10.5 million characters inside one paragraph. Office slice sizes preserve identical files, heading targets and depths. The 720-paragraph comparison now starts with captured input and checks measured pages and sentence projections across different line limits and worker counts. An additional native graphics test wraps 32,123 consecutive lowercase a characters. The two semantic pieces (32,000 and 123 UTF-16 units) map to one logical sentence. Page spans cover each position exactly once.

Architecture and instrumentation compilation passed, along with 791 selected app and 3,223 shared tests. Sample 4983298719389814401 passed local and Gutenberg comparisons with the two known W3C SVG gaps. Pixel Test 552 stopped at a library screenshot mismatch. Fresh session 554 verified signed aligned production digest 0b32b927160b80c6a58e351c12f9e40466b40717028058e72a672df3d5e9cd1f and EPUB continuity. Discard interrupted external-open attempts 555 and 557. Sessions 558–563 imported the unbroken HTML fixture through the picker, showed pages 1 and 2 of 16, returned to the first page and restored the reference passage. No performance testing.

Next check page binding failures, illustration-only targets and missing artifacts before switching speech. Keep reader consumers on the existing path until the staged index can serve complete books.

### Stage 2k · page binding verification

The original text–PNG–text fixture failed before the fix. The projection used a no-op resolver and dropped the image, shifting subsequent block indices. Use the Android resource resolver for original-file projection. Bind image and math blocks separately from speech spans, including nested containers. Reject missing objects and uncovered or overlapping non-space text. Generated caption prefixes can precede authored text by whitespace. Standalone labels retain an anchor without borrowing the next paragraph's sentence. Recheck generation after suspended measurement. Seal staged artifacts with a digest of their key and payload. Missing or corrupt records are misses, and final assembly requires text, visibility and pages for each occurrence.

Local sample 1275477585074533022 found an invalid publisher file URL in Gutenberg 19891 and unbound generated illustration and page-number labels. After fixing both, 136 original files across all 12 Gutenberg books bound to 2,522 host-measured pages. The local harness exercises native parsing, styling and horizontal pagination without the live chapter cache. Standard text comparison passed local and Gutenberg books with the same two W3C SVG exclusions. Keep the corpus and reports outside Git.

Architecture, instrumentation compilation, 797 selected app and 3,223 shared tests passed. Signed aligned APK de932da2685758020f572a176aa80814123ad3604b69f7caacbd325ae4e08605 verified in Pixel Test 564. Sessions 565–566 checked the live EPUB fixture in both directions over page and file boundaries and restored the original passage. No performance testing. These device checks do not exercise a live source consumer.

Next build sentence traversal and manual page entry on the verified bindings. Do not equate original page numbers with materialized UI pages. The service currently receives one chapter index and a list of CFI-local chunks. A safe cutover requires a source-aware transport and a corresponding mapping to visible content.

### Stage 3a.1 · book-wide speech traversal, staged

BookSpeech traverses visible sentence IDs in both directions across original occurrences. Manual entry takes the visible suffix and records its source anchor. Ordinary advancement keeps the full sentence across page and parser breaks. Rebinding preserves the suffix after reflow or advances to the next visible sentence when a media condition hides it. Titles follow SourceToc. Distinguish a silent page, end of book, unavailable data and a superseded request. Check request validity around suspended reads. The cursor holds one bound source at a time. It does not send the book through the media service.

Host tests crossed two image files forward and backward, preserved a section across files, changed sections within a file, checked a hidden paragraph at the 400px breakpoint, rejected an obsolete logical key and interrupted reads, and reconstructed the 32,123-character word including a last-page suffix. Sample 6038955233772879937 bound 1,650 host pages across 136 Gutenberg files. Standard corpus checks passed with the two known W3C SVG limitations. Architecture, instrumentation compilation, 800 selected app and 3,223 shared tests passed. Optimized signed and aligned APK SHA-256 de932da2685758020f572a176aa80814123ad3604b69f7caacbd325ae4e08605 is identical to 2k because no live caller retains the cursor yet. Pixel Test 567–568 verified this digest, existing page continuity in both directions and restoration. No performance tests. The new traversal has only been exercised on the host.

### Stage 3a.2 · larger live cutover required

Stop before wiring the cursor to the existing chapter transport. EpubParserUnitTest's nested TOC fixture has one original file, three markers and two materialized sections, neither at the original path. BookPaginator.findChapterIndexForPage indexes the latter. Original layout can fill a single page across the same boundary. Conversely one original page can cover multiple reader pages. The current Android TtsController.start sends parallel string and offset arrays with a single KEY_CHAPTER_INDEX. TtsPlaybackManager resolves both skip buttons against that array. EpubReaderTts observes completion as a chapter handoff. Passing an original page number or one chapter ID for a cross-file array would misdirect Sync, return and highlights. Sending every sentence as a single Bundle also makes message size grow with the book.

Revise the dependency order before the switch. Bring the rendered range portion of 3b forward. Have both native modes display the exact original layout used for binding and expose source-point lookup for page fragments and vertical lines. Preserve the old pipeline as an oracle until both paths agree. Separate the service session identity from individual sentence coordinates. Have the service request neighbouring sentences by source identity, retain request checks and assemble voice-sized utterances at playback. Wire local and cloud playback, section commands, sleep timer, authored overlays, pauses, dwell, return and notifications together before removing handoffs. No temporary chapter shim. Run the full queued speech matrix including resize and reverse illustration turns at the live switch. Continue with the remaining 3b persistence and progress, 3c search and Stage 4 retirement. Profiling remains deferred until after Stage 4.

### Stage 3b rendering brought forward · original files live

Both Android presentations now lay out original EPUB occurrences, including the same-file three-marker case. The old section materializer remains an explicit test oracle with its own manifest. Direct image spine items retain the original href and have a disk-backed HTML wrapper on cold and warm reads. Converted single documents use their canonical HTML in the reader, library index and listening loader. Structural decoders retain their file order. Extraction version 11, processing 44 and page version 19 reject the former caches. Foreground and worker CSS now use the media environment. Dark mode is part of the layout key.

The on-demand source index binds the paginator's own pages, including memory and Room hits, and refuses an absent or mismatched layout even if a previous map exists. No parallel shadow measurement. RenderedSource maps page fragments and vertical line intervals through the parser origin and visibility runs. A hidden gap remains disjoint. Generated marks have zero authored length. The live reader displays these blocks. The new speech cursor is still a host-only consumer.

**Saved position correction.** Pixel Test 570 exposed a 12-page error on the first War and Peace open. Recent files and progress rows are independent of the processing cache. A numeric section index is not evidence of an original occurrence. Under the saved-data waiver, Android now stores a versioned source-block envelope in the existing optional CFI field, including the numeric triple even for a null CFI. Unwrap only matching records at process restore, ordinary open and library jump history. Unmarked or mismatched saves no longer seed the reader. No bulk rewrite or migration. This format still uses generation 37 quote-adjusted blocks within an original file. Full source-offset persistence is pending. Do not assume existing annotations, external sync clients or previously indexed global search hits have been converted.

**Validation.** Real BookPaginator, Room and vertical flow tests verified the same inline word at 400 px, on warm reopen and at 600 px with an intervening conditional paragraph. Checked page suffixes on the 32,123-character unbroken word, a direct spine image, stale bindings and mixed resume fields. Corpus 7549206855616531203 covered 12 local, 12 Gutenberg and eight W3C examples. All 2,308 measured-layout pages across 201 Gutenberg files bound. The two known W3C SVG examples have no text. Architecture, instrumentation compilation, 802 selected app tests and 3,223 shared tests passed. The successful isolated build used one Gradle worker and a 4 GiB Kotlin daemon after concurrent compilation exhausted the default heap.

Signed aligned production 0.9.5 SHA-256 8f2a2a21c9897c7f1d3f1b24cf8ff76fedfa02c18bb70ebb9e5393e46364059f. Pixel Test 574–584 verified installed bytes, refusal of the unmarked save, new position reopen, fixture page and file traversal in both directions, and War and Peace XXVI from paginated to vertical and back. Restored the original page 172 text and settings. The new layout shows 2,097 pages for this book versus 2,098 before. No performance tests.

**Next.** Bind manual vertical entry and return to actual visible ranges. Carry the source identity separately from the media session and assemble voice-sized utterances on demand. Keep the service cutover and queued speech matrix in 3a. Finish the rest of 3b and 3c before retiring the oracle and queues in Stage 4.

### Stage 3a · vertical line entry and source order

NativeSpeechLine snapshots local visible bounds and immutable text blocks. BookSpeech.onLines selects a whole visible sentence even if only its continuation is showing. Return checks the actual visible suffix. Tests distinguish an empty viewport, stale blocks, superseded lookups and mismatched sources. The service still uses the existing transport pending the switch.

Gutenberg 10814 exposed a real source-order error in files 2 and 3. A parent list item with a trailing note emitted that note before its nested children. Preserve DOM order across the nested list and emit the remainder without a second marker. Reject the old semantic order at processing generation 45. The new synthetic case and the same corpus 704537456660887842 passed with all 2,331 pages in 224 Gutenberg files bound. No fixtures committed from the external corpus.

Architecture, instrumentation compilation, 804 selected app tests and 3,223 shared tests passed. Signed aligned APK de984057e769d08943947831273fa8e06fc061e5e5d45e9de002f37429a4142a. Pixel Test 593–594 verified installed bytes, War and Peace reopen, vertical text and paginated return to the same passage. No performance testing. Address issue #1 before changing the speech transport.

### Stage 3.3 · [issue #1](https://github.com/fpqc/doxa/issues/1) interaction contract

The owner clarified the interaction after debe8dd7. That interim change stops the unwanted jump but also disables ordinary following. Track whether the viewport is following separately from the Sync setting.

- With Sync off, start attached. The viewport follows speech across chunks, pages, spreads and source files. A tap that opens or closes overview leaves this state alone. While attached, the overview tracks the current spoken page too.
- Browsing away by hand detaches the viewport without retargeting or pausing audio. This includes a swipe in overview, a manual page turn, a vertical scroll or a seek away. Distinguish user gestures from programmatic movement. A new chunk, a file transition, a lifecycle event or toggling the controls must never pull a detached reader back.
- Show **Back to Read Aloud** while away. Tapping it locates the current spoken passage and reattaches continuous following. Leave Sync off. Another manual departure detaches again.
- With Sync on, reader navigation can also move speech. Preserve existing controls, pause, retarget and illustration behavior.

Cover both modes, spreads and overview in tests. On Pixel Test, play across a boundary while attached and again with overview open. Browse away, let speech cross several chunks and a file boundary, verify the chosen view stays put, tap return and let speech cross another page without further input. Verify a second detachment. Check the saved reading position while detached. Prior sessions 596 and 599 verified only staying away and one explicit return. They do not prove automatic following after return.

The 3.1 transport and 3.2 book session are live. The 3.3 attachment change passed paginated and vertical checks. Include spreads and lifecycle persistence in the 3.8 matrix. Sync passed the illustration and vertical retarget checks in 3.4.

### Issue #1 · interim behavior at debe8dd7, superseded above

Reproduced in Pixel Test 588. From War and Peace 172, a manual turn to 171 exposed Back to Read Aloud. The next spoken chunk pulled the viewport to 172. Gate paginated follow, vertical follow and rejoin, chapter navigation, automatic locate and lifecycle saves on Sync. Remove the separate asynchronous page jump on file handoff. Background reader speech can advance without saving its own location over the visible reading position. Explicit return remains available.

Architecture, instrumentation compilation, 805 selected app and 3,223 shared tests passed. Corpus 8851778058541026174 bound 1,592 pages in 111 Gutenberg files. Optimized signed aligned 0.9.5 SHA-256 1768a10002ef3cc9d18ea8e4e9eb322a32edbe0ba7a21af511e2b889333bf13b. Pixel Test 595–602 verified digest and repeated the turn. Page 171 remained visible while speech advanced. Explicit return located the later highlighted words on 172. Vertical scrolling also stayed away through advancing speech and returned only on tap. Stopped playback, restored Sync, paginated mode and the original passage. File transition and lifecycle guards were reviewed in code. The full queued speech matrix remains due at the transport switch. No performance testing.

### 3.1 · service transport

The controller sends a local Binder reference with a snapshot of playback units. The command retains its existing request token, metadata and start index. No registry survives a canceled connection. Foreign or missing handles are rejected. This depends on TtsService staying in the application process. The producer still supplies finite lists until 3.2.

Architecture, Android test compilation, debug assembly, 656 selected app tests and 3,223 shared tests passed. A 20,000-unit round trip kept the parcel below 4 KiB. Pixel Test #609 verified the debug install and unchanged production APK. Discarded #610 at the notification prompt. Sessions #611–612 confirmed active playback, successive highlights, overview pause and stop on Source continuity pages.

### 3.2a · assembly, staged

Capture native CFI once per block in a separately keyed page binding. Assemble contiguous visible sentences into engine units at playback start. Keep the sentence identity and display offset with each unit. The index is book-wide even when two files reuse the same CFI. Page entry may trim one unit. The original stream remains intact.

Debug assembly, architecture, instrumentation compilation, 657 selected app and 3,223 shared tests passed. The synthetic four-file test checks the same units across reflow, skips two image files in reverse, changes TOC section within a file, suppresses hidden text and rejects a canceled request. No live reader switch in this substep. Validate on hardware with the service integration.

### 3.2b · live book playback

Page, vertical locator and selected passage starts now prepare the book once per paginator, then apply replacements off Main with request checks. The service publishes the source and section of each unit for native and streamed playback. Book completion bypasses file continuation in foreground and background. Paused Previous updates notification metadata too. Legacy handoff code remains for retirement. This first implementation retains all assembled units during playback. Measure that cost at 3.9. Missing bindings currently reject the start. Exercise long books and imports in 3.8.

Architecture, debug assembly, instrumentation compilation, 658 selected app and 3,223 shared tests passed. Pixel Test #619–621 exposed a stale paused media item and missed follow on closing controls. After correction #622–624 verified a separate debug install, Previous from Harbor (file 4) to Forest (file 3), paused Android metadata, resumed audio and viewport on Forest and automatic advancement to Harbor with matching highlight. Device-native speech only. Illustration dwell and reflow are separate 3.4 checks.

### 3.3 · attached and detached viewport

Keep attachment across opening controls, passage changes and file boundaries. Manual browsing detaches with Sync off. Return reattaches. Vertical highlights and visibility checks now distinguish identical CFIs in different files. Splitting the navigation layers out of the Scaffold callback fixed an ART verifier rejection in the first debug attempt (#625–628).

Architecture, instrumentation compilation, assembly, 658 selected app tests and 3,223 shared tests passed. Pixel Test #629 cold-opened the corrected APK. #630–633 followed into Cloud in overview, then held River through Forest, Harbor and Sunrise. #636 returned from Harbor to Cloud, automatically followed into Forest and detached again. #640–641 uncovered a duplicate vertical highlight. #642–645 checked the correction, vertical manual scroll, return, Sync restoration and paginated opening page. Recheck paired pages and persistence in 3.8. GitHub issue status unchanged.

### 3.4 · Sync, silent pages and overlay source identity

Resolve manual vertical entry through the first visible logical sentence and its engine unit. Retargeting an active session no longer reopens the notification prompt. Disambiguate authored overlay fragments using the projected source in both surfaces. Preserve authored SMIL sequence and timing. On natural completion visit remaining silent spreads while the same request, layout and visible Sync session are active.

Architecture, debug assembly, instrumentation compilation, 659 selected app tests and 3,223 shared tests passed including overlay projection, playback plan, band and session tests. Pixel Test #649–651 checked backward turns across two illustrations and exposed the missing last illustration. #652–654 showed the final illustration after completion and verified forward manual pause and resume. Discarded #656 at a repeated permission prompt. #658–660 verified vertical Harbor → Cliff → Harbor with the corresponding active audio and highlights, then restored paginated opening. Dwell duration covered by virtual clock. Authored audio hardware and mid-playback reflow remain for 3.8.

### 3.5a · position conversion, staged

Map displayed block offsets through their slice origin and visibility runs. Only reading callers may explicitly request a nearby landing for a hidden point. Exact lookup returns no match for hidden text. Preserve illustrated objects and generated punctuation anchors. Accumulate full logical lengths as Long while validating the index. Use the existing 0–100 progress convention including the final-page override.

Debug build, architecture check, Android test compilation, 660 selected app tests and 3,223 shared tests passed. The host test compares a wide and narrow projection, a hidden paragraph, a quoted passage, an illustration and out-of-range inputs. Persistence still uses the original-file block namespace. No disk format or reader behavior change here.

### 3.5b · larger change required before enabling source saves

Stopped at the live persistence boundary under the larger-change rule. No new stored records were enabled. This is a correctness problem for fresh saves even with the old-data migration waiver.

**Evidence.** SourceBindingTest.delayedSaveNeedsTheProjectionThatProducedTheBlock projects the same file at 600 and 300 px. When the second paragraph disappears, native locator (0, 2, 1) remains valid but changes from Target to Decoy! Capturing the authored point with the original projection and restoring it with the new one yields (0, 1, 1) in Target. The test isolates this aliasing. It does not claim an observed corrupt Room write. The debug build, architecture check, Android test compilation, 661 selected app and 3,223 shared tests passed without skips.

**Why the planned converter is insufficient.** EpubPositionWrites retains only the displayed locator and CFI. AppNavigation passes EpubQuoteMigration.store to MainViewModel.saveEpubReadingPosition, which can run later in the per-URI queue. A renderer switch can already have cleared the paginator. In the other direction QuoteOpening currently resolves the position, bookmarks and highlights before either renderer has supplied its actual media environment. Waiting for the paginator inside QuoteOpening would prevent its own creation. Reconstructing the mask from display metrics fails in split screen. BookSpeech and the service also need a coordinated update for an actual change of visible text. An already queued local utterance or prefetched cloud item can refer to hidden content. The existing service start command resets playback.

**Next dependency order**

1. Capture the immutable source and mask identity with each position at the producing surface, including reconfiguration, tab close, pending flush and mode switch. Carry it through the existing ordered save queue without retaining the screen or guessing from a replacement paginator. Preserve the last exact point on unresolved reads.
2. Split opening into a source-only seed and an exact landing against the actual native projection. Gate first writes until that landing, with cancellation for replacement books and newer requests. Add a versioned source namespace to SourceResume and the library-search history seed together. No reuse of the source-block tag. Keep hidden anchors exact when a nearby visible reading landing is needed.
3. Test a delayed save across resize, split-screen entry, immediate exit, tab switch and a cold reopen in each renderer. Verify that a font-only change leaves current audio untouched. Bind a changed mask to an active playback request and invalidate obsolete lookahead without replaying the current sentence.
4. Continue 3.6–3.8, including authored audio, spread following, detached reading position and long-book checks. Only then run 3.9. Keep the old infrastructure through the optimized comparison.

### 3.5b.1 · capture the producing layout

LayoutSources retains the source inputs outside the screen lifetime and serializes access to one recently used document. CapturedPosition converts with those inputs even after the replacement layout resolves the same block to different words. SourceBindingTest exercises both directions across the 400 px breakpoint. The save callback still uses the old format at this boundary. Debug assembly, architecture, instrumentation compilation, 664 selected app tests (including the pending tag tests) and 3,223 shared tests passed, no skips.

### 3.5b.2 · source saves and two-phase restore

SourceResume now verifies a source-text:1 tag with the numeric fields in Room and sync. Open the document first and land against its actual media projection. Capture before handing off to the ordered writer. Invalidate old destinations on replacement, suppress unresolved saves and retain the exact source anchor until the restored spread changes. Library-search history projects the same seed. Keep legacy tagged block reads for earlier native builds.

Debug assembly, architecture, Android test compilation, 664 selected app and 3,223 shared tests passed, no skips. Pixel Test #667 exposed drift in the first attempt. #668–672 checked cold reopen, vertical return within paragraph 28 and switching back. With stable page lookup and a retained exact anchor, #673 kept offset 3324 across portrait block 23, landscape block 33 and portrait block 23. #674 turned the page, kept offset 4699 through blocks 34, 44, 34 and reopened there after process death. The numbered fixture adds ten paragraphs only in landscape. Production unchanged. Still to cover split screen, tab timing, source percentages and live speech projection changes.

### 3.5b.3 · authored progress

Use logical UTF-16 document lengths to build a cumulative LongArray once per layout on demand, independently of page bindings. Persist the percentage against the same point as the resume tag. Show it in either footer once available. Preserve the last-page rule and the previous fallback for missing indices. The first extent request currently visits the source files, a candidate for reuse of the worker manifest in 3.9.

Debug, architecture and Android test compilation passed with 664 selected app and 3,223 shared tests. Pixel Test #675–677 switched books, restored paragraph 34, advanced, immediately exited and reopened at 45. #678–682 changed the chapter from 7 pages to 19 in split screen and restored paragraph 45 on return. #683 reopened at 45 and retained 60.1% through portrait, landscape with ten extra paragraphs, and portrait again. Production unchanged.

### 3.5c · stop before changing speech dispatch

The approved 3.5b save and restore work is integrated. The next step needs more than swapping the service's list on reflow. The previous plan assumed an obsolete follower could be withdrawn after submission. DirectLocalTtsPlayer drains both requests into Android. Its pending deque no longer owns the second request. Stopping the engine or submitting QUEUE_FLUSH would interrupt the first. Ignoring a stale callback prevents a highlight update but cannot prevent the audio. No change to speech dispatch was made.

**Reproduce on the queued Pixel.** In one EPUB spine file give Alpha, Bravo and Charlie separate paragraphs of roughly 120 characters each. Put class tall on Bravo and add `@media (orientation: landscape) { p.tall { display: none } }`. Start device-native speech in portrait at Alpha, rotate during Alpha, stay in landscape and observe each media item. Expect Alpha once, then Charlie. In Test #690 the screenshot showed only Alpha and Charlie while the debug media session was PLAYING Bravo. A later sample alone misses the failure (#688). #685 kept following an ordinary visible paragraph. #695 changed font size from Original to 1.1× and back with Sync off. The local queue advanced in generation 6 from units 0 through 5 in order. The debug engine log also showed units 0 and 1 submitted one millisecond apart in generation 2. These are functional observations. No performance runs. Cloud behavior was inspected only.

**Proposed order when resuming**

1. Preserve exact authored start and end ranges for transient utterances, including suffix starts, splits longer than 2,000 characters and multiple sentences grouped toward 250 characters. BookUtterances currently keeps only the first sentence ID and displayed offsets. One ID can cover several engine requests and a single request can span IDs. A new list index cannot safely stand in for the previous cursor.
2. For conditional boundaries, keep the next unit under Doxa's control until the current utterance ends. Gate dispatch while the new mask resolves, then select the first still-visible successor by source range. Validate reader request, engine generation and book again after suspension. Keep existing lookahead on unconditional text. Test both revealing and hiding a successor, repeated rotations, a hidden current range, completion, pause, reverse skip and navigation during the wait. Do not restart ordinary reflow.
3. Separately fence cloud audio generation, prepared files and Media3 items by projection and source range. Keep the playing item when still applicable. Test delayed and reordered completions with a fake backend. Exercise Sync and detached mode, authored overlays and the illustration fixtures before resuming 3.6 through 3.9. No Stage 4 deletion yet.

### 3.5c.1 · transient speech ranges

BookUtterances records the authored UTF-16 interval for each engine unit and clips it again at a suffix start. Linear text needs just the endpoints. Nonlinear spans retain their clipped source runs for resolving a successor after regrouping. The same logical sentence ID can now identify multiple parts without collapsing their positions. No queue or persistence behavior changed. Tested grouped sentences, a page continuation and a 4,500-character unbroken sentence split at 2,000 and 4,000. Debug assembly, architecture, instrumentation compilation, 665 selected app tests and 3,223 shared tests passed.

### 3.5c.2 · local speech dispatch

Attach distinct source condition programs and outcomes from all files (even silent ones) to the book input. Check them against the actual paginator on the main thread. Only changed outcomes require a new projection. For conditional books submit one local utterance at a time, wait at the boundary, validate session and generation, and locate the next or previous authored interval. The current utterance can finish. Preserve eager native lookahead for unconditional books. The conditional path can add a pause between utterances, to be assessed in 3.9.

Debug build, architecture, Android test compilation, 668 selected app and 3,223 shared tests passed. Tests include regrouping, revealing, hiding, reverse, completion, stale results and an interrupted replacement. Pixel Test #702 repeated #690. Media metadata went directly from Alpha to Charlie and the engine queue contained 128, 106 and 189 characters. Bravo (122 characters) never entered the engine. Landscape highlighted Charlie. Returning to portrait advanced into the next file without replaying Bravo. Sync paused on controls. Production unchanged.

### 3.5c.3 · cloud speech dispatch

Condition changes cancel prefetch, detach successor items and invalidate returned prefetch audio by revision in addition to playback generation. Keep the current Media3 decoder. Route natural and streamed ends and manual skip through the new projection, validating the current item after suspension. Unchanged media outcomes keep the existing playlist and prefetch. No network synthesis was requested. A fake playlist and deferred audio callbacks exercised hidden successors, reordered results and unchanged conditions. Live provider playback remains unverified. Debug assembly, architecture, instrumentation compilation, 669 selected app tests and 3,223 shared tests passed. Next move search and annotations to authored positions.

**3.6a · Search source binding.** Search visible projected text in source order. Keep document-wide occurrence numbers and label each hit by the active TOC section. Rebind by authored offset on projection changes. Non-stream readers retain the previous path. Duplicate and hidden hits across an inline TOC boundary passed. Debug APK, architecture, instrumentation compilation, 670 selected app and 3,223 shared tests passed. Pixel Test #703–705 showed both Cloud hits on page 2 and preview highlighted the second occurrence. Next address slider visibility (#2) and empty preview (#3) separately from source binding.

**3.6b · Issues #2 and #3.** Keep the slider available during EPUB search. Measure its space below the list and place match controls below the search field in overview. Page taps temporarily hide search without requiring a match. A second tap restores the session and a page turn ends it. Debug, architecture, instrumentation compilation, 671 app and 3,223 shared tests passed. Pixel Test #706–711 checked the list, selected duplicate, empty draft, zero results, return and manual turn. The first layout covered the bottom of the page. The revised portrait preview leaves both page edges visible.

### 3.6c · Stop before changing live annotation persistence

The coordinate conversion is separate from the live save lifecycle. The duplicate fixture has two paragraphs saying “Same”. Hiding the first makes the second occupy its previous displayed offset. A saved selection of the first must have no visible target. A selection of the second must move to the first displayed position. Text matching alone cannot disambiguate them.

Wiring conversion directly into the existing callbacks would lose new data even on a fresh install. EpubReaderScreen initializes from QuoteOpening before BookPaginator supplies LayoutSources. Late snapshots can arrive separately. The same mutable list drives rendering, export and whole-list writes. Once highlightsHaveLocalState is true, an empty list represents an intentional clear. The explicit bookmark edit path also bypasses wipe protection. A responsive projection that filters out hidden records could therefore persist their removal on the next visible edit. Keeping those records in the rendering list risks matching a hidden duplicate by quote. EpubQuoteMigration also replaces nested CFI values during translation, and bookmarkLocatorMap can retain block numbers across layout changes.

The change exceeds an offset conversion. Keep live writes unchanged until the following work is reviewed together.

1. Give the open book one authoritative annotation collection. Derive visible sets per projection. Preserve hidden records in export and sync. Apply explicit edits by stable identity, including note and style edits, and distinguish a user deletion from a projection change.
2. Capture new ranges and both bookmark creation paths against the producing layout. Bypass legacy quotation translation for source addresses. Rebuild page and locator lookups on projection changes. Reject late projections after edits, book changes or disposal and drain pending edits before switching.
3. Test delayed snapshots, hidden-only lists, visible deletion with hidden siblings, delete-all, generated-only selections, repeated text, bookmark jumps, tab switching and reopen in both modes. Recheck on the Pixel before 3.7. No legacy migration required for this run.

**Validation.** The isolated source address adapter and JSON round trip passed for a note, bookmark, duplicate, cross-block selection and generated quotation at the endpoint. 672 selected app tests and 3,223 shared tests passed, along with the architecture check, debug assembly and instrumentation compilation. Pixel Test #713 reopened Sync Crossing on page 1. This is a smoke test only. The adapter has no live call sites yet.

**3.6c.1** Apply edits by highlight identity and document-scoped bookmark CFI. Preserve hidden siblings, unchanged authored ranges and explicit deletes. Standalone model only. Debug, architecture, instrumentation compilation, 675 selected app and 3,223 shared tests passed. Pixel Test #714 reopened Sync Crossing.

**3.6c.2** Live book-scoped projection and edit tracking. Preserve stored extent on automatic locator repair. Use captured block addresses in both bookmark paths, bypass quotation translation for tagged records, join edits before switching, and export the full collection. Delayed edits and stale snapshots passed. 677 selected app and 3,223 shared tests, debug assembly, instrumentation compilation and architecture passed. Pixel Test #715–723 created a Harbor highlight and page bookmark, restored both after cold open and switching tabs, opened the highlight in vertical, deleted it there, removed the bookmark paginated and verified both stayed deleted on restart. Next cover generated-only glyphs and projection changes with actual records.

**3.6c.3** Generated glyphs use a zero-width source address validated against projected text. Host tests cover a selected quote, a vanished glyph, two identical paragraphs across a breakpoint, deleting the remaining visible mark, export and restoration. Debug assembly, architecture, instrumentation compilation, 678 selected app and 3,223 shared tests passed. Pixel #724 cold-open smoke check. Continue to logical section navigation.

**3.7a** Resolve TOC destinations to exact source offsets. Use the chosen marker on a shared sheet and in a short vertical viewport. Mid-page boundaries count in both sections. Chapter labels, the drawer and vertical return-to-start use logical markers. Keep native fallbacks for unavailable anchors. 680 selected app and 3,223 shared tests, debug assembly, architecture and instrumentation compilation passed. Pixel #725–734 reproduced Opening after selecting Middle on the old build. Paginated Middle now reads 1/2 then 2/2 across files, with the drawer on Middle, and inline Final reads 1/1. The first vertical pass stayed on Opening because all content fit. Retest #734 confirmed Final without a scroll.

**3.7b** Group speech by marker identity, including two sections with identical titles, and split inline boundaries even within one sentence. Split and unsplit pages produced the same words and ID. 681 selected app and 3,223 shared tests, debug, instrumentation compilation and architecture passed. Pixel #735–739 queued seven units across three sections in vertical, including separate units at the final inline marker. #738 interrupted by the notification permission dialog, dismissed without changing permissions. The inventory correction stands: there is no existing EPUB end-of-chapter timer to migrate. The audiobook minute timer stays separate. No new timer UI in this refactor.

**3.8a** Development seed 5845363312356617250. All 12 library and 12 Gutenberg books passed differential checks. The Gutenberg-only binding check validated 323 original documents and 2,887 pages. Six of eight W3C samples passed. cnt-svg-css and pkg-spine-order-svg both reported emptyText. Review SVG text extraction and direct SVG spine rendering separately before making a renderer backlog decision. A text check alone does not establish a visual failure. 772 selected app tests and 3,223 shared tests passed, plus debug assembly, architecture and instrumentation compilation. No full RC sweep.

**3.8b** Pixel Test #749–753: first-open War and Peace returned to the cover even after final counts. The fresh pager skipped restore so SourceLanding never accepted writes. Arm only a fresh first attachment. Keep the restore fence on every reflow, and let unrelated page count updates leave the save debounce alone. #755 restored the same words on page 1,148 of 2,097 (chapter XXI, 5/7, 55.0%) after force-stop. 681 selected app tests, 3,223 shared, debug, architecture and instrumentation compilation passed. #754 passed all 13 media-overlay device tests on the preceding revision. Discarded interrupted external open #741, used the file picker.

**3.8c** Device #756–774. A two-page spread followed River to Cloud and opening controls with Sync on paused playback. The first test combining a Sync change, resume and formatting showed a pause on Forest. Isolated repeat #761–762 showed playing before and after a 1.1× change with a single queue generation, Forest → Harbor → Sunrise. Restored Original and single page. With Sync off overview followed Harbor into Cliff. With Sync on, reverse across two illustrations resumed Harbor, advanced through Cliff and stopped on the last illustration. Reuse prior Stage 3 checks for detached return, search, vertical retarget and responsive projection. Cloud remains fake-only. No performance sampling in functional checkpoints.

**3.8d · Sync drag regression.** Reopened during optimized validation. The previous illustration test used taps. Actual drags paused the player and left it on the old passage on both builds, with a fresh import on the Pixel 8 and a migrated library on the Pixel 11. No library reset. #802–805 verified the tap versus swipe distinction and restored the original bookmarked chapter. #813–814 reproduced in debug and traced a correct settle followed by an abandoned start. A local function reference compares equal even after composition captures a different speech book. Structural equality kept the callback from before the paginator was ready. Refresh retained Sync callbacks by identity without cancelling the active gesture collector or relaxing request validation. The regression test exercises equal references with different captures and superseded requests.

585 selected app and 3,223 shared tests passed with architecture and debug assembly. Pixel Test #818–821 verified swipes in both directions between text pages, cancelled drag, controls pause, manual wait on an illustration and automatic resumption on swiping back to text. Keep a real drag in future validation. #823 crossed the same illustration in both directions, pausing on the picture and starting at the first words on each side.

### 3.9 · Signed production comparison

Pixel 8 Pro, Test profile only. Retained reference debe8dd7, first candidate a5540bc7, corrected candidate 658bcf0c. The corrected build passed architecture, 1,694 app and 3,223 shared tests, instrumentation compilation, optimized assembly, ARM bridge packaging, signer and 16 KB alignment checks. #825 verified the installed digest. #826–827 retested Sync swipes across text and illustrations in both directions. SHA-256 3ec767d834499a172ba2bf636979d29bf51f240cee2afaf069cbb9de088c9a32. Version 0.9.5-oss (74), local only.

Synthetic 300-section book, same body in one XHTML or 300. Different metadata IDs. Device times in seconds from picker selection to final counts for a fresh import, or from process launch with existing caches to final counts. The number in parentheses is the pagination start-to-ready interval. Peak app PSS is sampled in MiB and may miss short peaks. No frame measurements during preparation. #817 and #828 rejected at the tab limit before pagination, closed only test tabs and retried.

| Structure | Revision | Cold | Reopen | Sampled peak cold / reopen |
| --- | --- | --- | --- | --- |
| Single | debe8dd7 | 7.43 (6.94) | 7.36 (6.58) | 264 / 164 |
| Single | 658bcf0c | 6.94 (6.43) | 7.78 (6.98) | 302 / 182 |
| 300 | debe8dd7 | 13.46 (12.94) | 1.20 (0.43) | 344 / 122 |
| 300 | 658bcf0c | 13.41 (12.61) | 1.25 (0.41) | 354 / 151 |
| Single repeat | 658bcf0c | 7.45 (7.03) | 7.09 (6.28) | 279 / 182 |

The single-file reopen has little benefit on either revision. Verify cache admission and full-list decoding separately before changing partition persistence. These timings cannot distinguish decoding from repagination. Single-file cold elapsed time did not consistently increase. Sampled peaks were higher in both candidate runs. One reference sample is insufficient to establish the size of that difference.

**Settled overview.** War and Peace from cover, 2,097 pages, idle pagination token checked throughout. 80 warmup flings then 4 × 20 recorded with resets and matching return gestures. Thermal status zero. No frames collected during page preparation.

| Pixel session | Janky frames | Batch p99 in ms | App PSS range in MiB |
| --- | --- | --- | --- |
| #779 debe8dd7 | 11 / 4,916 (0.22%) | 12, 12, 14, 14 | 164–170 |
| #792 a5540bc7 | 13 / 4,845 (0.27%) | 14, 14, 14, 13 | 177–225 |
| #840 658bcf0c | 19 / 5,033 (0.38%) | 14, 16, 14, 14 | 202–236 |

**Keep Stage 4 gated.** Both candidates showed higher active memory. The final build's Java heap fluctuated between 76 and 103 MiB versus 50–55 on the reference, graphics 59–75 versus 59, native 30–32 versus 29–30. Same process idle after the final batch measured 148 MiB total with 24 MiB Java heap (#842). These samples show temporary pressure and do not establish a leak. The jank counts are small. Do not claim a statistically reliable slowdown. Before removing the old path, trace allocations during matched reversals and repeat the reference. In particular check ReaderSections.at resolving both current and next markers through LayoutSources.source, which keeps just one indexed source. Alternating files can cause repeated reads and decoding. Confirm the cause before retaining more objects or changing invalidation. Speech projection requires a matching active session and the overview test began after process restart without speech.

**Other workloads.** Reference vs first candidate, median/p95/p99 ms. Twelve ordinary page turns 10/17/20 vs 10/16/21 (11/589 vs 11/591 janky). Vertical swipes 5/13/15 vs 5/13/16 (7/1,620 vs 12/1,575). Sparse playback updates 27/48/53 vs 26/40/44 (64/72 vs 70/78). These samples span different passages. Treat playback updates as a separate profiling task. #781 lacked a ready token and #799 disconnected, both excluded. The final build repeated the overview and functional playback checks only for these interaction workloads. #845 restored the original words and page 172, now shown as 7.7% rather than 7.6% with source progress.

### Stage 4 · Retirement and measurement

**4a.** #847 repeated the 658bcf0c settled workload. 15/4,867 janky frames, p99 14/14/14/13 ms, app PSS 202–217 MiB. Opening a source decoded both cache files twice. Reuse the verified records. Resolve document-start section counts from existing page starts, including leading plates. Consult the projection only for markers inside the document. Debug, architecture, instrumentation compilation, 1,696 app and 3,223 shared tests passed. The local development corpus retained the two known W3C emptyText gaps. #848–849 verified chapter 3 → plate → chapter 4 and back. Measure optimized results after retirement. The old synthetic section constructor is already off in production.

**4b.** Progress and TOC lookups reuse compact document summaries. Reading length and anchor metadata no longer constructs every visibility mask or evicts the actively projected document. Repeated targets and responsive text covered. Debug assembly, architecture, instrumentation compilation, 695 Android unit and 3,223 shared tests passed.

**4c.** Removed the Android parser's legacy splitter and cloned documents. Production already used original files with internal work partitions. The independent shared mobile implementation remains. Warm reopen, nested fragments and original markup checked. Debug assembly, architecture, instrumentation compilation, 694 app and 3,223 shared tests passed.

**4d.** One service stream owns EPUB playback. Removed the closed-book reference, startup collector and both per-renderer continuation chains. Kept completion fencing, trailing illustration dwell and dedicated audiobook handling. Debug, architecture, instrumentation compile, 695 app and 3,223 shared tests passed. Pixel Test #852 verified active playback, pause on the plate, resume at Chapter 4 and the reverse back to Chapter 3.

**4e.** Removed paginator chapter speech construction. Midword page splits, lowercase continuations, resumed chunk boundaries, quote offsets and off-main dispatch now exercise stream code. The audiobook converter remains in service. Debug assembly, architecture, instrumentation compile and focused Android and shared suites passed.

**4f.** Random dev seed 4583326902809441064 caught a repeated word in Gutenberg 73455, source 8. Reproduced red with a three-paragraph cell. Stop after transferring the whole tail. Page cache 20 rejects old fragments, processing generation 45 unchanged. The same 178 documents across 12 Gutenberg books now bind, including all 22 pages of the failing source. Full integrated build and tests passed.

**4g.** Build index prefixes and TOC markers while each verified binding is in hand. Release raw records before layout and revalidate on return. Deleting the mask during suspension must still fail the binding. Tightened three file limits and removed two obsolete exceptions. Android 1,698 including local corpus, shared 3,223, architecture, instrumentation compilation, debug and optimized OSS builds passed. All 12 library and 12 Gutenberg samples passed, six of eight W3C examples yielded text with the two known SVG gaps.

**4h. Pixel 8 Pro, signed a200c6df.** #854 verified the installed digest. Same 2,097-page book, 80 warmup flings, four batches of 20 after final counts and idle queue, thermal status 0. Profile 11 only.

| Process | Janky frames | p99 ms | Active PSS MiB | Idle PSS MiB |
| --- | --- | --- | --- | --- |
| #855 after page-cache rebuild | 18/4,759 (0.38%) | 13, 14, 15, 15 | 236–242 | 213 |
| #856 fresh process, warm cache | 19/4,845 (0.39%) | 15, 16, 14, 14 | 175–185 | 145 |

On warm caches Java heap was 44–62 MiB versus 70–95 in #847. Native heap remained about 30 MiB. The process that rebuilt the cache retained 58–59 MiB native along with more code and private memory. These samples show lower warm PSS, no demonstrated frame-time improvement and remaining pressure after rebuilding. They do not establish a leak or attribute savings to a single change.

| Structure | Cold seconds (pagination) | Reopen seconds (pagination) | Sampled peak MiB |
| --- | --- | --- | --- |
| #859 single file | 6.93 (6.46) | 6.57 (5.80) | 277 / 164 |
| #860 300 files | 13.27 (12.77) | 1.22 (0.44) | 383 / 155 |

The many-file cold peak exceeded 354 MiB in Stage 3. Repeat in matched processes before attributing the difference. Profile transient worker memory, retained native resources after cache rebuild and the cost of decoding large single-file page lists. Avoid changing the partition budget based on a single peak.

**4i.** #865 frames 95–97 showed Chapter 4, the opening of Chapter 3, then Chapter 4 again. Media-item text and offsets can arrive before the service source index. Send the active book-stream text with its source, CFI and offset, and follow only a complete service position. Keep ordinary media and audiobook handling unchanged. Debug #868 and #870 showed clean landings both ways. #869 excluded for incorrect gestures. Architecture, instrumentation compile, debug and optimized builds, 1,699 Android and 3,223 shared tests passed.

**Stage 4 closeout.** Pixel Test #877 installed signed optimized c78551c3, SHA-256 3b665840ae61076c0c841085a6970b0e6e93bd6c848ad299a3516f0f2855e9bc. The recording showed Chapter 4 → plate → Chapter 3 last text → plate → Chapter 4 without a wrong-page frame. #879 restored War and Peace p172. Performance samples above precede the final controller correction. Against 1e2baa5a the Android production delta is +215/−927 (−712 net) and tests +224/−140 (+84 net), excluding build configuration and docs. The native reader uses original documents, internal partitions, TOC markers, and one service speech stream. Physical file indexes remain for page storage, authored overlays and locator compatibility. Keep display estimates for pending projections and formats without a matching source spine. Separate audiobook, PDF and shared mobile processing remain independent. Next review source organization before resuming host decomposition.

### Source organization · 1. Shorter source roots

The default Android build includes app and shared. Android consumes commonMain, mobileMain and readerJvmMain. Host tests include commonTest and mobileTest. Desktop is opt-in. Retain Apple, desktop, Skia and native interop source sets for their consumers. The app uses app/src/<variant>/kotlin. Each Kotlin root now starts at the feature directory, omitting the common package prefix. Keep generated Kotlin under build and Java tooling under buildTools.

Moved 2,061 Kotlin files with packages unchanged. Updated source-contract tests, size limits, logical-map guard, PDF tools and artwork generator. Gradle 9.3.1 debug assembly, instrumentation compilation, architecture, 1,697 app and 3,223 shared tests passed. The two local corpus runners are outside this checkout.

Before host extraction trace large single-file warm reopen. Measure cache admission, hits, bytes, decoding, index rebuilds and layout calls separately from first readable page and final counts at the beginning, middle and end. If full-list decoding dominates, separate compact page metadata from independently loadable groups with stable source coordinates.

### Doxa package checkpoint

Kotlin, Android namespaces, component declarations, native symbols, rules and tooling now use `io.github.fpqc.doxa`. Production and debug install IDs are unchanged. Keep legacy activity aliases, the ten-name WorkManager adapter, remembered media service mapping, explicit serialized block tags and existing external protocol strings across updates. Retain platform bundle identities and upstream attribution.

Gradle 9.3.1 passed architecture, debug, instrumentation compilation, 1,700 app and 3,223 shared tests and optimized release. Pixel Test queue #880–881 verified the signed in-place update, installed digest and old activity alias. War and Peace reopened at the identical chapter XXVI page 6/7 (7.7%). Desktop and iOS were not built.

### Windows and Android build checkpoint

The 9.3.1 warning audit flagged SDK 37 support, five Android compatibility flags, dependency constraints, artifact registration and the Java installation option. Use the checksum-pinned Gradle 9.9.4 wrapper with AGP 9.5.3, Kotlin 2.5.0, KSP 2.3.16 and Kover 0.9.11. Keep explicit source sets. Windows uses cargo.exe and NDK clang.exe with the selected ABI target. The first combined build exhausted the 2 GiB compiler heap generating TtsOverlayControls. Kotlin now has its own 4 GiB limit. Use --max-workers=2 for combined validation.

Verified architecture, 1,700 Android and 3,223 shared tests with zero skips, instrumentation compilation, debug and optimized OSS builds, and a cached offline repeat. All four debug and both release Office binaries matched stripped Cargo outputs. Pixel Test #882–883 confirmed the signed update, APK hash, page turns and cold restore at chapter XXVI 6/7. Kover still calls Configuration.setVisible, deprecated for Gradle 11. Windows cannot validate the iOS targets or their test report workaround. Existing Kotlin source and Compose warnings remain separate. No performance conclusions from these checks.

### First reopen of a large source

Debug Pixel Test #892–894 showed 485 measured pages saved, rejected as stale on first reopen and decoded on the second. Layout alone took 13.05 s on the first debug reopen. The extractor retains derived plain text during import and drops it from persisted metadata while preserving length. Use the lightweight hash value for nonempty file-backed HTML without inline markup in both the worker and reader. Keep file CRC, length, paths, text count and all layout/version checks. Existing warm keys still work. No new schema or split page store is warranted by this trace.

Signed Pixel Test #897 versus #899, identical 1,078,208-byte XHTML with distinct fixture identities. Cold import through readiness 6.268 vs 3.891 s. First process reopen 6.073 vs 1.263 s including 5.299 vs 0.501 s pagination. One pair, variable cold conditions. #901 and #904 reopened at 50.6% and 100% in 1.294 and 1.218 s, pixel-identical before/after each restart. These are final counts and drained queue, not first paint. No isolated decoder/index timings or frame benchmark. Earlier failed picker sessions excluded. Architecture, debug and optimized builds, both packaged ARM libraries and 1,702 app + 3,223 shared tests passed.

The first post-stream extraction moved TOC row fallback and destination lookup out of the host. Keep overview return state, scroll execution, composition and history writes with the UI. Validate missing targets, shared-page markers and both native presentations.

### Sentence experiment history before integration

Host extraction paused on experiment/sentence-boundaries at 1d57add8. See [offline results and setup](../../../tools/scripts/sentence_probe/README.md). Pixel Test #907 and #911–914 validated the current splitter and measured a test-only CPU model. The speech-rule veto led the weighted English challenge, with no advantage over plain ICU on two independent fiction texts. No neural runtime or models were bundled in Doxa.

**English veto experiment 80f237c6, test sources only.** Pixel Test #916 and #917 and desktop ICU4J yielded zero extra and four missed splits on the 64 development passages. Across 563 labeled GUM paragraphs, extra/missed fell from 32/65 to 31/47. The six-worker EPUB sweep finished 17,987 inventory books in 193.5 s plus 16 supplementary fixtures separately. See [method and limitations](../../../tools/scripts/sentence_probe/README.md#english-context-veto). Doxa later integrated the Kotlin rules and resumed TOC extraction.

## Android reading surface retirement · decision and validation

Baseline 1271e796 on Doxa supersedes earlier instructions to decompose or improve the browser paths. Freeze the remaining search extraction here. Phases five through eight isolated browser capture, lifetime, turns and exit. Removing those dependencies first avoids splitting them again across search, navigation, speech and overlays. Keep the optimized render callback outside Scaffold, book identity, local pager reads and UI-thread save ordering. Keep shared renderer work easy to merge.

### Compatibility review before removal

- MainViewModel persists PAGINATED or VERTICAL_SCROLL independently of reader_native_vertical_renderer. Preserve both enum values and pagination direction. Ignore the obsolete engine flag even when false. The shared mobile overflow also serves SharedMobileEpubReader, which still selects two vertical engines. Remove that choice only for the Android host.
- Keep chapter identity, generation 37 durable offsets, quotation migration, LocatorConverter, EpubHighlightAnchorResolver, selection ranges, note IDs and the same-chapter CFI retention rule. Preserve native reopening and tab flush. The owner waived migration of browser bookmarks and positions. Do not add CFI-only recovery or rewrite old records. Never reinterpret a DOM path as a native block number or rewrite the library in bulk.
- ChapterWebView renders publisher markup in Chromium. HtmlParser builds semantic blocks including ruby, tables, SVG and math placeholders. Grid/flex, floats, unusual selectors, positioned fixed-layout spreads, complex table widths, bidirectional or vertical text and SVG styling may reflow, overlap or clip differently. Loss of readable text, a link target, an equation or an embedded media control is a functionality issue. Different line breaks and spacing are fidelity differences. Test content independently of successful import. Browser media controls for arbitrary audio/video tags are a risk distinct from narrated SMIL overlays. Publication scripting was already disabled.
- Preserve MathMLRenderer and its own WebView, assets and provider handling for MathJax SVG generation in Markdown import, book processing and pagination. Provider failure or unsupported math can lose equations even when native reading works. Imported text, office, comic and PDF entry points stay unchanged. Preserve other platforms' readers and localization.
- EpubChapterState currently builds a browser payload even for native vertical. The native start uses BookPaginator.getTtsChunksForChapter plus a visible offset override. The HTML counts guard a partial DOM queue continuation in handleVerticalAutoAdvance. Verify every selection start, chapter handoff and request cancellation before removing the count. Preserve semantic HTML parsing, source paths, replacement rules, chapter speech queues and search indexing.

### Reviewable checkpoints

1–2. Retain the two saved modes and simplify transitions. The engine flag is ignored. With legacy migration waived, ship the menu and surface change together. Remove the unreachable Android chapter surface, bridges, JavaScript, view lifecycle and provider UI. Retain independent native tests for shared behavior. Drop obsolete size entries alongside deleted files.
3. Remove DOM speech extraction, partial loads, HTML virtualization and associated state. Verify whole-chapter speech, boundary advances, Sync, media overlay and interruption.
4. Collapse browser branches in position, history, bookmarks, overlays, search, exit and input. Remove obsolete resources and tests, audit remaining dependencies and report actual production and test deltas against 1271e796.
5. Resume native search interruption, return and motion checks, then cross-chapter Read Aloud Previous before further host extraction. Reassess native navigation and overlay ownership using the smaller host.

Each implementation checkpoint requires architecture, retained app and shared tests, signed optimized production assembly, alignment and queued Pixel Test validation before commit. Compare cold book preparation separately from process restart and warm reopen. Use the same long book and cover, 80 warmup then 80 measured overview swipes, thermal state, p99, jank and PSS. Check rapid reversal, mode cycles and settled memory. Never count interrupted samples. Record actual coverage and pending risks below.

### Surface and mode checkpoint

Baseline Pixel Test 335 on 1271e796, War and Peace from cover, 80 warmup plus 80 measured flings, 10/5055 janky frames, p99 15/14/12/13 ms, PSS 172–198 MiB, thermal status zero. At chapter XXVI session 337 measured one WebView and 260 MiB app PSS. Session 341 confirmed the old mode reopened. The owner waived legacy browser position and bookmark migration so there is no new migration state.

Removed the Android reading document, bridge implementations, browser font injection, provider UI and separate engine preference. Retained native font sibling expansion, annotation repair, MathJax and other platforms' mode choices. Reviewed the removed cases against baseline XML. The viewport persistence test succeeds the browser scroll callback check. Architecture, 642 selected app and 3,220 shared tests, optimized OSS assembly, ABI, signer and alignment passed. Session 344 verified the installed digest, native vertical reopening and paginated page 172 of 2098 at the same passage. Both modes had zero WebViews. These samples are not a memory scaling comparison. Next remove speech and input adapters, then the remaining browser navigation and chapter payloads.

### Speech and gestures checkpoint

Native selection, Sync and regular playback all request the whole chapter and override only its first spoken fragment. Page and vertical starts use the paginator. Vertical chapter chaining still uses LocatorConverter's semantic blocks with replacement rules and skips silent chapters. Removed DOM extraction, continuation by injected count, the second chapter HTML load, gesture bridge, InteractiveWebView, browser narration band, speech visibility script and redundant JavaScript autoscroll. Retain request validation after suspension and use the native visible range to return to speech.

Architecture, optimized production assembly, 632 app and 3,220 shared tests, alignment and signer passed. Pixel Test 345–347 verified vertical speech and highlight, manual scroll retargeting from Nonsense to Prince Andrew, pause on controls, and paginated playback and highlight on page 172. Session ended with playback stopped. Remove remaining unreferenced loader types with their navigation callers next.

### Navigation and chapter checkpoint

Retired browser position queries, chapter payloads, partial DOM search windows, browser history and exit paths, browser settings and edge turns. Search keeps per-chapter occurrences and context, including generated quotation text. Drawer image targets use native anchors. Musician controls use native scrolling. Removed obsolete translations and their baseline entries. The i18n check reported no new issues (19 errors and 421 warnings in the existing baseline). Architecture, 568 selected app tests and 3,220 shared tests passed with a signed aligned optimized APK containing both Office ABIs.

Baseline Pixel Test session 355 used the file picker for a new million-word book, then two warm library reopens. First observed settled screenshots at 1.820/1.555/1.836 s include input, ADB and capture. Discarded interrupted intent sessions 349, 351 and 352. Sessions 357–359 verified the replacement APK digest, War and Peace page 172 through vertical and back, zero WebViews, 175 doctor results, second occurrence highlighted on page 92 and Back to 172. Next remove synthetic scroll metrics. The native page callback supplies page indices as pixels and a viewport height of one, which makes quarter-screen volume scrolling round to zero.

### Native input checkpoint

Removed synthetic browser scroll dimensions and chapter edge commands. Volume steps now use a quarter of the measured native list height. Simplified line-height conversion naming and retained the stored CFI field without a renderer-specific argument name. Architecture, 639 app tests including MainViewModel and repository writes, 3,220 shared tests, Android instrumentation compilation and aligned signed production assembly passed. Pixel Test sessions 361–364 showed vertical autoscroll advancing and stopping, then page 172. Sessions 365–366 confirmed the installed digest, a forward step from vertical 119 to 120 and an inverse step to the original passage. Restored volume scrolling off. One remaining audit pass will drop test-only Android adapters for chapter advance and legacy highlight creation. Keep shared text repair and the other platforms' controls.

## Android reader after retirement

The Android host has one content pipeline and two presentations. Paginated includes left-to-right and right-to-left page order. Vertical uses a continuous list. Both use the same semantic source. Earlier WebView phases below are historical validation records.

```mermaid
flowchart TD
    Open[Open book or converted document] --> Host[Book-scoped EPUB host]
    Host --> Prep[BookPaginator and semantic chapter cache]
    Prep --> Page[Paginated spreads and overview]
    Prep --> Scroll[Vertical list and visible text ranges]
    Page --> Position[Chapter, block and character offset]
    Scroll --> Position
    Position --> Save[Position writes, bookmarks and history]
    Position --> Speech[Read Aloud and Sync]
    Search[Search session and match context] --> Prep
    Prep --> Notes[Selection, annotations and media overlay anchors]
    Math[Isolated MathJax typesetting] --> Prep
    Markdown[Markdown import] --> Math
    Background[Background book processing] --> Math
```

### Implementation notes

- Use RenderMode for presentation and the existing direction setting for page order. No engine setting, provider gate, browser document, JS callback or asynchronous DOM position query participates in Android reading.
- Native vertical reads flow blocks from BookPaginator. It does not need a second parsed document, a serialized head, placeholder heights, a prefix of injected body nodes or a second chapter counter. Keep shared parsing and chunking code needed by other platforms. Speech queues are per chapter, independent of display windows. Revalidate the active speech request after suspending work.
- Search scans publisher HTML in bounded text windows, retaining the whole-chapter occurrence and match context. Quotation-bearing chapters can use the displayed paragraphs. Image navigation uses the source, element ID and ordinal. Keep the shared result model compatible with other consumers.
- PDF, comics, audiobooks, importers and reflow routes retain their existing engines. Keep semantic CFI conversion, same-chapter retention, highlight indexing and quotation offsets. Browser-only positions and bookmarks have no migration guarantee.
- The Android WebView dependency remaining in MathMLRenderer is isolated from reading. Its template, MathJax, script escaping and provider handling are required for typesetting. The shared mobile reader and platform-specific localization sources still need their own vertical choices. Retain these when bringing in upstream parser or pagination improvements.

### Next work

1. Native search redesign and extraction are complete. Keep display and interruption checks in the regression matrix.
2. Implement Previous as stream traversal in the speech step above.
3. Re-evaluate host decomposition against the remaining native code. Keep position capture with saves, then separate chapter navigation and overlays where useful. Preserve hot reads at the pager and the render callback outside Scaffold. Keep menu redesign and any later Sync Play retirement in their existing order.

### Retirement results against 1271e796

Removed the last test-only Android highlight adapter and chapter-advance option. The chapter index tests now exercise text-only repair directly. Android autoscroll tests check the absence of the obsolete switch and its help. Pixel Test 367 and 368 verified selection affordances in both modes and a vertical library reopen. Final production source reduction is 12,968 lines (7,281 Kotlin, 5,663 JavaScript, 24 XML). The separate test reduction is 3,091 Kotlin lines including instrumentation. These are deletions minus additions in app and shared source trees. Exclude documentation, build configuration and script baselines.

Final optimized OSS 0.9.5 production ID, signer, ARM bridge libraries and alignment verified. Architecture, 639 selected app tests and 3,220 shared Android host tests passed. Compiled Android instrumentation without executing it. Pixel Test 369 and 378 verified installed digest 9520be1e000300a8f96886a61dab0bfddc67b44d7c34d2d02610c1bc56689c00. All physical checks used the shared queue.

| War and Peace, 80 measured overview flings from cover | Janky frames | p99 per batch (ms) | App PSS (MiB) |
| --- | --- | --- | --- |
| Before, 335 | 10/5055 | 15/14/12/13 | 172-198 |
| After, 370 | 18/4863 | 15/15/14/13 | 169-191 |
| After, 371, still warm | 14/5058 | 14/13/14/14 | 158-205 |
| Before, 377, original APK reinstalled | 16/4997 | 14/14/13/14 | 162-203 |

Thermal status zero. Each fresh run used 80 warmup swipes. The first difference in jank did not separate consistently on repetition. No evidence of a speedup. Return thumbnail restored page 173. Session 375 interrupted alternating flings on the longer book. No sustained growth observed over these short samples.

Session 373 repeated 355 with a fresh copy of the million-word 160-chapter fixture. The first settled page was observed by 1.878 s on import and 1.577/1.654 s on library reopens. Differences from baseline were below screenshot cadence. These are coarse first-page observations including picker, input, transfer and capture, not isolated pagination timings. Cold and second reopen PSS were 297 and 202 MiB compared with 272 and 199 before. Session 374 returned to the same first passage through three vertical/paged cycles. Vertical PSS sampled 361/319/213 MiB and paged 220/217/230, then 220 settled in 375. Zero WebViews. Keep monitoring transient loading peaks. This is not a leak test or a whole-book timing.

Sessions 379-384 checked a two-chapter EPUB with MathML, language-sensitive quotations, an internal link and a footnote. The equation and note appeared in both modes, the link reached chapter two in pagination and the app reported one WebView after MathJax initialization. Native vertical math fills the width while pagination uses a smaller equation, an existing difference in RenderNativeMathBlock. Returned to War and Peace page 172 in pagination with playback inactive.

Coverage limits include full format and publisher layout matrices, live SMIL audio, remote metadata sync, exhaustive bookmark and annotation edits, Markdown and background math on hardware, and extended memory profiling. Retain those checks for representative books and future upstream updates. Browser positions and bookmarks were explicitly excluded from migration.

## Native search after retirement · cold jumps

Reproduced four empty frames on the second of three doctor jumps in War and Peace on 9cb95ffe (Pixel Test 386, verified signed production build). Attempt 388 still showed four despite checking the middle of the viewport, so discarded that change. Session 390 retained lazy indices and weights while omitting synthetic gaps and placeholder loads inside the active jump. No empty frames in 234 samples (504 x 1122, central rows 185 to 985, below 0.7% bright pixels). Large frame differences spanned 282/251/285 ms, compared with 275/250/290 ms before. Includes results dismissal on the first selection, excludes input latency. Session 391 verified rapid reversal, drag interruption and Back to XXVI page 172. The drag label still reports page 1 in vertical as it did before retirement. Use the live native location next.

Architecture, Android instrumentation compilation, 641 selected app tests, 3,220 shared tests and optimized production assembly passed. Verified ABI, alignment, signer and installed hash. Retain the 250 ms spec. Next move preview, interruption and return ownership into the search session, including fast repeated Back and automatic library selections.

## Native search · preview and return

The session now owns focus, automatic library selection for one submission, full-screen preview entry, interruption and return. Book-scoped effects listen for pager drags and settled turns. The host supplies real motion, focus dismissal and chrome. A second Back may show the list before the pager reaches the origin. Closing that list keeps the single return alive. Replacing the result, opening another search and disposing the book cancel it. Vertical search uses the current vertical page after dragging.

Pixel Test 392 on 6758d4d7 went from 172 to doctor 2/175 on 92 and rapid triple Back stopped between spreads at 96. Restored by thumbnail in 393. Signed production session 394 repeated those inputs and returned squarely to 172. Session 395 retained the highlight in full-screen reading, resumed without the keyboard and returned to 172 after collapse and immediate Back. Device-clock input brackets and timestamped frames give 412-537 ms from Enter to first rows, 26-150 ms from selection to first moving frame and 1.90-2.03 s to settled page, including about 1.88 s of deliberate long-distance motion. These are bounds for one recorded run, not averages.

Session 396 repeated the three vertical jumps without an empty reading area in 239 frames. Drag showed page 45 instead of 1. Discard session 398 after Back left the app. Verified production again in 399. Sessions 400-402 on two-page RTL moved the selected occurrence from right to left on pages 177-178 without moving the spread. Tapping inside a page opened and resumed the preview. Done cleared the mark. Sessions 403-404 verified one-result disabled arrows and restored single-page LTR page 172 with an identical reading crop. Architecture, 645 selected app and 3,220 shared tests, instrumentation compilation and optimized signed production assembly passed.

Next check the spread gutter separately from inside-page taps. Check live library entry, accessibility and large text, reduced motion and e-ink, second-book cancellation and matching return after a spread change. Switching layouts outside search appeared to move XXVI to XXV during session 397. Reproduce from a settled layout before attributing this to search. Keep cross-chapter Previous after search.

## Native search · spread center

Session 405 reproduced a dead center tap at x=504 on the 1008 px display. The old inter-page spacing had no handler. Give the same width to a spacer that routes a stationary tap through the controls path only during reading. The overview retains its own selection layer. Layout change from settled page 172 preserved the same passage on 347-348, so the earlier 397 observation needs a separate cold-layout check.

Production Pixel Test sessions 406-408 verified exact-center controls, swipe from the gutter in both directions, RTL doctor 2/175 on spread 177-178, enter and resume from the center with the highlight intact, rapid Back to 347-348 and restoration of single-page LTR. The leading line of the spread mapped to single page 171. Advanced once to restore 172. Session 409 verified the installed digest and an identical final reading crop. War and Peace cover, 80 warmup then 80 measured flings, 20/5020 janky (0.40%), p99 15/14/15/15 ms, PSS 187-200 MiB, thermal status zero. Slightly above 370 and 371 on jank count, similar tails. Only the two-page branch creates the new target.

Architecture, 645 app and 3,220 shared tests, optimized assembly, both ARM libraries, alignment and signer passed. Compiled the new Compose gesture test. The Pixel exercised the gestures on the signed build. Next validate accessibility and entry points before calling the matrix complete.

## Native search · library history

Sessions 410-414 exposed a separate origin issue. Library inside-files selected doctor 48/175 on page 676. Resubmitting the same text correctly stayed on the list, but the history shortcut returned to the heading of XXVI instead of its sixth page. The library stores structured coordinates alongside a publication CFI, while history decodes native coordinates from entries tagged android-locator. Convert complete valid origins via the same quotation offset restoration as a book open before seeding history. Preserve chapter and CFI fallback for incomplete records. No changes to the stored data, shared history or PDF.

Signed production Pixel Test 417 verified the installed digest. Sessions 421-422 repeated the same library hit and manual submission. The history shortcut returned to 172 with a pixel-identical reading crop. Tests also cover vertical landing and missing or invalid offsets. Architecture, Android instrumentation compilation, 650 selected app tests including library deep links, 3,220 shared tests, optimized production assembly, alignment, ARM libraries and signer passed. Next finish display and interruption acceptance checks.

## Native search display and interruption

Pixel Test 423 on the signed c1460a91 APK showed readable result rows and stacked controls at 145% system text size. Restoring 100% during a match recreated the reader and lost the active search. Reproduce with a normal in-book launch and a library hit before changing persistence. Resolve the selected occurrence from the new layout and avoid replaying a library launch or saving an entire result list.

Sessions 424-429 checked Doxa's e-ink setting on the Pixel OLED. A single match for "Germans have taught" highlighted the passage, disabled both arrows and stayed on page 172 after Done cleared it. Restored library search options, normal display and War and Peace XXVI 6/7. The final crop below row 140 was pixel-identical to the original.

The session test holds an old library query through cancellation until another book selects the second hit for the same text. The closed session stays empty and cannot request a preview. This exercises disposal at the session boundary. Live switching during a pending query, TalkBack and system-disabled animations still need hardware checks. Reduced motion has host coverage. Architecture, instrumentation compilation, 651 selected app tests and 3,220 shared Android host tests passed. Optimized production APK unchanged from c1460a91.

## Native search completion

Save active search inputs, scroll position, native origin and chapter-relative occurrence. Requery once the new paginator is available. Do not save a bitmap or result list. Tests change the global match ordinal and reject another book. A missing occurrence leaves the list available.

Pixel Test 433-439 verified the optimized installed hash. At 145% and 100% system scale the same highlighted doctor 1/175 was on pages 90 and 53 respectively. Back from the large-text origin returned to the page containing its first line (171). Starting at 172 in normal text, changing to large and back, then rapid triple Back returned to 172. Accessibility nodes exposed search labels, ordinal and navigation. Brought Doxa forward over TalkBack training, saw focus on the page and close control, and advanced to 2/175. Spoken output was not captured. Restored both accessibility settings and system font scale. Submitted doctor and immediately opened sync-contrast via notification handoff. Harbor had no stale results. The delayed host test covers the exact race. E-ink and host motion coverage stand. Device-global animation settings were left unchanged.

Architecture, 652 selected app tests, 3,220 shared tests, instrumentation compilation, optimized assembly, signing, alignment and both ARM libraries passed. Next use the same fixture to check Read Aloud Previous across illustration chapters.

## Quotation migration · boundary mapping

Generation 37 is the durable coordinate space. QuotationOffsets maps two semantic layouts through their common source text, counting only parser-tagged generated spans and chapter separators. Starts follow inserted marks and exclusive ends precede them. Keep unknown paths and mismatched text out of migration. LocatorConverter rejects a known incompatible generation even before the paginator resets the cache. No output change yet.

All 650 selected app tests and shared Android host suite, architecture, optimized assembly, ABI and alignment passed. Pixel Test session 76 opened chapter XVI at 70.5%. Session 75 established the previous release's cold-process and warm reopen reference. The isolated host workload samples White Heat, Arc 7, Accel World 28, SAO 29 and nested French/Japanese markup. The next checkpoint wires the adapter to book open and serialized saves together with the first changed layout.

## Quotation step 2 · native defaults and persistence

Processing 38 enables bare q at user-agent priority. The host builds an off-main-thread map only for candidate chapters as saved anchors are needed. It reads and writes generation 37 coordinates so synced records keep the same meaning across upgrades. Both layouts use the same HTML, replacement rules and CSS. The per-book cache holds boundaries, not paragraph text. DOM-only paths and unmappable anchors remain unchanged. The native searcher consults displayed blocks for affected chapters. The integration tests cover two opens, saved range round-trip, author suppression and selection, search and speech crossing an inserted mark. No WebView engine changes.

653 selected app tests plus one local workload, shared host tests, architecture, optimized assembly, ABI and alignment passed. Pixel Test 77–79 opened and restored 1475 exactly. Process-cold and two warm page sightings were 1.74/1.74/1.93 seconds vs 1.33/2.14/1.90 in session 75, including capture time. The 80 warmup and 80 measured flings produced 23/4827 janky frames (p99 13/15/14/15 ms), vs 45/4898 (18/16/17/16 ms) on the prior APK in 80–81. A hitch near repeated touch entry remains under investigation. Both versions wait two frame callbacks before the first fling delta. Check motion separately from presentation deadlines.

Discard wall timings taken alongside R8. Alternating legacy and current in one idle JVM, 10 warm median parse/paginate ms for White Heat 27/41 to 20/39, Arc 7 1.7/3.6 to 1.8/3.5, Accel World 11/16 to 12/17, SAO 12/23 to 12/19, explicit nested fixture 3.7/2.1 to 3.5/1.8. Corresponding parser allocations were stable within 0.1 MB. Next extend the existing depth tracker with cascaded pairs and rerun the same cases.

## Quotation step 3 · CSS pairs

Processing 39 passes parsed pairs through block, inline and pseudo styles to the existing depth counter. Empty pairs suppress marks while preserving depth. The deepest supplied pair repeats. Tests exposed and now cover root to paragraph inheritance, explicit inheritance, auto, none and mixed levels. The next checkpoint can resolve auto only at generated content, keeping the normal text walk free of language lookups.

655 selected app tests plus local workload, shared tests, architecture and optimized APK checks passed. Pixel Test 82–84 reopened in 1.73/1.75/1.70 seconds, then 20/4961 janky, p99 15/14/15/15 ms. Page 17 and original 1475 matched exactly. Alternating warm legacy/current parses in ms for White Heat, Arc 7, Accel, SAO and the depth fixture measured 27.7/23.5, 1.6/1.6, 12.0/12.2, 12.9/12.2 and 3.5/3.6. Within-run allocated bytes rounded to identical tenths of MB.

## Quotation step 4 · automatic language

Processing 40 uses the nearest xml:lang or lang, then package language, then English fallback. French uses nonbreaking inner spaces, German uses low opening marks and Japanese uses corner brackets. Explicit pairs win. Language tables are shared and lookup results are cached per parse. The worker, locator read, migration and both native readers receive the book language. Only generated text needs language resolution.

657 selected tests and a local comparison, shared Android tests, architecture and optimized APK checks passed. The paired run on the same five samples recorded 20.7/19.8, 1.9/1.7, 11.8/11.8, 12.8/12.8 and 3.7/3.6 ms median parser time with equivalent allocation at 0.1 MB resolution. Pixel Test 85–87 opened in 1.78/1.69/0.97 seconds. Warm 23/4910 janky with p99 14/14/15/15 ms, returning to page 1475 exactly. The remaining change is a WebView speech range fallback scoped to generated marks.

## Quotation step 5 · WebView speech

Try the exact DOM range first. On a miss, account for generated marks at the corresponding element edges without changing the text nodes. At a shared edge the preceding quotation closes first. The fallback handles computed author pairs and multilingual punctuation. Keep it local to speech matching for the remaining life of WebView.

All 657 selected tests, 3220 shared Android host tests, architecture, optimized assembly and APK integrity passed. Run `node --test tools/scripts/epub_quote_ranges.test.cjs` for the three behavioral groups. Seven headless Chromium DOM fixtures passed, including real CSS pseudo-elements, nesting and literal punctuation. Pixel Test sessions 88–90 verified readercheck 767db0bf487f1281d82e8fc8d26049024ec12f14a27e87bf14fe6c35e61c2a4e, identical WebView close/reopen and paginated restoration. No audio was recorded. Review stored text validation in the highlight resolver before closing migration.

## Quotation validation · highlight restoration

The anchor resolver validates selected words as well as endpoints. Translate textQuote and older text-only highlights using the tagged fragments inside the selection. Preserve unverified text and explicit outer marks for matching. Test the resolver and the reverse conversion across a closing mark and multiple blocks. No change to layout or the cache generation.

658 selected app tests including all 556 baseline tests, 3,220 shared Android host tests, architecture, three Node groups and optimized 0.9.4 assembly, ABI and alignment checks passed. Pixel Test sessions 91–97 verified the isolated APK and restored War and Peace page 1475. Repeated library tap to matching screenshot after process restart took 1.809/1.779/1.770 seconds on booksafe and 1.792/1.895/1.780 on qanchor. Warm reopens took 1.753/1.756 and 0.930/1.639. These include capture overhead. Quote selection and speech matching were exercised in fixtures, with no live narrated quote test on the phone.

Follow up on overview motion independently. Twenty scripted swipes in about 9.38 seconds put each new touch about 470 ms apart. Compare page displacement at touch-down and on release with a single uninterrupted fling before changing physics. Frame timing alone cannot detect a stationary page drawn on time.

## Overview interruption timing

The old coast and fling waited for one callback to start a clock and another to move. Pixel Test session 98 tracked preview gaps in a half-size recording. Seven of nine re-grabs had stationary release samples, the other two had 24–27 ms capture gaps. A first-callback fix alone still left four stationary releases in session 100. The pager now moves on UP within its scroll mutation and advances again on the first callback using the display interval. Subsequent steps use actual timestamps. Preserve the tap coast and original destination.

Sessions 103–104 showed continuous release motion in nine repeated forward interruptions and nine mixed interruptions including reversal. Occasional uneven drag samples remain before UP. Session 105 settled after 80 warm-ups, 20/5009 janky frames, p99 14/14/15/15 ms and thermal status zero. Page 17 and 1475 screenshots restored exactly. 660 selected app tests, shared Android tests, architecture and optimized APK checks passed.

## Search 1 · session and controls

One session per reader owns the draft, submission generation, results, list position, selected index, origin and jobs. The shared search state supplies committed data to existing renderer adapters. PDF keeps its debounce. Opening search leaves the cards in place. Submit explicitly, select a row, then use the bottom controls. Only confirmation records the excursion. Capture search callbacks and the tab strip outside the large Scaffold. The first optimized version failed ART verification even though the unit tests passed. Verify opening a real book on every optimized checkpoint.

663 selected app tests, shared Android host tests, architecture, optimized assembly, alignment and ABI checks passed. Pixel Test 126–128, War and Peace 1649, smoldering, page 1567 then 1808. Done kept 1808 and the thumbnail restored 1649 exactly. Session 109 established two baseline hits. AAPT2 compiled all twenty updated resource sets. CI localization baseline reported no new issues.

Next separate occurrence navigation from the host. Match the now confirmed two-stage Back from a distant hit, distinguish collapse, and limit native and WebView paint to the selected range. Keep the project open until the remaining acceptance matrix in the search spec is exercised.

## Search 2 · resolved occurrence and navigation

The session now owns exact native resolution, selection, cancellation, and the decision to rewind, show the list or exit. The host supplies live pager, chapter and history operations. Done consumes the landing already displayed. Native painters intersect the active chapter, source block and UTF-16 range with each displayed fragment. WebView paints the chosen ordinal only and preserves it across chunk restoration.

665 selected tests, Android host tests, architecture, optimized APK checks and seven browser DOM fixtures passed. Pixel Test sessions 129–131 verified the two Back actions, query replacement and collapse, and 294 Anna hits. The first two highlighted distinct words on page 16 with no page movement, the third moved to 17. Restored 1649. The navigation loading layer still blocks another touch during a long preview. Next remove that blocker, test rapid retargeting, interruption and early Done, and preserve return identity across reflow.

## Search 3 · interruption and return after reflow

Keep preview controls reachable while moving. A drag cancels the active preview. Done waits for the latest navigation job and checks its identity and submission before committing. Resolve the search origin again against the current paginator. Formatting also changes settledPage, so a search marker survives that change until used or replaced. Ordinary overview markers still expire on reading movement.

666 selected app tests including the full 556-test baseline, shared Android host suite, architecture, optimized assembly, ARM libraries and alignment passed. Pixel Test 133–136 verified retargeting, drag, early Done, empty replacement and return in War and Peace. Sessions 145–151 checked Pride and Prejudice, 316 Bingley matches, 73 Netherfield matches and one warmest gratitude match. A formatting change exposed a lost marker. After the fix, sessions 153–161 verified that the same Chapter XXII passage on 138/386 was reachable on 163/460 after resizing. Restored font size and War and Peace 1649/2098. Screen recordings lack a precise touch timestamp, so no latency comparison is claimed.

Next validate native vertical and Android WebView movement separately before changing their jump adapters. Cover two-page, RTL, large text, accessibility and e-ink, and measure submit-to-result and first motion with synchronized input timestamps. Keep the acceptance matrix in docs/in-book-search.md open.

## Search 4 · reading from a search preview

A preview tap enters full-screen reading from any page while retaining the selected occurrence. A center tap on the same spread resumes the match controls without keyboard focus. A settled turn in full-screen reading ends the search. Overview drag cancels motion and preserves the resolved mark. Done after a drag accepts the visible location. Search state stays in the book session.

668 selected app tests, shared Android host suite, architecture and optimized APK checks passed. Pixel Test 164–165 verified doctor 2/175 on page 92, full-screen highlight, center tap restore and page turn clearing even after turning back. Session 168 checked panning 53 to 54 and back. Final build 170–171 checked nurse 3/83 on 120, pan to 121, open the unmarked page, resume controls, pan back, open the still highlighted match and restore the original search. The vertical and multi-layout checks from Search 3 remain open.

## Search 5 · WebView result delivery after 0.9.5

The session replaces the host's pending result slot. Select once, invalidate stale requests on replacement or exit, and deliver once to the ready chapter view that still owns the document. A missing same-chapter chunk is supplied directly to its placeholder. The legacy dual renderer callback path has been removed. Its paginated test now exercises the actual stable locator and page resolution.

669 selected tests, shared host suite, architecture, optimized assembly, ARM libraries, alignment and seven browser fixtures passed. Pixel Test 173–181 confirmed the first three doctor matches in War and Peace across chapters VII and XV and within XV. Back returned to chapter XXVI but at 4/6 instead of 6/6. The host currently stores a pixel offset for WebView search. Next capture a live CFI before keyboard resizing. Manually restored paginated page 173 and compared against the starting frame. Keep the 250 ms movement work separate from document readiness.

Next push also needs Sync on illustration-only pages. A manual turn waits for a manual arrival on readable text. Automatic progress dwells for one second per textless page until speech can continue. Explicit pauses and book exit cancel the pending resume.

## Search 6 · WebView origin

Start the current document's bounded CFI query before the keyboard resizes the viewport. Retain the existing offset if unavailable. Ignore replies after preview, cancellation, document change or close. 670 selected tests, shared host suite, architecture and optimized APK checks passed. Pixel Test 182–184 repeated doctor 1–3 and Back. Chapter XXVI returned to 6/6 with the starting words in place and paginated mode restored to 173. Next validate continuous movement separately.

## Read Aloud · illustration pages

Use confirmed per-page text availability, not the chapter's next speakable chunk. Manual Sync enters Waiting until another completed turn. A paired spread with text remains readable. Natural continuation steps through silent spreads once, including consecutive chapters and trailing illustrations. Check the current speech request before each turn. Do not infer empty content from a missing layout. Continuous modes have no discrete page turns and retain their existing policy.

Two small EPUB fixtures under app/src/test/resources/epub cover T-I-T-I-T and T-I-I-T-I. In Pixel Test 196 the pre-fix player remained paused on Harbor after manually reaching Lantern. Session 198 reported PAUSED on Harbor and PLAYING on Lantern without pressing Play. Session 203 recording showed the two consecutive illustrations at 10.728 s and 11.746 s, followed by text at 12.779 s and a terminal image at 23.421 s. 673 selected app tests, shared tests, architecture and optimized APK checks passed. Device coverage was single-page paginated. Next move Sync to the play control and surface a contextual return action when reading away from speech.

## Read Aloud · return to speech

All three Android player sizes use one playback button. A long press toggles EPUB Sync and the two-arrow badge indicates it is on. Keep the explicit switch in the expanded player. When Sync is off, expose Back to Read Aloud above the page only when the current passage is away. Paginated mode uses spread identity, native scrolling intersects visible source ranges, and WebView queries its existing highlight after scroll settles. PDF uses the same return affordance without adding Sync. Keep the Android label and iOS mirror aligned.

674 selected tests plus shared host suite, architecture, optimized build and APK checks passed. No new localization issues. Pixel Test 207–221 verified pin removal, Play/Pause, long press, all three badge sizes, turning away while speaking, and returning to Harbor. Restored Sync, micro size, stopped playback, closed fixture tabs and returned War and Peace to 173. Native vertical, WebView and PDF chip placement still need separate hardware checks. Search work remaining includes continuous movement, RTL, large text and e-ink.

## Read Aloud controls in continuous reading and PDF

The microplayer overlapped the vertical EPUB slider. Reserve the same clearance as in paginated mode. WebView can lose its highlight node during a pause, so check the spoken range when that happens. Vertical PDF now checks the visible pages inside its prefetch window.

The optimized isolated build passed architecture, shared Android host tests and 676 reader tests including the retained baseline. On the Pixel Test profile, Back to Read Aloud returned to paused text in native vertical and WebView in War and Peace and from page 4 to 2 in vertical DoxaRoute.pdf. Paginated PDF passed from page 3 to 2 before the vertical fix. Holding Play in native vertical restored Sync and its badge. Restored paginated page 173. Next, isolate search movement in a loaded WebView document.

## Search · WebView movement and Done

The search session now chooses the return path on Done, including the actual position after a manual pan. A pending web selection defers confirmation until dispatch. Done finishes active movement before removing marks. Back, another match and direct input can cancel movement. Selecting an occurrence invalidates both pending chapter-start resets. The second reset could previously return the reader to the heading after a successful jump.

Use the 250 ms symmetric curve within a loaded document. Honor reduced motion and keep chapter replacement immediate. The Pixel Test profile ran signed production Doxa. In War and Peace, doctor returned 175 results. The motion recording before the reset guard showed 236, 225 and 209 ms from first changed position to last, with no direction reversal within a move. These exclude input and stationary frames. Rapid Done kept result 3 and history returned to XXVI. After the guard, selecting row 2 directly opened the Petersburg doctor passage, Next centered the third occurrence and Back restored XXVI. Paginated mode resumed on page 173.

Architecture, optimized assembly, 679 selected app tests including the baseline, 3,220 shared Android host tests, seven browser fixtures and five Node tests passed. Run `node --test tools/scripts/web-search-motion.test.cjs` for the clock and reset cases. Removing the reset guards reproduced the test failure. The signed APK SHA-256 is `6fa5858b9a9c9dfd0055b2d84fd38b34be6687b1a4abf3142150563a1ed43835`.

Next address native continuous search movement. Isolate search requests from speech and restoration. Measure exact layout deltas separately from unloaded flow items before choosing a long-distance strategy. WebView chapter replacement still needs a separate handoff design. Long-distance motion, cold-cache timing and device reduced-motion checks remain open.

## Search · native vertical line placement

Search owns a cancellable request for the selected locator. Done waits for its landing. Retargeting, dragging and disposal invalidate the pending movement. Speech, sliders and position restoration keep their existing paths. Attached text uses a symmetric 250 ms tween to the middle of the viewport. Reduced motion and e-ink bypass the tween. Offscreen items still use Compose item navigation followed by a measured line correction. Long-distance movement needs separate work to meet the single-curve goal.

Production OSS passed architecture, 682 selected app tests with baseline retained, 3,220 shared Android host tests, signing and alignment. On Pixel Test, War and Peace result 2 of 175 for doctor previously left the selected text above the visible area. It now centered Petersburg doctor, Lorrain. Next, Previous and Next centered the two matches. The first two movements took 242 and 235 ms from first to last changed recorded position. Back restored XXVI and paginated mode returned to 173. Next investigate Sync resumption after illustrations, then return to distant search jumps and device interruption checks.

## Read Aloud · manual turns and player labels

The previous chapter's paused speech could paint a block with the same chapter-relative CFI on a new page. Page painting and automatic following now check the chapter supplied by playback. Unscoped overlays keep their existing rules. To reproduce, open sync-contrast.epub with Sync enabled, start speech on page 1, advance through the pictures on pages 2 and 4, then tap forward from 4 to 5. The short Lantern line and longer Home paragraph make the mismatch visible.

Pixel Test recordings of page 5 showed the old short highlight followed by the full one before the change. The fixed build showed unmarked incoming text followed by the full Home highlight once. A manual stop on the illustration held playback. Verified the overlapping Sync badge on Play in micro, mini and expanded layouts. Android media controls showed the title, chapter and percent. In-app counters remain. Restored the microplayer and War and Peace page 173 with Sync on.

Signed production OSS passed architecture, 684 app tests and 3,220 shared host tests. The former notification test required a chunk counter and was replaced with checks of the new label, progress and fallback. Next search task remains long-distance movement and interruption testing.

## Native search checkpoint before renderer retirement

Distant results use one lazy scroll with stable target keys and a final line correction. Prefer a loaded block over a chapter spacer. Production OSS, architecture, 687 app and 3,220 shared tests, signer, ABI and alignment passed. Pixel Test 331–333 reopened War and Peace XXVI and selected doctor 2/175. Recorded movement spans for the three distant jumps were 394/270/307 ms against 1053/1117/975 ms at baf6691e. These are visible changes, excluding input latency. Rapid reversal, drag and Back returned to XXVI. A dark frame remains on each of the first two jumps through unloaded chapters. Revisit after retirement.

## Ebook script policy · f3f47bee

Book scripts are disabled. Keep the policy before publication markup, including the chapter head. Android injects reader helpers through the host. Shared HTML authorizes only the generated reader bootstrap and runtime with a fresh nonce. Never authorize scripts by modifying assembled book HTML. MathML and TeX are passed as quoted data. Reader WebViews intercept navigation so an untrusted document cannot replace the protected page. Keep any future interactive-book viewer isolated from reader bridges.

All 644 selected app tests and 3220 shared Android host tests passed along with architecture, optimized assembly, archive and alignment checks. A local Edge control exercised inline head and body scripts, an external file, load and SVG handlers, and a dynamically inserted handler. Both policies blocked book code and only the shared policy ran the authorized script. This fixture tested browser policy separately from the phone. Pixel Test session 72 stopped at an unexpected library screen after installation. Session 73 verified that screen and opened War and Peace, switched to WebView, closed, reopened and restored paginated page 1475. All four reading crops matched phase eight. Session 74 verified SHA-256 2627062d1e4b998e6e839d1a0fd05482c53d7c85d9e0cbdf132791fdcf4b4aa4.

## Generated quotation audit · step 1

**Original migration finding, addressed in the steps above.** In `CssQuoteKeywordsReproTest.generatedMarksMoveSemanticCfiAndSpeechOffsetsWithinTheSameParagraph`, the same HTML `Read <q>Alpha</q>. Next word.` has one block and one CFI path in both layouts. With marks hidden, Alpha begins at 5 and Next at 12. With the existing keyword rules they begin at 6 and 14. A saved offset of 12 now lands on punctuation. This also happens with entirely valid short paragraphs. Clamping to the new length cannot repair it.

### Where the numbers come from

- `93038c1d` is already in Doxa. Keep `CssQuoteDepth`, its document-order use, literal strings, suppressed marks, underflow and speech expectations. There is no language resolver in this path. The old bare-q expectation is a separate missing [HTML default rule](https://html.spec.whatwg.org/multipage/rendering.html#phrasing-content-3).
- In shared `readerJvmMain/…/HtmlParser.kt`, inline `appendGeneratedContent` writes into the paragraph builder and labels pseudo spans. Chunk starts advance by the full builder length in UTF-16 units. Block pseudo content can create a separate paragraph. Adding text can change chunk boundaries and block numbers as well as offsets. A pseudo span alone does not identify the source boundary for every possible break.
- `BookPaginator` indexes page fragments using `startCharOffsetInSource` plus displayed length. `PaginatedReaderSelection` and `PaginatedHighlightPageScope` use element-relative ranges. `NativeVerticalReaderScreen` consumes these block offsets too. `paginatedTtsChunks` anchors speech to the original styled block, including generated characters, before page splitting.
- `EpubReaderSearch` visits extracted DOM nodes after replacements. Generated characters are absent there. WebView text nodes also omit them. `readerTtsRangeForText` retries only for q and removes literal keyword names. It cannot reconcile actual generated characters. Keep the WebView matching change last and preserve literal punctuation.
- `LocatorConverter.getLocatorFromCfi` adds the parsed local offset to the block start. `semanticCfiForBlock` subtracts it. Neither operation translates generated runs. `RecentFilesRepository` persists chapter, block and offset with an optional WebView CFI in `ReadingProgressEntity`. Highlights have a CFI and selected text. These records live outside the disposable page cache. An old native CFI can already include synthetic marks.

### Cache and migration boundary

`BookCacheEntities.kt` currently uses processing generation 37 and page format 16. `BookProcessingWorker` records the generation. `BookPaginator` clears stale book cache entries and checks both versions for rendered pages. `LocatorConverter.getProcessedChapterSafely` can read chapter data through `BookCacheDao.getProcessedChapter` without its own generation check. Guard that early read as part of migration. The extraction cache holds source HTML and has a separate version. No output changed in this audit. Bump processing generation with each change to persisted semantic output, even if the page serialization format stays unchanged.

**Required prerequisite.** Before step 2, retain a versioned conversion between source and displayed ranges shared by both native renderers, selection, search and speech. Reconstruct legacy boundaries from the old parse before replacing caches, including cold opens without cached blocks. Map both annotation endpoints and reading anchors via a stable source position, with explicit affinity at inserted marks. Keep old data intact if conversion is ambiguous. Verify a reopen after migration and a second reopen without a second conversion. A stylesheet-only change would silently reinterpret existing data. This exceeds the requested default-rule step, so no rendering or stored data changes are included here.

Resume with bare q and nesting, then inherited CSS pairs, then language defaults, then minimal WebView speech matching. Gate each behavior change on the quote and no-quote corpus, both native surfaces, cross-boundary selection/search/speech and the cold and warm measurements in the backlog.

**Validation.** All 645 selected app tests, 3220 shared Android host tests and architecture checks passed. Optimized assembly produced the identical APK verified in Test session 74. No production changes, cache bump or quotation performance results in this step. The live device check covered ordinary reading, not quote-boundary interactions.

## Phase eight · Reader exit

Baseline 4dc29839 with 635 selected tests. The shared WebView callback can mistake a periodic save for the exit reply. The independent 1.5 second timer can also navigate before a late callback navigates again.

- [x] Route Back and toolbar exit through one per-book request. Preserve native and paginated saves, the WebView progress calculation and the existing outer deadline. Keep lifecycle flushes and recap independent.
- [x] Check missing, stale and late replies, repeated requests, cancellation and ordered writes. Verify the optimized build on Pixel Test with WebView close and reopen and the settled overview workload.

**Completed · 7f87d60e.** The exit coordinator admits one request and owns navigation. Only its own live WebView result can refine the final position. Disposal retains the existing fallback. All 642 selected tests passed with architecture, optimized assembly, archive and alignment checks. Pixel Test sessions 68–71 used readercheck 0020a8a09ccb3f5f02c577588e1c5d586e04148d11a6923e50bd42728bac4454. Chapter XVI before Back and after reopen matched pixel for pixel below the status bar. After 80 warmup and 80 measured overview flings, 21/4898 frames were janky (0.43%), p99 13/15/14/13 ms, PSS 226–242 MiB. Selected page 1142 and returned to 17, then restored 1475 exactly. Repeated Back and timing failures were exercised in unit tests.

**Next decision.** Block publication scripts before further bridge work. Recap still shares a callback with background saves. Give it its own bounded request, test exact and fallback text limits and reject stale results before starting a recap.

## Slider correction after phase seven · 879ebcad

The paginated jump controller now publishes the newest destination before waiting for pager ownership. Only that request can release it. Keep direct drags independent and preserve the existing page animation. The [search specification](../design/in-book-search.md#repeated-destinations-during-a-jump) records how repeated destinations should behave.

Before the fix a tap from page 1475 to 311 displayed 1472, 314 and 312 along the way. An initial fix passed single taps but briefly reverted to 429 after selecting 1756 in session 64. The final optimized readercheck in Pixel Test session 66 passed single, forward, early and late reversal, four triple-tap sequences and a drag. Every recorded triple produced three distinct thumb transitions. Restored page 1475 with an identical reading crop. Hardware coverage was portrait and single-page. All 635 selected app tests and 3219 shared Android host tests passed, along with architecture, optimized assembly, archive and alignment checks.

## Phase seven · WebView chapter turns

Baseline 7803f597, 614 reader tests. Four callbacks in EpubReaderRenderSurfaces request an unowned CFI save through the shared bridge, delay for 20 or 50 ms, then increment or decrement the live chapter. A second release can also queue during that interval. The bridge can convert a late reply against another chapter or treat it as an exit or recap.

- [x] Give both pull and seamless turns one book-scoped coordinator. Capture the source, reject duplicate or out-of-range turns and save only an exact position from the same live view. Keep chapter entry, speech detachment and bars with the UI. Bound the wait and preserve navigation on a miss.
- [x] Exercise rapid turns, cancellation, late replies and replaced views in isolation. Validate adjacent chapter gestures on Pixel Test, then the optimized baseline. Reassess the bridge users separately.

**Completed · cad1a682.** EpubWebChapterTurns admits one adjacent turn per book at a time. The dedicated position read runs during the original 20 or 50 ms delay with a 250 ms timeout. A miss leaves the previous saved position alone and allows navigation. A replaced view or changed chapter cancels the turn. The screen still owns speech, focus and position writes. The remaining bridge checks view identity before using converted positions.

**Validation.** Optimized readercheck SHA-256 01ec31bba700fe90949d2892ea4e21aaa687661acd8bcab7c5a33d7ffec6abfb. All 621 reader tests including the 614 prior tests passed, plus architecture, archive and alignment checks. Pixel Test session 23 moved from Chapter I to Book One (1805) and back, returning to page 16/2098 in paginated mode. Restored page 17. Session 26 independently verified page 17 before 80 warmup and 80 measured flings. Warm 23/4966 janky (0.46%), p99 15/15/15/13 ms, PSS 218–306 MiB. Slider, selection, return and page 17 matched the baseline below the status bar. Left Test asleep before releasing the queue. The phone covered the default pull gesture. Seamless cooldown, double release, stale reads and cancellation were tested automatically. No live speech or recap test.

**Next decision.** Separate exit completion from periodic and lifecycle saves first. Check missing views, a missing JavaScript reply, a replaced view and repeated Back. A turn can be abandoned when superseded, while exit must complete at most once and avoid stranding the reader. Leave recap independent until its text limit and cancellation have dedicated tests.

## Phase six · Renderer memory and chapter lifetime

Baseline aebe7d4b. The optimized phase five readercheck on Pixel Test alternated page 17 between paginated and WebView four times in one process. App PSS started at 124 MiB, reached 192–203 MiB in WebView, and settled at 176, 182, 183 and 181 MiB ten seconds after returning. Zero WebViews at each settled sample. This measures app residency only. Native and graphics memory remained above cold levels. No evidence of unbounded growth from these cycles.

- [x] Bound layout diagnostics and callbacks to the view lifetime and protect destruction against cleanup failures. Repeat the switch workload.
- [x] Separate WebView chapter preparation from host navigation. Check how native, paginated, bookmarks and speech use chunk data before narrowing ownership. Validate real position round trips and the warm overview workload.
- [x] Reassess outstanding capture operations separately. Keep process-wide caches, renderer internals and GC policy untouched.

**Teardown · 3ccfc8e1.** Release steps are independent, including the selection bridge, speech scroll callback and destruction. Avoid blank navigation and shipping delayed layout probes in optimized builds. The p6teardown build passed 610 reader tests, architecture, optimized assembly, APK integrity and alignment. Pixel Test queued session 11 completed four page 17 round trips. The six-second samples counted zero WebViews each time, previously one each time. At ten seconds PSS was 177, 178, 180 and 181 MiB. Both builds ended with the same settled footprint. The queue adds shell overhead. These samples establish neither exact collection latency nor an overall PSS reduction. Restored page 17 and left Test asleep.

**Decision.** The vertical speech handoff still compares chunk counts in native mode. Retain its count while dropping HTML after preparation. Skip the HTML loader entirely for pagination. Keep bookmark readiness and position capture under host control. On WebView entry retire the previous paginator after position conversion. Highlight backfill must remain available when pagination returns.

**Chapter preparation · 5a6c4727.** EpubChapterState groups the chunk payload and initial window by renderer and chapter. Paginated mode skips HTML preparation. Native keeps counts and start indices for speech without retaining the markup. Only WebView builds embedded font CSS and retains HTML. WebView entry releases the previous paginator reference after position conversion. Keep the original HTML memoization and font IO constraints. Two source tests now inspect the new keys.

Optimized p6chapter SHA-256 4b264eae5ac5742fb4e10f127519cb14e2018b7ece4364fe25b159028778d569. All 614 reader tests, architecture, archive and alignment passed. Pixel Test session 12 completed in 7m43s. Verified page 17 before starting. Stationary WebView → native → WebView → paginated returned to 1064. A deliberate WebView scroll advanced to 1065 and a library reopen matched below the status bar. After 80 warmup flings, 21/4842 janky frames (0.43%), p99 14/16/14/14 ms. Slider, selection, return and restored page 17 matched the baseline below the status bar. Left Test asleep.

App PSS 240–314 MiB after WebView, zero WebViews in every frame batch. The peak included 113 MiB Java PSS with only 26 MiB Dalvik heap allocated. No demonstrated reduction in peak residency. Future memory work should distinguish heap occupancy from resident pages and inspect native/graphics allocations separately. These measurements cover the app process only. No device speech or annotation exercise in this phase.

**Next boundaries.** Keep save-before-chapter-change separate from exit completion and recap. First characterize interrupted saves on rapid consecutive jumps. Avoid changes to the WebView engine based only on app PSS. Retain the native speech counts until the continuation logic has independent coverage for chapter-length documents.

## Phase five · WebView position capture

**Completed · `1af9944a`.** At baseline 0965dd04, 601 reader tests passed. Switching from WebView to paginated mode set a shared flag that the next CfiBridge callback consumed after conversion. Debounced saves, exit and recap used the same callback. An unrelated response could satisfy a switch. Tab capture and WebView to native already queried directly but duplicated conversion and stale checks.

- [x] Trace each request from trigger through JavaScript, location conversion and host side effects.
- [x] Give each live read its own response and deadline. Distinguish misses from a replaced view or chapter. Keep progress calculations and tab flush policy with callers. Test overlapping and cancelled requests, replacement during conversion, malformed replies, timeout and a late callback. Preserve native and paginated entry paths.
- [x] Validate the optimized workload, real scroll and stationary round trips, then reassess the remaining legacy callbacks. Leave search and speech separate.

EpubWebPosition gives each renderer or tab capture its own callback and 1200 ms JavaScript timeout. The host checks book-scoped view identity, mode and chapter before and after conversion. A replaced request has no effect. A miss permits the existing tab flush or a same-chapter fallback for switching. The paginated switch no longer waits on a shared flag. UI effects, progress and tab write ordering remain with their callers.

**Evidence.** Optimized readercheck SHA-256 `d3e460f1b28fcc42f6ee0fa4136ff86fab0ad851db812167dd0a4b77fbd5ae8c`. All 608 reader tests, architecture, archive integrity and alignment passed. Pixel Test returned to 1064 after WebView → native → WebView → paginated and 1065 after a deliberate swipe. WebView exit to library and reopen matched below the status bar. Returned to 1065, then restored 17 and left Test asleep. Tab ordering and overlapping requests have automated coverage. No live two-book or recap test.

**Memory investigation.** Local p5fresh paginated run after reinstall, 23/4937 janky (0.47%), p99 15/15/15/14 ms, PSS 144–166 MiB. One ADB start returned an error, then focus and screenshot confirmed the reader was open before measurement. With the mode switches and WebView reopen first, p5capture measured 23/4932 (0.47%), p99 13/16/15/14 ms, PSS 227–313 MiB. Replaying that sequence on the phase four APK in p4web measured 21/5002 (0.42%), p99 15/15/15/14 ms, PSS 232–328 MiB. The higher post-WebView footprint occurs on both builds. Compare repeated cycles and settled memory after collection before inferring retained resources or a leak.

**Next boundaries.** Chapter changes deliberately request a save before leaving the chapter. Exit and recap have their own completion effects. Test these distinct lifetimes before migrating further bridge operations. Keep the scope separate from search preview cancellation, annotation navigation and overlay coordination. Avoid changes to the rendering engine for UI policy.

## Phase four · Input routing

**Renderer fix · `07369ad0`.** From page 1064 the old native round trip reached 1459, and WebView → native → WebView returned to 1456. Native must consume a text location without a competing page number. WebView virtualization lifts large single wrappers, so translate between DOM and document paths for reading positions. Preserve the starting character while stationary. Clear the retired paginator on return. At a paragraph end, a continuation wins over an earlier range ending there. A terminal caret can still match the preceding page before any block fallback.

The isolated optimized build switchend passed 593 reader tests, architecture, APK integrity and alignment. Pixel Test, Peace.epub, 2098 pages. Both round trips returned to 1064. A forward WebView scroll returned to 1065 and a native scroll to 1066. Restored page 17. Temporary JS and Android diagnostics were removed. Verify additional publisher structures separately, particularly nested highlights and older flat addresses.

- [x] Correct tap coordinates on two-page spreads. Capture the existing pager input without consuming it. Keep single-page taps, selection, links and gesture priority intact.
- [x] Then isolate tap navigation policy from the renderer callback. Test outer quarters, center, direction, boundaries and empty state independently. Compare on-device behavior and warm workload. Reassess renderer switching callbacks independently from gesture routing.

**Spread coordinates · `92c3c5f7`.** The previous build opened the controls at x=918 on a 1008 px spread. The existing pager observer supplies the physical position to recognized two-page taps. The gesture handlers still decide links and selection. Single pages keep their local input. Pixel Test in portrait, Chapter I. Right taps at 918, 764 and 757 advanced, 748 and 756 opened controls, 251 went back and 252 opened controls. The optimized spreadtap build passed architecture, alignment, integrity and 596 reader tests. Next consolidate the two direction branches and repeated controls handling while keeping focus and pager reads in the callback.

**Completed · `1c32827d`.** EpubPageTap owns the physical quarter boundaries, logical direction and valid destination. Renderer callbacks retain focus, controls, coroutine scope and live pager reads. Empty and shrinking pagers reject invalid targets. Keep selection and link hit testing in the content layer. The next independent candidate is WebView capture ownership. The shared CFI bridge still serves saves, recap and paginated switching. Characterize simultaneous requests and late responses before separating those operations.

Optimized taprules build passed 601 reader tests, architecture, archive and alignment. On Pixel Test the same one-pixel boundaries held. RTL left advanced from 3–4 to 5–6 and right returned to 3–4. Restored LTR, single page, 17/2098. Warm 17/4955 janky (0.34%), p99 13/15/13/13 ms, PSS 153–174 MiB, landing 137. Peak PSS was about 7 MiB over the original baseline after a spread layout change. One sample does not establish a memory trend. Selected, slider, return and final page matched baseline below the status bar. Hardware coverage was portrait on one Pixel and one book. No changes to release signing or branch rules.

## Design goal

Give Play Books readers the same step up in capability that Notepad++ gives Notepad users. Keep everyday actions familiar, make more advanced controls available when needed and aim to be faster on comparable workloads. For search, measure submission to readable results and selection to a readable passage separately from the intended animation time.

## Reader backlog

- **Stream speech acceptance** — allow Read Aloud's Previous button to cross chapter boundaries. From the first chunk, seek to the final speakable chunk of the preceding chapter, skipping chapters without speech. Keep the beginning of the book as the lower limit. Check paused and playing states, Sync on and off, and consistency between the in-app and notification controls.

- **Deferred until the search flow, reader refactor and menu redesign are all complete.** Retire the single-tap Play action in Sync mode. Keep the alpha recovery command available for now, including when there is no valid speech chunk. The intended paginated flow uses the seek-bar return thumbnail to revisit the original page and a page tap to resume. Check mid-page resume and vertical reading before removing the shortcut. Preserve the long-press Sync toggle and ordinary playback outside Sync.

- [ ] Evaluate replacing the custom OverScroller equations in `OverviewSpline` with Compose spline decay. Calibrate the decay privately for the measured 1.515 friction factor. Compare travel, snapped duration, recorded Pixel traces and interrupted swipes against `8154db9e`. Preserve the immediate release step, tap stop, bounded eight-plus-eight jump route and latest slider destination. Adopt only if it simplifies the code and matches existing motion.

- [x] Implement CSS generated quotations throughout EPUB processing. Replace fixed English pairs with language-sensitive defaults for `quotes: auto`, including French and Japanese, resolving inherited language and inline language changes. Implement cascaded and inherited `quotes`, explicit string pairs, `none`, nested and repeated deepest pairs, plus all four depth-changing content keywords. Cover underflow, hidden marks, literal strings and generated content across element boundaries. Verify visible text, selection offsets and Read Aloud against native and WebView fixtures. Address cache invalidation when processed output changes.
  - Compare before and after on the same warmed and cold workloads, including long books with no quotes and deeply nested multilingual samples. Check parser time, allocations, pagination, first readable page, memory and settled frame times. Cache resolved pairs outside hot loops. Investigate and eliminate repeatable regressions before shipping.

- [ ] Extract search from `EpubReaderHost` and implement the [in-book search flow](../design/in-book-search.md) in the same change. The checkpoint includes the redesigned controls, book-scoped session, cancellation and history tests, and on-device acceptance checks. Reuse the existing search engine. Keep previews separate from confirmed jumps.
  - Match Play Books’ layout, spacing and motion with Doxa’s orange accent. Search only the open book. Keep the overview behind the focused field, replace results in place on submit, and show highlighted snippets. Selecting a hit restores the overview with the query, location, Done, match count and Previous/Next controls. Done keeps the passage and offers a return to the original location.
  - Reuse `PaginatedJump` and the uniform slider track. Keep rendering latency separate from motion timing. Preserve occurrence identity across reflow, cancel stale queries and jumps, and verify same-spread hits, long jumps, Back and return behavior. Check Back from a settled match before finalizing its transitions.
  - For discrete jumps in native and WebView continuous vertical modes, use a macOS-style symmetric ease-in/ease-out. Budget about 250 ms total from rest to rest, including any chapter handoff. Keep text movement continuous without the paginated 8+8 cut. Verify nearby and distant targets in both directions on device.

- **Last item after all other reader work — make EpubReaderHost easier to read.** Measure the host and inventory effects first. The large composable is difficult to debug and leaves less headroom for compiled method size. Keep state ownership and behavior intact. Extract named private functions in EpubReaderScreen.kt for position saving, Sync and speech, search, lifecycle, drawers and navigation, and renderer switching. Include related remember blocks and prefer extensions on existing state where appropriate.
  - Make one mechanical commit per concern. Call helpers unconditionally in the original order with the same keys and cancellation lifetimes. Keep interleaved sequences separate where combining them would reorder effects. Use @NonRestartableComposable for effect-only helpers. Preserve the separate render callback that avoided an optimized ART verification failure. Leave EpubRenderState intact and introduce no new owners.
  - For every checkpoint run architecture verification, unit tests, OverviewFlightTest, PaginatedReaderCompositionStabilityTest and a queued Pixel comparison of the reading crop before and after. Record moved rememberSaveable keys and any positional changes that could reset saved state on upgrade.
  - Report host size before and after, helper names and concerns, saved-key changes, and anything left in place with the reason.

## Phase three · Paginated restoration

**Bug fix first · `6be42b7a`.** Publishing BookPaginator precedes startup completion. Seeded counts can be positive before cached starts replace estimates. A ConcurrentHashMap read alone also leaves snapshotFlow without an observable wakeup. A deterministic reproduction of the previous predicate failed 4/5 tests, including a simulated lookup of index 1203 instead of 1063. Observe isLoading until startup has applied available measurements. Retain the five-second fallback for stalled initialization. Full cold pagination remains asynchronous. The original Pixel miss was observed visually, without a trace proving the exact timing.

Optimized readercheck at restore in the local evidence directory passed 579 reader tests, architecture, archive, alignment and six Pixel Test trials. Each trial selected page 1064 from the cover, exited and reopened the book. Every screenshot below the status bar matched the original page. Baseline missed once in six. This sample cannot rule out every race.

- [x] Trace initial load, both mode switch entry paths and the save guard. Keep the book-keyed effect, pager, initialization flag and reconfiguration suppression in Compose.
- [x] Extract paginated destination resolution. Preserve the live locator after readiness, switch chapter before initial chapter for fallback, raw book page before clamping, the two-second spread wait and cancellation. Test with a delayed pager and verify on the same optimized workload.
- [x] Reassess remaining mode handoffs after measuring. Avoid combining WebView JavaScript callbacks with native scrolling or changing pagination.

**Completed · `15162f57`.** EpubRestore resolves the book page and pager spread in one paginator lifetime. EpubReaderScreen owns cancellation through its effect keys, scrolling and when position writes resume. Six additional tests cover late locator delivery, fallback order, delayed and stalled pager counts, missing locations and cancellation during lookup. All 585 reader tests passed, including the 556 baseline tests. Architecture, optimized APK, integrity and 16 KB alignment passed. Local evidence p3final, SHA-256 `61f459ca92d47f4ab66a8e2706efb2bc16dbc57d8f2f6ba9e42c6c511f78e7b4`.

Pixel Test repeated the same 1064 reopen three times with exact matches. Measured 22/4792 janky frames (0.46%), p99 14/13/16/15 ms, PSS 147–169 MiB, first landing 138. Warm results are within the previous range. Slider selection and return matched baseline. Native vertical jumped to 836/1545 and Back returned to chapter I. WebView jump and Back matched baseline. Switching to paginated landed on 16, Back reached 17, Forward reached 16 and Back restored 17. The precise native offset and mode-switch landing varied across runs as in phase two. This is distinct from reopening a saved paginated book.

**Reassessment.** Preserve the separate native locator and asynchronous WebView CFI handoffs. Before touching those callbacks, compare source offsets across the mode switch with history disabled and enabled. WebView may report a different top line when controls change the viewport. Search preview cancellation and confirmation are another independent candidate. Neither requires a common renderer interface. Device coverage here is a warmed single-page book. Spread and stalled startup cases have automated coverage only.

## Phase two · Reader coordination

**Completed.** Use the latest checkpoint here and the Doxa history. Phase one evidence below predates the new curl generator. Phase two starts from 0.9.4 (586cd882), with documentation correction 5ca3b881. Build in an isolated snapshot when another agent is working in the checkout.

- [x] Reinspect the host, existing sync controller, service request registry, navigation and renderer contracts.
- [x] Capture optimized 0.9.4, tests and Pixel measurements.
- [x] Resolve saved jumps. The host decodes the same synthetic location differently in three branches. Decode once, then preserve the native and paginated lookup order and the WebView chunk and scroll distinctions. Test malformed locations, missing targets and suspension. Keep the navigation epoch, history writes, Compose reads and actual scrolling with their current owners.
- [x] Isolate speech attachment. The host currently binds the visible reader, handles service callbacks, transfers pending permission requests and restores a held passage. Test replacement, stale Ready, focus, background and disposal. Preserve effect keys and latest callbacks.
- [x] Reassess Sync load routing. The controller decides what to do. Only move the handling of its effects if the destination, request and cancellation contracts can be exercised independently.
- [x] Close out with performance and remaining risks.

Do not merge search previews with confirmed jumps. Search cancels its own pending job and confirms against an earlier origin. Keep paginated and vertical renderer readiness independent. No changes to slider availability, generated curl geometry, speech boundaries or saved formats. Test the reader suites, architecture rule and isolated optimized release after each change. Compare the same settled book and gestures, and exercise the affected paths before committing.

### Phase two evidence

**0.9.4 baseline** in the workspace at p2-reader/build/reader-checks/p2base. The isolated readercheck build uses the same optimization as release, with a different app ID and debug certificate. APK SHA-256 `7dc60c2508575c9c5b3134855f3aa2336361c1fda859002b24de54440d67d767`. Gradle architecture check, 556 reader tests, archive integrity and 16 KB alignment passed. Pixel 8 Pro Test, 1008x2244, Peace.epub, 2098 pages, paginated single. Start at 17, reset to cover in overview, warm with 80 flings and measure the next 80 as in phase one. Thermal 0, battery 24.9-25.1 C. Janky 19/4779 (0.40%), p99 14/14/14/15 ms, PSS 148-167 MiB, first landing 137. Slider to 1064 and return to 17. Native jumped to 840/1545, both vertical Back paths returned to chapter I. Returning to paginated left a history bar that shifted the next slider tap. Repeat reopen from cover with empty history for comparison. Reopen returned to VII 2/5 at 50.6%. Selection, overview hold, resume on 1065 and background/foreground while paused verified with media metadata. Stopped and restored page 17.

**History destinations · `71043f98`**. EpubHistoryJump decodes the anchor once per Back/Forward. Native can retain an anchor without a page. Paginated lookup distinguishes unresolved Android anchors from real CFIs. A cancelled lookup cannot dispatch a fallback. Host still owns Compose and JavaScript effects. All 562 tests (6 new), architecture, optimized build, alignment and real EPUB passed. Evidence p2jump. Warm 20/4878 janky, p99 15/15/13/13 ms, PSS 147-169 MiB, first landing 137. Slider, selection, return, native and WebView Back matched baseline. After switching modes, paginated Back returned to 17, Forward to the chapter shown by its label, Back to 17. Mode-switch landing itself varied between runs.

**Open issue on both APKs.** Starting at the cover, select 1064, leave and reopen. Library shows 50%, but occasionally V 5/9 (57.3%) appears instead of VII 2/5 (50.6%). In repeated batches one of six baseline trials (againpost2) and one of three candidate trials (post2) missed. The first baseline repeat needed a retried library tap. Additional candidate misses outside those batches. This path does not dispatch a history jump. Do not infer a frequency change from these samples. Investigate initialization and restore readiness in isolation. Keep search and save behavior intact while moving speech lifecycle next.

**Service binding · `fa715dd0`**. EpubSpeechBinding owns visible reader registration, matching a service session, held playback and permission transfer. Lifecycle registration, latest callbacks and disposal remain in Compose. Seven new tests (569 total), architecture, optimized APK, alignment and EPUB open passed. p2binding warm 25/4929 janky, p99 15/16/14/14 ms, PSS 147-170 MiB, landing 139. Slider, selected text, return and resumed speech matched baseline. The slider track shifts with a return thumbnail. An initial run selected across X to XI, then a run from cover matched 1064 to 1065. Paused audio stayed paused on return to the app. With overview holding playback, Home and resume preserved the passage and closing controls resumed that text. Restored 17. Next isolate ordered transport effects and load dispatch. Do not move permission UI, queue submission, renderer readiness or lifecycle keys.

**Sync loads · `559e0fca`**. EpubSyncLoad registers requests before dispatch, routes page, passage and vertical targets, and checks for replacement after lookup. Compose still handles transport, permissions and rendering. Five new tests (574 total), architecture, optimized build, archive, alignment and EPUB open passed. p2load warm 22/4980 janky (0.44%), p99 15/14/14/15 ms, PSS 147-169 MiB, landing 139. Slider selection, return and resumed page 1065 matched baseline screenshots below the status bar. Verified chapter turnover, paused reattachment, overview hold across Home and resume on close, native vertical and WebView speech starts. WebView resumed the first partly visible sentence after scrolling during playback and after browsing with controls open. Stopped speech and returned to paginated page 17. Leave direct transport calls in the host. They depend on live UI state and lack a separate decision to test.

### Phase two conclusion

All three checkpoints preserved the original 556 test cases and added 18. Measured warm jank ranged from 0.40% to 0.51% across four builds. The last build was within 1 ms of baseline p99 in every batch. These short runs show no clear slowdown. They cannot establish a speedup or measure cold pagination.

To repeat locally, use the workspace reader-check Gradle init script for the isolated optimized package and run `:app:assembleOssRelease`, `:verifyCodebaseArchitecture` and `:app:testOssDebugUnitTest` with filters for com.aryan.reader packages epubreader.*, paginatedreader.*, tts.* and class ReadingPositionFlushCadenceTest. Keep local device evidence outside Git. Reproduce the cover start, profile, viewport and warm-up above before comparing results.

**Investigation at phase two close (see phase three for the fix).** Trace the saved locator, estimated and cached chapter counts, loading flag and resolved spread on a missed reopen. PaginatedReader can publish its paginator before loading completes. EpubReaderScreen waits up to five seconds for a positive chapter count via snapshotFlow over a ConcurrentHashMap. A positive estimate can pass early and map writes alone do not invalidate Compose snapshots. This is a possible explanation, still unconfirmed. Reproduce with delayed cache loading and cancellation before changing readiness or fallback timing. Keep this behavior fix separate from the completed extractions.

## Phase one

**Completed through `a898197b`.** The six implementation commits below were validated independently. The original brief and investigation remain for reference.

## Project tracker

### Material Symbols Outlined review

- [x] Use Upload, Download and DownloadDone for library transfers and Dashboard2Edit for Quick Settings. Keep the removal action distinct.
- [x] Align the four near matches and eight differing designs with the 24 optical size, weight 400 symbols. Use format_align_left for Paragraph, fit_width for Perception Lines and swipe_left for Page Turn.
- [x] Keep the original RSVP SpeedRead design.
- [ ] Review AutoScroll, KeepScreenOn, PageLayout, PageSpread and TextBox. Leave their artwork unchanged pending review.

Source and vector checks passed for the four controls, 15 updated designs and six retained designs. The Windows debug build was stopped on request. Architecture verification reported a failure. Android build, unit tests and device checks remain pending.

Update this section at each checkpoint. Link evidence and commits so the next agent can resume from the last validated change.

- [x] **Investigation** — Map dependencies, state owners, lifetimes and renderer boundaries. Record architectural problems and risks with evidence.
- [x] **Baseline** — Capture the current revision, optimized APK, tests, existing failures and reproducible Pixel 8 Pro measurements. Use [prior performance findings](performance-wins.md) as context.
- [x] **Planned extractions** — Order candidates after investigation. Record the invariant, owner and validation plan for each.
- [x] **Implementation** — Validate each extraction using sections 9–11 before moving to the next.
- [x] **Closeout** — Compare against baseline and deliver the assessment in section 14.

| Handoff | Current record |
| --- | --- |
| Current work | Complete. See assessment and open issues below. |
| Confirmed problems | Duplicate origin selection and destination lookup, scattered scrub cancellation, repeated progress calculations, intertwined Sync effects and renderer callbacks. |
| Original extraction order | Jump locations, slider cancellation, position calculations, then reassess speech effects and renderer wiring. See below. |
| Validated changes and evidence | See validated checkpoints and baseline. Host assessment committed in `a8d82869`. |
| Remaining risks | WebView long press, incomplete hardware matrix, and sensitivity to Compose and ART changes. |

## Assessment

Previously the screen and overlays chose jump origins, managed delayed jobs, recalculated chapter offsets and assembled speech requests inline. The host now coordinates the following paths. Each row names the place to start debugging.

| Path | Doxa owner | Boundary |
| --- | --- | --- |
| Slider or drawer to page | EpubSliderState for delayed scrubs, EpubJumpPages for locator resolution | The widget owns the live thumb. The pager owns motion. Shared ReaderJumpHistory retains semantic Back and Forward. The overview thumbnail has a separate pager lifetime. |
| Visible text to speech | ReadAloudSyncController for decisions, EpubSpeechStart for the queue, EpubWebSpeech for document queries and gestures | The host starts effects and handles permissions. ReaderSpeechRequests invalidates pending service work. |
| Page or scroll to saved position | EpubBookProgress for offsets, EpubPositionWrites for duplicate fallback saves and chapter-safe CFI reuse | Capture, debounce and lifecycle events stay in the host. MainViewModel still orders writes and tab changes. |

**Upstream adaptation.** Compare parser, CSS and text layout changes in shared directly against upstream main. BookPaginator and PaginatedReader remain the page generation and rendering entry points. No shared engine or paginator sources changed in these checkpoints. For upstream edits to EpubReaderScreen or EpubReaderRenderSurfaces, trace the corresponding path above before porting. Doxa owns overview, slider return and Sync policy. Preserve cached speculative reads, stable page identity and the existing render callback boundary.

**Stopping point.** The host is still large. Search, drawers, formatting, permissions and renderer switching have different cancellation and restore lifetimes. Moving that wiring behind another object would pass the same state and callbacks through an extra layer. The new owners isolate decisions that can be tested separately. The cost of cached chapter offsets is one Long per chapter plus the total. The write record assumes the existing UI thread and book-keyed composition. It records dispatch, not storage acknowledgement.

### Final verification

- Normal offline OSS release assembled successfully. Unsigned archive integrity and 16 KB alignment passed. Both ARM Office bridge libraries matched Doxa 0.9.3 alpha. Device checks used the separate optimized Test package, SHA-256 `403f32e9ca27258fd67850abfb82a30afa1a886f73f5fcf6b4c4b568891ed86c`. The official installation was untouched.
- Reader suite went from 527/528 to 554/555 passing. All original outcomes matched, including the exact inherited assertion. The separate EPUB, TTS, OverviewFlightTest and flush cadence run passed 345/345. Local evidence is ignored and can be lost on clean.
- Warm Pixel 8 Pro, same book, layout and 80 gestures after warm-up. Janky frames went from 0.58% to 0.29%, median p99 from 15 to 14 ms, first landing from 136 to 139. Thermal status stayed at zero. PSS varied from 218-296 MiB at baseline to 145-235 MiB in the final sample and reached 316 MiB after speech in an earlier run. No repeatable regression observed. These samples do not establish a speed or memory improvement. Selected page, return and both vertical Back screenshots matched below the status bar.
- Automated input cannot confirm every gesture or intermediate animation frame. Reproduce the WebView hold with manual input as a separate follow-up. Remaining hardware coverage includes search, bookmarks, footnotes, tab switching, Sync off, typography, rotation, spreads and extended cross-chapter playback. Cold pagination timing and per-frame preview availability were not quantified. Keep any change to the slider preference separate from behavior-preserving work.

### Follow-up on the inherited speech test

**556/556 reader tests passed** after correcting the page-turn fixture in `067fface`. The earlier counts below reflect the original baseline. Commit `731a0fde` intentionally keeps same-line lowercase continuations together after a period. The original lowercase example now has its own regression test for one intact chunk and the resumed offset. The two-sentence test uses an uppercase start and checks that even when the remaining text fits within the grouping target, a manual turn preserves the full next chunk. No playback code changed.

## Validated checkpoints

### Jump locations · `4f574f8d`

EpubJumpPages samples one paginator per jump. Locator decoding is shared with bookmarks. No new state in composition. Evidence in build/reader-checks/jump and jump2. All 528 baseline outcomes matched including the one existing failure. Five new tests passed. Optimized APK aligned, opened Peace and returned to cover. Warm 20/4,743 janky, p99 14/14/15/15 ms, PSS 150–167 MiB, first landing 135. Selection, return, native Back and WebView jump/back matched baseline pixels below status bar. Initial native drag was not comparable during reflow. After 12 s on both builds, identical ADB drag reached 54.3% vs 54.1% with identical Back. Native scrolling still uses the original progress calculation independently of history. Keep renderer motion untouched. Next isolate pending scrub lifetime since history still relies on correct origin across cancelled jobs.

### Slider state · `cfff6e83`

EpubSliderState owns the delayed job and origin in the existing reader scope. Immediate overview bypass, live thumb, and rendering remain local. Removed the unused start-page copy and unified vertical scroll dispatch. Four virtual-time tests passed. Of 537 tests only the baseline failure remains. Optimized build opened Peace. Warm 25/4,969 janky, p99 15 ms all four runs, PSS 149-169 MiB. First fling set reached 139. Settled native 840/1545 matched baseline2. Selected text, return, native Back, WebView jump/Back and restored cover matched baseline below status bar. See build/reader-checks/slider. Further slider work offers little value until product requirements change.

### Book progress · `38c300d3`

One immutable LongArray per book holds chapter starts and the total. Existing shared formulas retain full precision for saves and round only the footer. No change to CFI retention, emit ordering or lifecycle. The five new tests passed with only the known failure among 542 tests. Optimized aligned APK, evidence build/reader-checks/progress. Warm 25/4,959 janky, p99 15/14/16/16 ms, PSS 146-171 MiB. Slider selection, both vertical return paths and cover matched the original. Library exit and reopen recovered chapter VII 2/5 at 50.6% as on the preceding build. Further changes to save lifetimes would add risk without a demonstrated need.

### Speech start · `86971bff`

The queue and its initial index now travel together. Preserved the distinct page, explicit-selection, native and WebView fallback rules. Five new tests, 547 total, only inherited failure. Evidence build/reader-checks/speech. Pixel media metadata and highlight on 1064 matched the first visible words. Holding a paragraph played its chunk. Browsing to 1065 paused on that text, selecting resumed on the continuation. Native and WebView started at chapter XIII, WebView scroll resumed the top partially visible chunk. Warm 20/4,962 janky, p99 14/14/13/14 ms, PSS 229-316 MiB after speech. Changing modes retained the old return marker, so the fixed cover coordinate missed it. Reopening from cover and repeating restored page 1 (return2, cover2). Next isolate document readiness from playback without moving the request counter or Compose lifecycle.

### WebView speech · `30a3680e`

The document binding owns descriptor encoding, readiness, request and view checks, gesture ordering and detachment. The host retains effect keys and playback policy. Four new tests passed. 551 tests with the same inherited failure. Optimized APK aligned. All eight navigation images match baseline below the status bar. Reopen restored VII 2/5. Warm first landing 138, p99 15/15/14/14 ms, PSS 144-166 MiB. One aggregate counter covered only 329 frames, so compare the three full sets separately (18/3742 janky). Page selection, held playback, continuation, native and WebView start and scroll Sync verified. ADB long press after WebView scroll left speech paused on both this and the previous build. No claim of successful WebView long press. Evidence in build/reader-checks/web and previous. Save lifecycle stays in the host, but three independent mutable fields still encode a single untested chapter retention rule.

### Position writes · `a898197b`

EpubPositionWrites owns the last emitted locator and the last exact chapter anchor. Exact replies can refine an earlier fallback. The host retains callback order, lifecycle timing and cancellation. Four tests passed, 555 total with only the inherited failure. The optimized build restored identical pixels after backgrounding and reopening VII 3/5. Both WebView runs showed a small scroll offset difference before exit, then identical pixels at 50.7% on reopening. Compare build/reader-checks/previous (speech build) and writes. Warm first landing 139, 14/4912 janky, p99 14/14/14/13 ms, PSS 145-235 MiB. Reversals and rapid turns left navigation responsive. Chapter drawer jumped from 1065 to 28 and the return thumbnail restored 1065. Reset paginated cover at 0.0%. No further split justified without changing renderer or lifecycle contracts.

## Reproducible baseline

The corresponding baseline in the current history is `ecdfd1dd` (measurement notes in `af49fdee`). The recorded APK hashes and Pixel measurements belong to the original runs before the history rewrite. They do not certify a rebuild of 0.9.4. Local evidence under `build/reader-checks/{baseline,warm}` includes 80 XML reports, APK, screenshots, frame stats and memory. Use the external workspace helper `local-tools/reader-check.gradle` with `-I` for an optimized OSS release signed with the debug key under the isolated `io.github.fpqc.doxa.readercheck` ID. Baseline SHA-256 `4a758c00cb0e0ca0bff4ad3c24181b4a757b47a314a4321054b89fb5b883572a`. Keep the installed official app unchanged across profiles.

- Offline `:app:testOssDebugUnitTest` filtered to `com.aryan.reader` packages `epubreader.*`, `paginatedreader.*`, `tts.*` and `ReadingPositionFlushCadenceTest`. **527 passed, one inherited failure** in `PaginatedTtsChunksTest.manualTurnSlicesFirstChunkAndPreservesNextChunk`. The fixture expects a break at “continues. another” but the shared boundary regex excludes a period followed by lowercase text. Compare exact failures and offsets. Do not weaken the test.
- Pixel 8 Pro Test, 1008×2244 portrait at 120 Hz. Open Peace.epub (1,802,784 bytes) using the file picker. Wait for the default single-page layout to settle at 2,098 pages. Enter overview from the cover. Initial run showed a changing total and 47 janky frames in its first forward pass. Keep cold runs separate.
- Warm workload via `local-tools/reader-check.py warm wake measure`. Four sets of 20 flings alternating forward/back by set, x=816 to 190 at y=1100 over 48 ms with 320 ms between gestures. Reset gfxinfo before each set. Record the first aggregate frame stats, PSS, thermal status and landing screenshot. Four extra reverse flings after each reverse set reset to cover. Thermal status 0, battery 24.7 °C. **28/4,797 janky (0.58%)**, p99 15/15/14/15 ms, PSS 218–296 MiB. First pass reached page 136. Compare to this book and build, not historical results from another fixture.
- Tap slider (508,2007), verify 1064/2098 at 50.6%, tap preview, verify chapter VII 2/5. Reopen overview, tap (168,2007), then tap the return thumbnail (150,1960) and select cover. Check live neighboring pages, text, counts and return to 0.0%.

## Architecture at ecdfd1dd

The [Android host](../../../app/src/main/kotlin/epubreader/EpubReaderScreen.kt) runs inside `AppNavigation`’s `key(selectedBookId)`. Switching tabs destroys the old composition and its coroutine scope. Chapter, scroll and page fields can survive recreation via `rememberSaveable`. They are distinct from the durable position. Keep this outer boundary.

| Interaction | Ownership and flow | Constraint |
| --- | --- | --- |
| Book open and reflow | The screen checks extraction readiness. The host chooses preferences and format, owns the pager and receives the paginator from `EpubReaderRenderSurfaces`. Restoration waits for chapter counts. | The host suppresses observed page updates during reconfiguration. Explicit jumps publish an epoch and anchor before scrolling. Avoid saving temporary page zero. |
| Rendering | Semantic parsing, text measurement, page fragments and navigation indices belong to the engine. `BookPaginator` owns caches and generation. `PaginatedReader` passes cachedPage for speculative reads. Native vertical uses locator and progress requests with independent counters. WebView loads chapter chunks and resolves CFI through JavaScript. | Keep mode differences explicit. Preserve renderSurfaces outside the Scaffold lambda and the current EpubRenderState boundary for ART verification. Avoid reading rapidly changing pager values higher in Compose. |
| Controls and overview | Bars, format and search determine overview visibility. A derived settled position supplies the return thumbnail. The pager owns motion and the renderer owns live previews and curl drawing. Toolbar, volume and keyboard callbacks dispatch navigation. | Preserve page identity, modifier order, RTL and spread mapping. The current slider preference stays functional. Possible future removal is a separate product decision. |
| Search, annotations and history | Search owns results. Host cancels the previous search job and remembers origins. TOC, drawer, images, notes, links and footnotes resolve destinations differently. ReaderJumpHistory records semantic Back/Forward. Slider returns use a separate chapter-relative origin. Bookmark and highlight state reloads and saves per book. | Capture before navigation. Search preview and confirmation differ. Do not treat a visible preview, a jump entry and a saved location as interchangeable. |
| Persistence | Page observation updates lastKnownLocator. Pause, stop and disposal flush synchronously. Exact saves may follow from active speech or WebView. Tab changes await live capture and pending writes through MainViewModel. | Retained CFI must belong to the same chapter. The 1.5 s vertical debounce waits for restore completion. Preserve page-based end detection separately from character offsets. |
| Speech and lifecycle | ReadAloudSyncController decides phase and actions. Host applySync couples transport to permission, paginated start and WebView lookup. ReaderSpeechRequests invalidates stale work. TtsSessionObserver and TtsHighlightHandler follow service state. Media overlays and Listen have separate ownership. | Opening controls holds eligible playback. Play resumes the passage, selection may start at the new visible words. Keep request identity, view identity and chapter checks across suspension and disposal. A page break must not resegment speech. |

### Decisions after investigation

Comparison with upstream `a52badd6` shows the jump helpers and persistence duplication are inherited. Doxa adds overview return state and Sync coordination. The existing navigation holder also mixes jobs, slider values, formatting, footnotes and AI notices. Extract only proven responsibilities.

1. Consolidate jump origin and target resolution in EpubJumpHistory. The host currently picks the authoritative page twice for one origin. A slider locator miss can repeat a lookup that falls through to page content. Preserve explicit locator priority, native vertical indices, WebView pixel offsets, and opt-in synthetic page fallback. Keep scroll and history writes outside. Exercise all modes and test missing and partial pages.
2. Scope the 200 ms pending scrub and its origin to one owner. Today the overlay manipulates a job, generation and nullable origin in navigation. Characterize rapid replacement, delayed cleanup, explicit jump, finish and overview bypass before changing it. Avoid creating a separate slider-off architecture.
3. Share bounded progress calculation where exact, in-memory and paginated saves agree. Preserve distinct offset sources, timeouts, write ordering and end conditions. Test reopening, tab switch and reflow.
4. Reassess whether separating WebView speech readiness from action dispatch reduces dependencies. Keep the existing controller authoritative. Require stale-result and interruption tests before moving effects. Revisit chrome and renderer wiring only when a concrete invariant justifies it.

### Trace one trip through the reader

Start speech, open overview, scrub across a chapter boundary, then try two endings from the same starting point. Press Play to resume the held passage. In the other run, select a different preview while Sync is on and overview entry paused playback. Check speech against the first visible words. Repeat with Sync off and record existing behavior. Reopen the book after each run. Capture these independently at each step.

- Which destination was requested, which page is visible, and which location would be restored?
- Which passage is held or playing, who paused it, and which request may still complete?
- Which component writes each value, what observes it, and what cancels the work on book, layout, session or lifecycle changes?

Trace both directions from UI callbacks through effects to renderer or service feedback. Add interrupted gestures and a delayed result after session replacement. Compare the vertical modes using manual scroll and Locate. Use the same ownership map for search, links, footnotes, annotations, bookmarks, chrome and preferences. Mark inherited constraints separately from Doxa additions. Revisit the order after each measured change.

### Validation reference

| Step | Proposed boundary | Evidence to collect before moving on |
| --- | --- | --- |
| 1. Resolve a slider destination | Start at `sliderJumpTargetForPage` and `paginatedJumpLocatorForPage`. Separate the index and fallback decisions from scrolling and history writes. Reuse existing spread mapping. Keep locator lookup with the renderer. | Extend `EpubReaderSliderMappingTest` and `EpubJumpHistoryCaptureTest` where needed. Check one-based input, invalid input, the final partial spread, missing locators and chapter-relative WebView offsets. Verify Back after a real jump. |
| 2. Follow navigation through completion | Trace `recordEpubJump`, `navigateToEpubJumpLocator`, search and TOC callers. Identify who owns the pending jump and when history changes. Share only proven common rules. Keep pager, native scroll and WebView readiness separate. | Test a second jump before the first resolves, Back and Forward, and a layout change while resolving. Compare targets and history with baseline. |
| 3. Separate position capture from saving | Trace `captureLiveReadingPosition`, `saveActiveTtsPosition`, `flushInMemoryReadingPosition` and `triggerSaveAndExit`. Pin down which source wins on pause, exit and restoration before moving any writes. | Start with `ReadingPositionCaptureTest` and `EpubReaderPositionDurabilityTest`. Reopen after browsing, speech, reflow and backgrounding. Check the passage, including when page numbers change. Preserve storage formats and flush timing. |
| 4. Isolate speech effects | Follow `applySync` from existing `ReadAloudSyncController` decisions to `ReaderSpeechRequests`, playback and renderer callbacks. Keep one authority for each decision. Trace request identity through suspension, permission prompts and JavaScript callbacks. | Use `ReadAloudSyncControllerTest` and `PaginatedTtsChunksTest`. Replace a session mid-start and deliver the old result last. Repeat the two overview endings above, a cancelled turn and a sentence crossing a page. |
| 5. Reassess the remaining host | Review chrome, overlays and renderer wiring after the earlier changes. Keep composition and lifecycle work local. Narrow `EpubRenderState` only where ownership has become clear. Preserve the separate render callback that avoided an optimized-build verification failure. | Check `OverviewFlightTest`, `PaginatedReaderCompositionStabilityTest` and device `EpubOverviewPagerTest`. Inspect page identity, draw order, hot state reads, cache-only speculative lookup, eviction and paginator replacement. Leave working boundaries intact where moving them adds no benefit. |

### Checkpoint record

Before code changes, archive the optimized APK and record revision, build settings, test results and existing failures. On the Pixel 8 Pro verify the secondary Test profile is active, record the original position and preferences, and restore them after testing. Keep the book, layout, gesture sequence, refresh rate and thermal conditions comparable. Repeat settled flings and reversals separately from cold pagination. Record frame counts, jank, p99, memory, distance travelled, live preview availability and pagination time. The historical 0.04% settled jank and 11 ms median p99 in [performance wins](performance-wins.md) are context only.

For each change, record the old and new owner, invariant, cancellation rule, tests, optimized EPUB open, device scenario, comparison and evidence links in the tracker. Separate relocation from behavior-sensitive changes. Investigate or back out reproducible regressions before committing the extraction. At closeout repeat the full baseline and map upstream entry points to their Doxa equivalents.

## Original project brief

Historical scope. The Android retirement decision above supersedes the original three-renderer requirements. Keep the performance and workflow rules.

I want to undertake a dedicated architectural refactoring project focused on `EpubReaderScreen.kt`, particularly `EpubReaderHost`, and its closely related components.

The existing EPUB reader host is an enormous, tightly coupled piece of inherited architecture and is probably one of the most fragile parts of Doxa. Now that our major interaction improvements are working well and we have achieved excellent interactive performance on physical hardware, I want to improve the architectural foundations before accumulating substantially more features.

This is not an instruction to rewrite the application, mechanically split a large file, or impose a fashionable architectural pattern. It is a request to exercise engineering judgment and make Doxa meaningfully easier to maintain, extend, debug, and test.

## 1. Project philosophy and upstream relationship

Doxa is an independent fork of Episteme with a distinct product philosophy, not merely a distribution of downstream patches.

Our priorities are:

- Exceptional interactive responsiveness.
- Thoughtful, polished interaction design.
- Sensible defaults without sacrificing configurability.
- Reliable and intuitive Read Aloud functionality.
- Efficient native rendering.
- Long-term architectural maintainability.
- Preservation of useful upstream engineering work where practical.

Doxa's architectural quality, correctness, performance, and maintainability take precedence over automatic merge compatibility with Episteme.

Do not preserve problematic inherited architecture solely to make future Git merges easier. It is acceptable for this refactoring project to make automatic integration of upstream reader-host changes substantially more difficult or impractical.

However, there is an important distinction between the reader's application-level orchestration and its underlying rendering engines.

Episteme's native paginated and native vertical renderers are relatively young, actively developing alternatives to the older WebView-based renderer. We stand to benefit considerably from upstream improvements in these areas. Independently maintaining an entire native HTML/CSS rendering engine would be a substantial and potentially unnecessary undertaking.

Therefore:

- Treat upstream HTML/CSS processing, semantic document processing, text layout, pagination, and native rendering machinery as valuable shared infrastructure.
- Refactor Doxa-specific orchestration and interaction logic freely where justified.
- Prefer establishing clear boundaries between Doxa's interaction layer and the underlying renderer implementations.
- Avoid unnecessary divergence in renderer internals that are unrelated to our objectives.
- Where Doxa requires changes to renderer behavior, prefer narrow, meaningful extension points where practical.
- Preserve upstream Git ancestry, attribution, and licensing.
- Document substantial architectural divergences so future agents can locate the Doxa equivalents of upstream functionality.

Future upstream improvements may be selectively adapted, backported, or reimplemented against Doxa's architecture rather than merged or cherry-picked verbatim. Relevant upstream regression tests should also be considered for adaptation.

Automatic mergeability of reader-host code is expendable. Practical portability of valuable renderer improvements is not.

Follow [the repository workflow](../../../AGENTS.md). Keep the development history intelligible and ask for approval before creating any branch.

## 2. Investigation before implementation

Before making substantial changes, study the actual current source tree and understand how the reader works.

Investigate `EpubReaderScreen.kt`, `EpubReaderHost`, and their relationships with:

- Native paginated rendering.
- Native vertical rendering.
- Legacy WebView rendering.
- EPUB parsing and semantic content.
- Pagination, caching, and prefetching.
- Navigation and source locators.
- Page-turn animations.
- Page overview.
- Slider and chapter navigation.
- Read Aloud playback and synchronization.
- Bookmarks, annotations, highlights, and search.
- Footnotes, internal links, and jump history.
- Reader chrome, overlays, and toolbars.
- Typography, formatting, and layout preferences.
- Reading-position persistence and restoration.
- Android lifecycle and configuration changes.

Identify the existing state owners, sources of truth, side effects, coroutine lifetimes, asynchronous operations, rendering dependencies, and cross-subsystem interactions.

Pay particular attention to:

- Large collections of unrelated mutable state.
- Excessively broad callback interfaces.
- Implicit dependencies between unrelated features.
- Duplicated sources of truth.
- Temporal coupling and implicit execution ordering.
- Lifecycle-sensitive behavior.
- Frequently changing state read at unnecessarily broad composition scopes.
- Workarounds introduced to accommodate the size or complexity of the existing reader host.

Distinguish inherited architectural problems from problems introduced by Doxa. Do not assume that every unusual-looking implementation is accidental; some may address real performance, compiler, lifecycle, or compatibility constraints.

Investigate which portions of the current native renderers are likely to benefit from continued upstream development, and identify appropriate boundaries between those portions and Doxa-specific functionality.

Prepare a concise architectural assessment, dependency map, risk assessment, and proposed extraction order before beginning substantial implementation.

Maintain these as working documentation, revising them when investigation reveals that an initial assumption was incorrect. Do not turn planning into an unnecessarily elaborate documentation project.

## 3. Establish a baseline

Before refactoring, establish a known-good baseline of the current application.

Build the application, run the relevant existing test suites, and install an appropriate optimized build on the attached Pixel 8 Pro.

Record representative measurements and behavior for the important reader interactions, particularly those that have already received substantial optimization work.

Retain enough information about the baseline commit, build configuration, test documents, device conditions, interaction sequences, and measurement methodology to make later comparisons meaningful.

Keep a readily installable baseline APK available for comparison if practical.

Identify existing test failures or known defects before beginning. Do not subsequently misattribute inherited failures to the refactoring, or dismiss newly introduced failures as inherited without evidence.

## 4. Architectural objectives

The objective is to reduce actual architectural complexity, not merely the number of lines in a particular file.

Prefer extracting coherent responsibilities with clear ownership and narrow interfaces.

Potential candidates include:

- Reader navigation and location management.
- Read Aloud session coordination and synchronization.
- Reader chrome and overlay coordination.
- Page overview integration.
- Bookmark and annotation coordination.
- Reading-position persistence and restoration.
- Renderer lifecycle and coordination.
- Input and gesture routing.
- Search and internal document navigation.

These are investigation candidates, not a prescribed class hierarchy. Determine the appropriate boundaries from the actual implementation.

An extraction should accomplish at least one meaningful improvement:

- Establish clearer ownership over related state.
- Reduce the number of dependencies that callers need to understand.
- Enforce an important invariant.
- Eliminate duplicated or unnecessary coordination logic.
- Isolate asynchronous operations and their cancellation semantics.
- Make important behavior independently testable.
- Reduce the scope of observable state dependencies.
- Separate Doxa-specific interaction policy from reusable rendering machinery.

Do not merely move dozens of mutable state references and callbacks into another file or parameter object and call that an architectural improvement.

In particular, investigate existing broad state containers such as `EpubRenderState`. Bundling unrelated mutable state together may solve a practical implementation problem, but it does not necessarily establish meaningful state ownership. Determine why these containers exist before attempting to replace them.

Where appropriate, extract pure logic into independently testable functions or small controllers. Keep Compose-specific presentation, state lifetime, and lifecycle concerns in appropriate composables.

Prefer direct, comprehensible code over unnecessary abstraction.

Do not introduce generic event buses, elaborate reducer hierarchies, dependency injection frameworks, unnecessary repositories, speculative extension frameworks, or additional layers of indirection merely to satisfy an architectural pattern.

Do not impose MVVM, MVI, Clean Architecture, or any other architectural methodology indiscriminately. Use patterns where they solve demonstrated problems.

Do not pursue arbitrary limits on file length, function length, class count, or parameter count. A smaller and more comprehensible reader host should emerge naturally from improved separation of concerns.

## 5. Renderer separation

An important secondary objective of this project is to improve the separation between Doxa's application-level interaction logic and the evolving native rendering engines.

Conceptually, Doxa's reader orchestration should own such concerns as:

- Navigation intent and interaction policy.
- Reader chrome and overlays.
- Overview behavior.
- Page-turn interaction policy.
- Read Aloud coordination.
- User preferences.
- Bookmarks and reading-position management.

The underlying rendering machinery should primarily own such concerns as:

- Semantic document representation.
- HTML and CSS processing.
- Text measurement and layout.
- Pagination and content fragmentation.
- Page and block rendering.
- Source-location mapping.
- Resource loading and renderer-specific caches.

This is a conceptual distinction, not an instruction to introduce a particular module structure or formal renderer abstraction.

Investigate whether existing interfaces and abstractions can be improved or reused. Do not create a new generic renderer framework merely for hypothetical future portability.

The native paginated renderer, native vertical renderer, and WebView renderer have legitimately different capabilities and implementation requirements. Do not force them into an artificial uniform interface that obscures useful differences or introduces substantial overhead.

Where shared behavior genuinely exists, centralize it appropriately. Where renderer-specific behavior is necessary, keep it explicit.

The desired outcome is that future improvements to Episteme's native rendering engines can be investigated and selectively integrated without requiring substantial rewrites of Doxa's distinctive reader experience.

Conversely, future changes to Doxa's reader interaction design should not unnecessarily require modifying the underlying document layout engine.

Do not rewrite the renderers themselves as part of this project unless a narrowly scoped change is genuinely necessary to establish a sound boundary.

## 6. Strict behavior-preservation requirements

This is an architectural refactor, not a redesign or feature-development project.

Preserve current user-visible behavior, defaults, settings, animations, gestures, navigation semantics, and supported rendering modes.

In particular, preserve:

### Page overview

- Existing entry and exit animations.
- Continuous transitions between ordinary reading and overview.
- Fling physics and settling behavior.
- Interruption and reversal behavior.
- Live page previews during rapid, long-distance flings.
- Slider integration.
- Page selection and navigation.
- Existing page composition identity across transitions.
- Lazy composition, eviction, caching, and prefetching.
- Bounded memory consumption as book length increases.

Do not reintroduce the previously fixed overview transition flicker.

Do not replace live rendering with screenshots or degrade preview quality or throughput to simplify the architecture.

### Page turning

- Existing page-curl geometry and visual appearance.
- Animation timing and easing.
- Gesture tracking and interruption behavior.
- Correct drawing and stacking order between neighboring pages.
- Right-to-left navigation and supported spread configurations.
- Existing alternative page-turn styles and animation preferences.

Be particularly careful when moving modifiers or introducing composable boundaries. Drawing order, composition identity, and state lifetime can change even when the apparent business logic remains identical.

### Read Aloud

- Existing synchronization semantics and modal behavior.
- Correct handling of manual navigation when synchronization is enabled or disabled.
- Locate-current-chunk behavior.
- Playback start, pause, resume, and stop.
- Chapter transitions.
- Playback-session ownership.
- Cancellation of obsolete operations.
- Protection against stale asynchronous callbacks.
- Speech highlighting and source offsets.
- Correct behavior during interactions with overview and other navigation controls.

Preserve the distinction between semantic speech chunking and visual pagination. Changing page layout must not unnecessarily change speech segmentation.

Do not reintroduce bugs involving synchronization detachment, obsolete playback requests, repeated chunks, skipped text, or incorrect chapter transitions.

### Document navigation and persistence

Preserve bookmarks, annotations, search, internal links, footnotes, jump history, chapter navigation, slider behavior, reading-position persistence, layout changes, and restoration.

Preserve existing preferences and persisted data. Do not introduce unnecessary database migrations, cache invalidations, preference resets, or application identity changes.

Preserve Android lifecycle behavior and configuration-change handling.

If investigation reveals an existing unrelated defect, document it rather than silently changing behavior during the refactor. If correcting it is genuinely necessary, isolate the correction in a separate, clearly identified commit.

## 7. Performance is a hard regression constraint

### Open goal · Smooth page turns at 120 Hz

On the Pixel 8 Pro, aim for p95 and p99 frame times within the 8.33 ms refresh interval during page turns. Verify with raw frame timings and missed deadlines on signed production. Use Fast for early comparisons. Preserve page geometry, text sharpness, shadows and both turn directions.

The signed ea77f374 baseline (Test #1882) recorded 24 janky frames out of 1,180. Android gfxinfo reported batch p95 of 14–19 ms and p99 of 19–25 ms across four batches of six alternating edge taps from *War and Peace* p172/2,097 at 120 Hz. Repeat after pagination settles, with warm-up, a reset per batch and thermal status zero. Separate first-frame work from steady animation. Trace UI and render threads and GPU time before changing the curl. Test the cost of the per-pixel column search separately from pose precision.

**Fast experiment, 2026-12-21.** The [inverse curl lookup](benchmarks.md#inverse-curl-mapping-experiment) preserved all 12 sampled poses and reduced median batch GPU p99 from 12 to 10 ms. Jank stayed near 2% and the prototype added per-frame bitmap allocations. Keep the original implementation. Next trace the first frame of each turn from input through UI work, layer setup and GPU submission, separately from the remaining animation.

**Edge taps, Fast.** [Startup traces and the animation-off control](benchmarks.md#edge-tap-startup) found 23/24 late first frames with Rolling Curl and 24/24 with Off. The first movement measures text beyond the destination. Deferring that page improved startup but moved misses into the turn. No scheduling change retained. Count deadlines over the entire turn and preserve the visible pair. Manual drags remain a separate measurement.

**Edge tap diagnosis.** [Episteme and Debug results](benchmarks.md#edge-taps-in-episteme-and-doxa-debug) reproduce the symptom in Episteme and localize almost all sampled pager subcomposition to startup in Doxa Debug. [Debug timing probes](benchmarks.md#debug-edge-tap-timing) separated touch handling, first-frame calls for 4–6 page slots and later text measurement. The [rolling paragraph cache](benchmarks.md#rolling-paragraph-layout-cache-in-debug) passed targeted overview and interaction checks but failed to improve warm Debug edge taps. Removed the prototype.

**Finger-down dispatch.** [Skipped unused link interceptors](benchmarks.md#finger-down-dispatch-in-debug) on text without URLs. Median Debug DOWN fell from 13.9 to 10.3 ms with probes. Without probes the first frame still missed 22/24 deadlines. A [page-level touch target](benchmarks.md#page-level-touch-target-experiment) reduced peak sampled hit-test depth from 28 to 22 without improving frame times. Removed it after interaction checks.

**Three-way Debug control.** [Timer, touch-only and normal turns](benchmarks.md#separating-touch-dispatch-from-turn-startup) separated variable input latency from a repeatable startup miss even without touch. Overview fling testing remains paused.

**Timer turn startup.** [Debug traces and pager comparison](benchmarks.md#timer-turn-startup-and-pager-prefetch) identified synchronous composition and text measurement one page beyond the destination on five of six timer turns. Pinning neighbors and shrinking the pager window during motion moved measurement to the finish. Both modes recorded 52 janky frames across three batches each. Removed the prototype.

**Mid-turn preparation.** [Two Debug prototypes](benchmarks.md#preparing-the-next-page-during-motion) improved startup on alternating pages but failed to reduce overall jank consistently. Preparing a neighbor at 30% often duplicated work already done by Compose. Retaining the departing page eliminated one rebuild but consecutive turns regressed. Both changes were removed.

**Pager window and stacking.** [Consecutive turns on Pixel Debug](benchmarks.md#pager-window-and-page-stacking) showed that shrinking the window during motion recreated the departing page on all 18 turns. With the original fixed window, constant stacking eliminated repeat pager item executions in the middle of the turn and saved CPU in a second build without counters. Startup did not improve. Removed both experiments.

**First moving frame.** [Two consecutive-turn comparisons](benchmarks.md#first-animation-callback-and-first-moving-frame) matched all 96 moving draws to Android presentation timestamps. The ordinary first tick set time zero. Supplying it immediately gained little after accounting for request timing. Starting one pixel into motion advanced the offset observer by 24 ms but presentation by only 2.69 ms and worsened p90. Reverted both. Next trace the first nonzero pager delta through measure, draw and presentation with and without new neighbor work. Verify a successful fix with Classic Curl, Rolling Curl and Off before writing a standalone explanation for upstream. Defer Slide and any Readest comparison until stutter is fixed.

**Agent δ page-turn experiment.** [Fast and R8 Pixel comparisons](benchmarks.md#prepared-page-turns-in-agent-δ) of 96 Rolling Curl edge taps showed earlier progress and no missed first moving deadlines with prepared pages. Misses moved to the handoff. Keep this session experiment off by default while investigating the final pager update. The pager remains authoritative for settled positions, drags, overview and non-tap navigation.

**Prepared turn handoff.** [168 Fast turns on Pixel Test](benchmarks.md#prepared-turn-handoff-in-fast) isolated the new neighbor as the main synchronous pager cost. Splitting preparation and settlement reduced commit CPU and first handoff misses but added later misses. Removed the prototypes and kept the previous Agent δ implementation. Next profile the new page subtree separately during composition, measurement and first draw.

### Existing constraints

Doxa is an ebook reader. It should be exceptionally responsive on a Pixel 8 Pro, which is a three-year-old flagship device, not contemporary high-end hardware.

We have already invested substantial effort in achieving excellent interactive performance, particularly during page overview and rapid navigation.

Do not sacrifice this work in exchange for cleaner-looking source code.

Preserve the existing optimizations involving:

- Narrow Compose recomposition scopes.
- Deferred reads of frequently changing state.
- Composition identity.
- Cache-only page lookup during speculative composition.
- Lazy page composition and eviction.
- Existing pagination-cache ownership.
- Paginator replacement and generation invalidation.
- Animation continuity.
- Rendering throughput during rapid navigation.

Moving state into a controller or another composable does not automatically improve performance. Understand the resulting observable-state dependency graph and verify that state reads have not moved into broader invalidation scopes.

Do not introduce additional page retention, unbounded caches, duplicated page representations, unnecessary allocations on hot paths, or redundant synchronization mechanisms.

Do not introduce architectural layers that cause unnecessary work during each animation frame.

The previously achieved settled-pagination performance, including the extremely low measured jank rate during overview navigation, is an important baseline. Preserve it within reasonable measurement variability.

Do not game performance measurements by restricting interactions, reducing preview throughput, shortening fling distances, lowering display refresh rate, removing animations, or otherwise doing less useful work.

## 8. Explicit exclusion: pagination optimization

Do not optimize the paginator as part of this project.

Pagination has previously been profiled. It temporarily consumes substantial CPU and RAM, but completes within a few seconds for reasonable EPUBs and took approximately twenty seconds in a particularly demanding torture test.

This is an accepted trade-off at present.

We know that interactive performance is somewhat worse while initial pagination is actively competing for system resources. This is not currently a sufficient reason to modify the overview or other interaction features.

If we eventually decide that concurrent pagination performance is unacceptable, the appropriate first investigation will be into the pagination workload, resource scheduling, memory behavior, and related engine internals.

It is not appropriate to compromise an otherwise performant overview implementation to compensate for a transient workload originating in another subsystem.

Preserve pagination throughput, existing cache behavior, and pagination correctness during this refactor.

You may document opportunities for future paginator improvements, but do not pursue them as part of the current project.

Do distinguish the existing cold-pagination performance characteristics from newly introduced performance regressions. The former are accepted; the latter are not.

## 9. Incremental implementation strategy

Perform this refactor incrementally.

Do not undertake an enormous simultaneous rewrite of the reader host and all of its dependent subsystems.

Use small, coherent, independently reviewable commits.

For each meaningful extraction:

1. Identify the responsibility and its existing dependencies.
2. Determine the intended state ownership and interface.
3. Identify behavior and performance risks.
4. Establish or strengthen relevant behavioral regression tests.
5. Perform the smallest coherent extraction or restructuring.
6. Build the application and run relevant tests.
7. Exercise affected behavior on the attached physical device.
8. Verify that important performance characteristics remain intact.
9. Commit the validated change before proceeding.

Separate mechanical code movement from substantive changes to state ownership, control flow, or lifecycle semantics whenever practical.

Make it possible for a future reviewer to distinguish straightforward relocation from architectural changes.

Do not rewrite working subsystems simply because an alternative implementation would be aesthetically cleaner.

If an extraction exposes a deeper architectural problem, investigate it before introducing compensating abstractions or workarounds.

If a proposed refactoring direction proves unproductive, revert or revise it. Do not persist with a bad architectural decision merely because substantial effort has already been invested.

Keep the repository in a usable state at meaningful checkpoints.

## 10. Automated regression testing

Use existing tests extensively, and add new tests where refactoring makes important behavior independently testable.

Prioritize behavioral tests and meaningful invariants rather than superficial source-code structure tests.

Where appropriate, test:

- State-transition behavior.
- State ownership.
- Asynchronous cancellation.
- Stale-result rejection.
- Playback-session replacement.
- Navigation intent and resolution.
- Reading-position restoration.
- Renderer lifecycle transitions.
- Cache invalidation and replacement.
- Interactions between independently extracted subsystems.

Do not weaken existing assertions merely to make a refactored implementation pass.

Do not remove valuable regression coverage simply because a test needs adaptation to a new architecture.

Avoid tests that depend on incidental function names, exact source-code strings, or arbitrary implementation details when runtime behavior can be tested instead.

Do not create redundant tests solely to increase a test-count metric.

Successful compilation and passing unit tests are necessary but not sufficient. This application has important interactive properties that must be evaluated on physical hardware.

## 11. Physical-device validation

Use the dedicated Pixel 8 Pro extensively. Verify that the secondary Test profile is active before every test session. Keep all device testing in that profile and leave it active afterward.

Treat the device as a permanent interactive testing and performance reference platform, not merely as a destination for installing completed builds.

Use the existing device-testing infrastructure and develop small, reusable interaction scripts where useful.

Exercise both ordinary and adversarial interaction patterns, including:

- Rapid consecutive page turns.
- Long-distance overview flings.
- Repeated flings in opposing directions.
- Interrupting animations midway through execution.
- Rapidly entering and exiting overview.
- Selecting pages while navigating through overview.
- Slider scrubbing.
- Chapter navigation.
- Bookmark creation, removal, and navigation.
- Search-result navigation.
- Internal links and footnotes.
- Read Aloud playback and synchronization.
- Playback interruptions and session replacement.
- Chapter boundaries during playback.
- Navigation while Read Aloud is active.
- Changes to typography, viewport dimensions, and layout.
- Leaving and reopening books.
- Android lifecycle and configuration changes.

Test combinations of these operations. Many of the most important bugs arise from subsystem interactions rather than isolated feature behavior.

Continue doing the equivalent of repeatedly flinging, wringing, interrupting, reversing, and stressing the application to discover behavior that would be difficult to identify through source inspection alone.

Use screenshots, recordings, logs, frame timing, memory measurements, and Perfetto traces where appropriate.

Do not assume that ADB input sequences perfectly represent every human gesture. Use instrumentation or other established testing mechanisms where more precise gesture timing or input control is required.

Compare against the established baseline under comparable conditions.

Account for display refresh rate, thermal state, background activity, build optimization, cache state, and measurement variability when interpreting performance results.

Use repeated measurements where appropriate rather than declaring a regression or improvement on the basis of a single noisy run.

Preserve the previously achieved settled-pagination performance. If a refactoring produces reproducible jank, increased memory consumption, reduced preview throughput, flicker, or other interaction regressions, investigate and correct it before continuing.

Do not spend time optimizing unrelated existing cold-pagination contention.

## 12. Maintainability and future agent development

The resulting architecture should be easier for both human maintainers and future AI coding agents to understand.

A future agent investigating a Read Aloud defect should not need to comprehend the entirety of the reader host, all toolbar behavior, and unrelated renderer configuration merely to understand the relevant state transitions.

Similarly, a future agent adapting an upstream CSS or pagination fix should not need to reconstruct Doxa's overview or navigation policy.

Where necessary, document:

- Major subsystem responsibilities.
- State ownership.
- Important invariants.
- Renderer boundaries.
- Lifecycle and cancellation assumptions.
- Performance-sensitive state reads.
- Significant divergence from upstream.
- Non-obvious interactions between subsystems.

Comments should explain why an important constraint exists, particularly where an apparently simpler implementation would reintroduce a previously fixed bug or performance regression.

Avoid excessive comments that merely restate the code.

Update `AGENTS.md` to capture durable architectural and performance constraints discovered during the refactoring.

Where a constraint can be mechanically enforced through a meaningful test or existing tooling, prefer that over relying exclusively on prose instructions.

## 13. Progress reporting and autonomy

Maintain a concise, visible progress checklist throughout the project.

The checklist should show:

- Investigation and baseline status.
- Identified architectural problems.
- Planned extractions.
- Current work.
- Completed and validated changes.
- Outstanding risks or unresolved issues.

Provide meaningful progress updates rather than merely exposing long shell commands or raw build output.

Proceed autonomously through investigation, implementation, testing, and validation. You have access to the repository, build environment, and physical testing device.

Exercise judgment about the appropriate scope and extraction order. Do not require approval for routine architectural decisions that fall within these instructions.

Escalate genuinely consequential uncertainties, such as a proposed change that would substantially alter user-visible behavior, require a major renderer rewrite, jeopardize persisted data, or compromise an important existing capability.

If an unexpected obstacle makes a particular extraction inadvisable, document why and continue with other worthwhile work rather than repeatedly attempting the same failing approach.

## 14. Completion criteria

The project is successful when:

- Major reader responsibilities have clearer boundaries and identifiable owners.
- The reader host has fewer direct dependencies and less internal cross-subsystem coordination.
- Important state transitions can be understood and tested without instantiating the entire reader screen.
- Unnecessary shared mutable state and implicit coupling have been reduced.
- Doxa-specific interaction logic is better separated from reusable rendering machinery.
- Future upstream renderer improvements remain practically adaptable.
- Current user-visible behavior and persisted data are preserved.
- Existing regression coverage remains meaningful.
- There are no reproducible interactive performance regressions on the Pixel 8 Pro.
- Future maintenance and feature development are materially easier.

At completion, provide:

- A before-and-after architectural summary.
- A description of the resulting subsystem boundaries and state ownership.
- A summary of the important changes and their rationale.
- Build and automated test results.
- Physical-device validation results.
- Baseline-versus-final performance comparisons.
- Known remaining architectural weaknesses.
- Significant divergences from upstream.
- Trade-offs made during implementation.
- Recommended future work that was deliberately excluded from this project.

Do not measure success primarily by the number of lines removed from `EpubReaderScreen.kt`, number of files created, number of classes introduced, number of commits, or number of tests added.

Exercise engineering judgment about when to stop. If further decomposition would introduce more indirection than it removes complexity, leave that portion alone.

The objective is a faster-to-understand, safer-to-modify, equally performant reader with sound architectural foundations.

We are not trying to make Doxa conform to an architectural textbook. We are trying to make an already good application substantially less fragile without sacrificing the qualities that make it good.

### Stage 3.6 regression · nested annotations

[Episteme #665](https://github.com/Aryan-Raj3112/episteme/issues/665) places two highlighted words in a list inside a styled caption. Native continuous reading now scopes the flow item to its descendant text blocks. Both Android readers carry the resolved highlights through containers and look up ranges and note endpoints on the text block that draws them. Saved annotations need no migration.

The reduced Pixel 8 Pro Test fixture has two identical list items and marks only the second. Both tests failed before the change with zero highlight pixels on the target. Both passed in queue 2365, including the unmarked sibling check. OSS Debug and the instrumentation APK built. All 26 page-scope tests and the vertical isolation test passed. The attached EPUB was inspected for structure. The instrumented test exercises the corresponding block tree directly.
