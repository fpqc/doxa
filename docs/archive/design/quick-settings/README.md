# Doxa · Quick settings shade

For the current editor, see [Settings and reader controls](../../../guides/settings-guide.md). The dimensions and mockups below document the original design.

**EPUB reader design review · 17 December 2026 · Revision 3**

Replace the three-dot overflow list with a right-edge shade inspired by Android 16–17 Material 3 Expressive Quick Settings. Readers can keep familiar icons compact and expand less obvious tools to see their names. This Markdown revision supersedes the circular-button PDF.

## Layout requirements

The shade occupies **exactly 50% of the reader window** in every orientation. Its left edge is the window midpoint, rounded to the nearest physical pixel. Include padding and safe insets within this width. Only the shadow extends to the left.

| Paginated overview | Vertical scrolling |
| --- | --- |
| ![Overview carousel behind the half-width shade](Doxa-Overview.png) | ![Continuous text behind the same shade](Doxa-Scroll.png) |

*Measured layout illustrations at 432 dp wide. The shade starts at 216 dp. Icons, order and treatment of unavailable tools are proposed.*

- Anchor the shade immediately below the toolbar, flush with the right and bottom edges. Cover the right half of the slider and footer. Draw a soft shadow onto the book.
- Keep the book, slider and footer at their original bounds. Opening the shade must never reflow text, repaginate, resize a preview or adjust the reading position.
- In paginated mode, preserve the existing overview carousel and selected page. In vertical mode, leave the continuous viewport at its current offset.
- Use two equal columns. **1×1** means one row and one column, with a centered icon and no visible label. **1×2** spans both columns, with a leading icon, name and optional current value inside the tile. No captions below tiles. Every tile can switch sizes.

## Proposed dimensions and state

| Element | Reference value |
| --- | --- |
| Shade width | 216 dp in a 432 dp window |
| Horizontal padding and column gap | 8 dp each |
| Compact / extended width | 96 dp / 200 dp |
| Row height and vertical gap | 72 dp minimum / 6 dp |
| Off or neutral | Full pill ends, 36 dp radius at 72 dp tall |
| On | 24 dp outer radius and Doxa accent fill, both sizes |

