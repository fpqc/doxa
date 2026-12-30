# Editing Doxa's reader controls

**Design study · Pixel 8 Pro · Android 17 (API 37)**
Portrait, 1008 × 2244 px at 360 dpi, about 448 × 997 dp. These are proposed Doxa screens, drawn at the device resolution. Only exclusive placement is settled. The remaining choices are for review.

| Select Brightness | Drag it beside Contents |
| --- | --- |
| ![Brightness selected in Quick settings. Expand, Move and Remove are available below the bottom bar.](Editor.png) | ![The former tile leaves a placeholder. The second bottom slot lights up and the footer names the destination.](Placement.png) |

The dotted flight path explains the gesture in this drawing. Omit it from the app. The two bars are editable previews. The actual book, tabs, seekbar and reading position stay underneath the editor. The half-width shade still opens on the right during ordinary use.

## What the Pixel taught us

From Home in the secondary Test profile, two downward swipes revealed the full shade. A small grid-and-pencil button sat just under the last row on the right. It opened a full-screen editor with a back arrow, a short instruction, an outlined area for placed tiles and grouped choices below it. Back returned to the expanded shade.

| On this Pixel | Consequence for Doxa |
| --- | --- |
| In the shade, active controls used a light blue accent and round-cornered rectangles. Inactive tiles were dark pills. A wide tile could show a secondary line. | Use the reader theme's accent. A picker should show its value when wide. A command should never masquerade as an off switch. |
| Editing muted those state colors. Tapping Flashlight moved the outline and small trailing grip to it without turning it on. The icon stayed compact. | Reserve the accent for the current selection or drop destination. Always name the selected tool in the footer. Give the little grip a generous hit area. |
| Dragging the Wi-Fi grip left shrank it to an icon. Bluetooth slid left. A spare cell remained at the end of that row even though compact tiles existed farther down. Expanding it restored the pair. | Keep the user's sequence. In our two-column grid, leave a gap when a wide tile has to start on the next row. Never pull later tools forward across that tile. |
| Moving Flashlight left displaced Auto-rotate. The outline followed Flashlight. An Undo arrow appeared beside Remove. Undo restored the original order. | Keep the selection on the moved tool. Offer Undo for the last complete edit, including every displaced tile. |
| The catalogue showed small plus badges on available tools. Already placed tools remained dimmed without a plus. | Show only unplaced tools in Available. This saves space in half a window. Keep the source position stable until the drop finishes. |

The live run covered selection, resizing, same-row movement, Undo and Back. It did not test TalkBack, vibration, long lists or rotation. Input was scripted. No animation timings or physical feel were measured. The original tile sizes and order were restored, and the Doxa reading view matched its starting capture. System screenshots stay local because the shade can contain personal information.

## How moving a button should work

1. **Enter.** The pencil opens a draft of the current layout. Keep both bars on screen. Let the two middle lists scroll independently. On narrow screens, collapse Available to one column before reducing touch targets. In short landscape windows use a compact header and keep both destination bars reachable.
2. **Pick up.** Tap to select. Hold the body and drag to move. Drag the selected tile's edge to resize. Once a resize starts, crossing a bar cannot turn it into a move. A normal swipe scrolls the list. Controls never execute while editing.
3. **Shade to top.** Drag Brightness toward the dashed slot after Read Aloud. A placeholder preserves its original space. The tile shrinks to an icon over the bar. Release to insert it and close the gap in the grid. Its previous shade size is remembered.
4. **Top to bottom.** Drag the same icon beside Contents. The bottom bar highlights the insertion point. The footer names the destination, so a thumb cannot obscure the only cue. On release, the top slot becomes free. Empty slot rings indicate capacity. They do not create persistent gaps.
5. **Bottom to shade.** Drag back between two tiles. Show the footprint at its remembered width and preview the resulting rows. Release to commit this one move to the draft. Releasing outside a valid target cancels just this gesture.
6. **Remove or add.** Remove returns the tool to Available. The plus on an available tool opens the same destination chooser as Move. Dropping on Available also removes a placed tool. No tool occupies two places.

### What if the bar is full?

Show a swap preview only over an occupied, movable button. For example, show **Swap Brightness with Search** and preview Search in the old shade slot. A move from Available sends the displaced button to Available. For a bar-to-bar swap both tools must be eligible. Never silently evict a tool. Fixed controls and invalid destinations reject the drop.

Measure capacity after reserving safe insets, Back, a readable title and the shade button. Keep at least 48 dp per interactive control. A temporary loss of space may move excess icons into the shade for that window only. Restore their saved placements when space returns. Keep the navigation slider itself out of the drag targets. Preserve any existing slider toggle assignment.

### Editing without dragging

**Move** offers Top bar, Bottom bar, Quick settings and Available. Choose a position by its neighbours, such as “After Contents”, or a named swap. Announce the result and keep focus on the tool. Offer Expand or Shrink only in the grid. Tapping a free slot should open a tool picker for that slot. Give every icon a name even when its label is hidden.

**Done** saves one layout across books. **Cancel** discards the draft. Back first cancels a drag or dismisses a chooser, then offers to discard unsaved edits. Undo reverses one completed operation. Keep the editor open when a tool changes position.

## Implementation notes for the prototype

The pinned AOSP [Tile.kt](https://android.googlesource.com/platform/frameworks/base/+/c26b84048385a9c915a403a5b28e3cf4fe107a72/packages/SystemUI/src/com/android/systemui/qs/panels/ui/compose/infinitegrid/Tile.kt) separates state colors and animated shapes. [EditTile.kt](https://android.googlesource.com/platform/frameworks/base/+/c26b84048385a9c915a403a5b28e3cf4fe107a72/packages/SystemUI/src/com/android/systemui/qs/panels/ui/compose/infinitegrid/EditTile.kt) uses grid spans, placeholders and a removal target. Its drag-time header differs from the selection and Undo controls observed on this phone. Use public Compose APIs and Doxa's own callbacks.

Start with [reader tool IDs](../../../../modules/shared/src/commonMain/kotlin/shared/ReaderToolbarModels.kt), [existing customization](../../../../modules/shared/src/commonMain/kotlin/shared/ui/SharedToolbarDragDrop.kt) and [Android bar eligibility](../../../../modules/shared/src/mobileMain/kotlin/shared/ui/SharedMobileEpubChrome.kt). Existing hidden, bottom and order preferences cannot express the whole draft. Explicitly distinguish Available from shade placement and remember shade width separately. Preserve customized bars on first open. Check each action has a working bar callback before allowing a drop. Nothing in this review changes PDF controls.

First prototype Brightness and Keep awake. Verify that moving the picker and toggle cannot open settings or change power behaviour. Test a full bar swap, undo, relaunch, large text, RTL and TalkBack. Check the underlying page and pagination identity before and after cancellation in both modes.