Animate corner shape and color together without moving adjacent tiles. A compact tile is still a whole tile. The 16 dp radius in the [AOSP SystemUI reference](https://android.googlesource.com/platform/frameworks/base/+/c26b84048385a9c915a403a5b28e3cf4fe107a72/packages/SystemUI/src/com/android/systemui/qs/panels/ui/compose/infinitegrid/Tile.kt) applies to an inner icon container. This proposal uses one tap target per tile. These are Doxa design values based on a specific source revision. [Pixel Quick Settings examples](https://9to5google.com/2025/05/24/android-16-qpr1-quick-settings-customize/) illustrate the resize interaction.

Keep the pencil and gear fixed above system navigation. Scroll the grid independently. Wrap long labels and grow rows for large fonts. Preserve 48 dp touch targets. Reduce padding first if space is tight. If two targets physically cannot fit, use a single column temporarily and retain saved sizes. Never widen the shade.

## Suggested starting layout

| Row | Extended 1×2 | Compact pair, left then right |
| --- | --- | --- |
| 1 | Reading mode · Paginated or Vertical scroll | — |
| 2 | — | Brightness, Orientation |
| 3 | Tap to turn | — |
| 4 | Volume keys | — |
| 5 | — | Keep awake, Bookmark |
| 6 | Page turn · current style | — |
| 7 | Auto-scroll | — |
| 8 | — | Speech settings, Visual options |
| 9 | Replacements | — |
| 10 | — | Export notes, Book details |

This example fits 14 tools in ten rows. Keep tool identity independent of position and size. Show the actual current value. Preserve existing availability rules and keep temporarily unavailable tools distinct from off toggles.

## Proposed interaction

1. **Open and close.** Tap the ellipsis to slide the shade in. Back, a second tap or an outside tap dismisses it. Consume the dismissal gesture so the underlying book and slider never receive it. Restore focus to the ellipsis.
2. **Use a tool.** A toggle changes state and leaves the shade open. A command or picker dismisses it and opens its surface. Page turn opens the style picker. Resizing never changes what tapping does.
3. **Edit.** Tap the pencil. Show names for all tools in the editor. Select a tile and drag its edge handle to expand or shrink it. Offer equivalent Expand, Shrink and Move actions without dragging. The gear opens reader settings.
4. **Repack.** Preserve reading order. An expanded tile starts on a fresh row if needed. Move following tiles forward and leave a half-row gap when necessary. For example, expanding Brightness gives it a full row. Orientation moves to the next row and stays compact. Shrinking Brightness restores the pair.
5. **Save.** Done persists order and size per tool across books and restarts. Cancel discards edits. Keep existing toolbar assignments and expose unused tools in the editor. Never drop a saved preference because a tool is unavailable in one mode.

Give every tile an accessible name, role and current state at both sizes. Offer a long-press name tooltip for compact tiles. Announce size changes in the editor. Test with TalkBack, light and dark themes, long translations and large text.

## Pre-implementation editor review

The [Pixel editor study and mockups](Pixel-editor-study.md) record the Android 17 observations and proposed full-screen editing flow. Placement is exclusive. Each tool belongs to one bar, the shade or Available. Review the slot, swap and save behaviour before implementation. The ordinary shade stays half-width.

## Implementation option · Reuse AOSP Quick Settings code

Doxa may be able to copy or adapt parts of the AOSP Quick Settings shade and tile editor directly. Before writing new Compose components, compare these two files from the same SystemUI revision.

- **Shade.** Inspect [Tile.kt](https://android.googlesource.com/platform/frameworks/base/+/c26b84048385a9c915a403a5b28e3cf4fe107a72/packages/SystemUI/src/com/android/systemui/qs/panels/ui/compose/infinitegrid/Tile.kt) for compact and expanded tile rendering, state colors and animated corners.
- **Editor.** Inspect [EditTile.kt](https://android.googlesource.com/platform/frameworks/base/+/c26b84048385a9c915a403a5b28e3cf4fe107a72/packages/SystemUI/src/com/android/systemui/qs/panels/ui/compose/infinitegrid/EditTile.kt) for selection, resize handles, drag-and-drop reordering and the way tiles move to make room.

Try one toggle and one picker in a two-column prototype. Check whether the borrowed components can resize and reorder both tools using Doxa’s state and public Android APIs. Keep the half-width overlay, reader behavior and saved preferences under Doxa’s control. If a component depends heavily on SystemUI services or internal APIs, use its behavior as a reference and implement that part locally.

For any code brought over, record the upstream path and commit, retain applicable license and attribution notices, and document local changes.

## Acceptance checks

- At 360, 412 and 432 dp, measure 180, 206 and 216 dp respectively. Repeat in landscape and split screen. Check odd pixel widths within half a pixel.
- Compare settled captures before, during and after opening in both modes. Except for the shade, its shadow and the trigger state, visible content must line up exactly. Verify no new pagination pass.
- Resize an active toggle and a picker in both directions. Check the label, state, order, focus and action. Restart and verify saved sizes. Cancel a second edit and verify no change.
- Test a short window with enlarged text. Reach the last tile and both footer actions. Check that scrolling or dismissing cannot turn a page, scrub progress or move the carousel.

## Questions for reviewers

- Which unfamiliar icons should start expanded, even if the last row moves below the fold?
- Is the difference between an off toggle and a command clear enough without text?
- Is stable order worth occasional gaps after resizing? Try expanding the right tile of a pair.
- Should a tap on another toolbar action dismiss the shade first or invoke that action immediately?

## Implementation record

1. **Layout and persistence.** Store ordered IDs by location and remember tile width independently. Import current toolbar placements. Repack temporary overflow without rewriting saved positions. The catalogue can change without editing the movement logic. Architecture, both debug APKs, 268 EPUB tests and 3,223 up-to-date shared tests passed, including six layout and persistence tests. No live UI changes yet.

2. **Live shade.** A right-half overlay takes actions from the same catalogue as the bars. The existing customization entry remains until checkpoint 3. Both debug builds, architecture, 269 EPUB tests and 3,223 shared tests passed. Pixel Test #1040-1044 checked a toggle, outside dismissal on the seekbar, reading mode picker, vertical availability and Back. The uncovered paginated crop matched across opening and the whole overview matched after dismissal. Returned to page 94/271 and verified the starting text.

3. **Exclusive editor.** Pixel Test #1045-1049 passed an instrumented toggle and picker using synthetic action IDs, Brightness from the shade to the top then bottom bar, Undo, Done, a process restart, dragging back, resizing, discarding the draft and restoring the original layout and reading crop. Both APKs, architecture, 272 EPUB tests and 3,223 up-to-date shared tests passed. Placement is independent of action callbacks. Keep a single definition per action when the unified settings project changes the catalogue.

4. **Variable catalogues and smaller windows.** Exclude unavailable actions before calculating visible capacity. Merge saved placements back into the edited order when the editor closes with Done. Temporarily overflowing bars scroll in the editor. Translated the editor and shade labels across the 19 supported translations. The baseline check found zero new issues. Architecture, both debug builds, 277 EPUB tests, 3,223 up-to-date shared tests and the Pixel Test #1078 toggle and picker instrumentation passed. #1077 verified the original reading crop. Narrow windows have automated layout coverage. Landscape, enlarged text, RTL, TalkBack and language review still need hands-on coverage.

5. **Preview placements before release.** Draw the proposed rows above the existing hit targets so tiles cannot chase the pointer. Use the same movement rules as Done, including a preview at both ends of a swap. Scroll the destination list at its edge, reveal the selection after a move or Undo and announce tile size changes. Animate foreground, background and corners together. The catalogue remains independent of the preview.

   Signed production a344d120 is the pre-preview reference. Pixel Test #1098-1101 checked the installed digest, reopened War and Peace and matched the reading crop after dismissing the shade. Debug #1102-1106 exercised a reorder, an edge drag and Undo. A partially clipped selection prompted the reveal change. #1107 passed all three instrumented cases including moving from first to last in a 24-control list and undoing, then matched the original reading crop. Both debug builds, architecture, 281 reader tests and 3,223 shared host tests passed. Keep the remaining accessibility and window checks above on the acceptance list before the optimization pass.

6. **Accessibility and constrained layouts.** Pixel Test #1111 passed five instrumentation tests including ten half-width checks on the actual shade content. The harness used 1 px/dp at 321, 360, 412, 432 and 801 dp, 320 dp high, LTR/light at 100% text and RTL/dark at 200%. The last tile and both footer commands remained accessible. At 321 by 340 dp the editor kept both bars, resize, Move and Done accessible. Use named icon buttons for short windows and enlarged text. Compact pickers expose their current values. Both panes have accessibility titles.

   Architecture, both debug APKs, 281 reader and 3,223 shared tests passed. Discard #1109 (host log encoding) and #1110 (test source encoding). Physical rotation, OS split-screen chrome, native-language review and spoken TalkBack output are distinct from constrained Compose layout and semantic assertions.

   Live TalkBack on Pixel Test (#1114) moved keyboard focus from Cancel to Text Formatting. Enter selected that action and exposed Move and Remove. Verified that TalkBack was active during the check and restored the original service list and accessibility flag afterward. #1115 returned to the starting readers. This check did not capture audio.

7. **Resize and direct bar movement.** Select a shade tile to reveal a named resize arrow. A tap changes the width without a swipe near the Android back gesture edge. The arrow mirrors with the layout direction and still supports dragging. The shade uses stable tool IDs to animate size and position over 180 ms. Drag a visible bar tool directly, or hold a tool in the scrolling lists before dragging it onto a bar. A crowded, scrollable bar retains hold-and-drag so the list remains scrollable. Drop on an occupied slot of a full bar to swap. Keep the Move dialog, add buttons, accessibility actions and Undo. No tool names or placement IDs changed.

   Discarded #1146. Animating a long-distance move broke scroll-to-selection. Recreate the animated layout on order changes and keep it stable for resizing. Pixel Test #1147 passed all six checks including direct bar drag, tap resize in both directions, long-list Move and Undo and compact RTL. Architecture, 12 focused tests, 3,223 shared tests and debug APKs passed.

   Pixel Test #1151–1153 opened the live shade and editor in landscape at 2244 by 1008 px. Confirmed both bars, tile lists, Cancel and Done. Returned to portrait, checked the orientation settings and original reading crop, and left Test active.

8. **Tile appearance and compact names.** The shade and editor share a 44 dp icon circle, title and optional current value for wide controls. Switches supply On or Off when there is no explicit value. Resizing uses a spring. Show compact labels is off by default. In short windows use the text icon in the editor header. The option participates in Undo and discard. Done writes it with the layout in one preferences edit, leaving the placement encoding unchanged. Available actions keep visible names. Compact tiles retain their accessibility names and live tooltips in both states.

   Architecture, both debug APKs, 13 focused tests and 3,223 shared tests passed. Regenerated localization catalogs and verified zero new baseline issues. Pixel Test #1176 passed seven instrumentation tests including label visibility, wide values, RTL, drag and resize. #1177 and #1178 checked the live shade, label preview and Undo on Accel World 28. The prototype's drag targeting and animated insertion remain separate follow-up work.

9. **Drop targets.** Choose the nearest possible centre of the dragged control by packing successive prefixes of the destination in source order. Include measured heights and the scrolled origin, mirror columns for RTL and respect wide tiles. Bars get 12 dp of leeway while full bars still require proximity to a real button. Architecture, debug APKs, 14 focused and 3,223 shared tests passed. Pixel Test #1180 passed seven instrumentation checks.

10. **Animated drag and resize handles.** During a drag, keep the original controls mounted for gestures and slot measurement. Spring the visual copies into prospective order within each list and bar. Close the source gap and preview swaps at both ends. Only release writes to the draft. Cancellation leaves Undo unchanged. Non-scrolling lists and bars accept direct dragging. Hold before dragging in scrolling lists to preserve scrolling. Edge scrolling requests frames only while movement is possible.

    A 34 dp circular chevron overhangs the tile by 4 dp with a nominal 48 dp button. Compact handles face the other column. Wide handles point toward the start. Selection no longer adds a row below the control.

    Discarded Pixel Test #1181 because the held drag never idled. After limiting the edge scroll loop, #1182 passed all eight checks including a held insertion preview and cancellation. #1183–1184 verified live compact and wide handles, expansion and Undo, restored the original reading crop and returned to production. Architecture, both debug APKs, 14 focused and 3,223 shared tests passed.

    Pixel Test #1186 passed all eight checks including direct measurement of the circle edge. Discard #1185 which inferred the circle centre from the panel-clipped button bounds. Architecture, debug APKs, focused and shared tests passed.
