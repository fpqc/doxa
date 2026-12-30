# Doxa settings and reader tools

**[Current Android settings guide](../../guides/settings-guide.md)** covers the current menu structure, tool behavior and design references. The original proposals below remain a design record. The guide takes precedence for current behavior.

Original Android inventory at `6944e431`. The implemented checkpoints below take precedence over the remaining proposals. The inventory covers user choices and commands, including the ones accessible only inside a book. File contents, credentials, positions, caches, migration flags and transient dialog state are outside the catalogue.

## Searchable Android settings

The unified catalog indexes individual control labels under reachable pages. Search uses translated labels and English fallbacks. Settings owns navigation and scrolling. Reader shortcuts keep their modal presentation and share the controls and preference writers. The main speech page exposes paragraph grouping directly. The compact picker keeps Advanced. See [Voice and speech](../../guides/voice-and-speech.md) for playback behavior and the design audit.

OSS Debug and architecture verification passed. The targeted suites passed 107 host checks. Pixel Test #1846 compared installed speech engine catalogs. Pixel Test #1848 passed 13 settings tests including paragraph search, speech controls, the inline reader pages and the rule editor. These checks did not audition speech or measure live audio handoff.

## Implemented reader controls

Aa opens Character, Paragraph and Reading themes at the last visited tab. New books start in local scope. The drawer enters from the selected bar or from the right for a shade tile, with the handle on the free edge. The settings guide describes the current hierarchy.

Replacements uses the same drawer edges. Each tab edits one scope at a time. Prefer local rules for book-specific names. Reserve global rules for consistent library-wide problems, such as a speech engine mishandling a symbol. Confirm global saves by default. A reader can turn off confirmations when saving and restore them in either global list. Old per-title exclusions no longer suppress global rules. A book can still disable its own local rules.

Speech edits do not reflow text. Save each display edit to storage immediately and update the reader once on close. The layout key depends on the active rules, so disabled drafts and reverted edits do not trigger repagination. Other books use the updated rules when opened.

Shelf scope remains a design question. Resolve precedence and books on multiple shelves before adding it.

The default shade starts with Brightness. Page layout & display is optional. Retain customized tile sizes and placements. The formatting drawer keeps the paginated overview and slider in place behind it.

Page layout & display groups Orientation, Page spread, Page turn style and Hide images first. Status bar and its position, Navigation slider (On, Off) and System UI follow. A long press on Orientation highlights that setting once the sheet opens. Read Aloud opens a dedicated sheet, so its heading gets the cue. Opening the same destinations directly does not flash them.

**Checkpoint 6.** Formatting options opens Character, Paragraph and Reading themes using the same panels as Aa. Library edits are global. Reader settings use the active book and saved scope. Architecture and debug builds passed with 105 app, 128 shared and 25 queued Pixel tests, including all three pages in both scopes.

**Checkpoint 7.** Reader controls groups pages, controls and words. Custom fonts moved to Formatting options. Direct links use the same dialogs as the reader, preserve the drawer tab and open global rules from the library. PDF direction round-trips independently. Architecture and debug APKs, 105 focused app tests plus the two Android settings classes by exact name, 129 shared tests and 26 Pixel Test checks passed. All three formatting pages opened from the gear and Back restored the same spread.

**Checkpoint 8.** [Android settings guide](../../guides/settings-guide.md) documents the menu and suggested layout. Only fresh text layouts start with labels and the suggested placements. Restore in the editor previews the change. Keep Screen On shares a Settings panel with brightness. Architecture, debug APKs, 129 app and 129 shared focused tests, 28 Pixel Test checks passed. Discarded interrupted library run 1356. The repeat showed Global Format and reopened the same spread. Queued editor preview and Undo restored the custom layout and the reader returned to pages 4-5 at 35.7%. Review the defaults before any forced reset.

**Checkpoint 9.** Settings rows and search results share destination-specific icons. Labeled rows retain a single accessible target and Paragraph mirrors in RTL layouts. Architecture and debug APKs, 129 app and 130 shared focused tests and 37 Pixel tests passed including nine settings semantics checks. The preceding signed 48c88ce3 build opened War and Peace in production on the Pixel.

**Checkpoint 10.** Quick controls distinguish portrait and landscape locks, stopped and active speech, and active keep-awake and guide states without relying solely on color. Bar orientation reports a switch with a separate hold action. Architecture and debug builds, 129 app, 130 shared and 38 queued Pixel tests passed. Request 1369 opened the shade, previewed the layout, undid it and returned to the original spread.

**Checkpoint 11.** Release-only label fix. While testing signed 907d6010 on the Pixel, the editor link fell back to Reader toolbar. Preserve settings_hub_* resources resolved by name. Release lint, architecture, 10 app and 59 shared settings tests passed. The optimized APK now includes all 270 Settings strings and the expected Customize reader controls title.

## Styles and Apply to shelf

See the [settings guide](../../guides/settings-guide.md#which-books-will-i-change) for the copy and Global override rules. Copy from Aa to a book or shelf, or choose a source book from the shelf menu. All three paths share preview and Undo. A copy writes independent local values for the selected tabs. No continuing relationship exists between books or shelves. Layouts are prepared on demand. Named presets remain a future option.

**Checkpoint 12.** The default shade groups Rotation and Spread, Reading mode, Bookmark and Keep awake under Brightness. Vertical replaces Spread with access to Auto-scroll. Hold Rotation or Spread for the matching Page layout & display field. The title opens File information. Keep saved placements and filter only the live layout. Architecture, 101 app and 70 shared tests, debug APKs and 24 Pixel checks passed (#1379).

**Checkpoint 13.** Wide Brightness previews directly in the shade window and saves on release. The start follows System. The icon opens full controls. Compact tiles show labels and values in the button. Architecture, both debug APKs, 102 app and 70 shared tests passed. Pixel #1383 passed 25 tests, including full-track and partial drags, accessibility progress and System. #1384 opened both default layouts and restored the original customized spread. In landscape the last row needed scrolling.

**Checkpoint 14.** Keep compact names in the editor and drag preview regardless of the pending shade label preference. Done applies the choice, Cancel discards it. Architecture, 102 app tests, 70 shared tests and debug builds passed. Pixel #1385 passed 25 tests, including saved-off editor labels, invariant switch geometry and the final shade.

**Checkpoint 15.** Compact labels move beside their icons when space permits. Only the brightness track requests Android gesture exclusion. System shows a track and handle. Architecture, both debug APKs, 102 app and 70 shared host tests passed. Pixel #1389 passed 26 checks including the exact exclusion rectangle. #1390 verified the default shade in portrait and landscape, a right-edge swipe to 62%, restored preferences and a matching two-page reading crop.

**Checkpoint 16.** BookStyles models 13 independent fields, sparse global overrides and reversible local copies. Resolve direct shelf members once by stable ID. Skip the source, children, unsupported formats and duplicates. One preferences edit, no background pagination. Tested override removal, custom fonts, skips, conflicts and restoring missing fields. Architecture, debug APKs, 144 app and 70 shared tests passed. UI follows.

**Checkpoint 17.** Styles separates editing scope from rendering in both native modes. A Global override affects only the fields changed or pinned. Local edits are preserved under visible override markers, with a debounced notice. Clear individual fields or the current tab. Architecture, both debug APKs, 145 app and 70 shared checks plus 27 queued Pixel checks passed (#1391).

**Checkpoint 18.** Aa copies a style to another book or a shelf. The shelf menu also offers a source picker. Preview direct members, skip existing local changes by default on shelves and undo the batch from the receipt. Copies exclude Global overrides and never follow later edits. Architecture, debug APKs, 145 app, 70 shared and 28 Pixel checks passed (#1392), including Apply and Undo for all three routes.

**Checkpoint 19.** Put overrides inside scrollable controls, clarify the scope labels and verify that edits to the source or one recipient cannot propagate to another. The landscape reading crop matched after closing Styles (#1395). Architecture, 146 app and 70 shared tests, debug APKs and 28 Pixel checks passed (#1396).

**Checkpoint 20.** Local edits to a shared custom theme create a separate swatch. Delete is only available outside the local editor. Library theme management still edits shared definitions. Updated the copy and Global overrides guide. Architecture, 146 app tests, 71 shared tests including a custom theme ID collision, both debug APKs and 28 Pixel checks passed (#1397).

## Where readers enter

Android OSS groups settings under Formatting options, Reader controls, PDF & Comics, App & Library, Speech & AI, Storage & Privacy and Help & About. Sync & Account is conditional. The library navigation drawer and the reader shade gear open the same searchable root. Reader shortcuts open their controls directly over the book. The library also has shortcuts for app theme, custom fonts and AI keys when available.

## Formatting options · one button, three sections

**Main menu** — Open Settings → Formatting options. This is a single entry in the existing Settings root. It opens a list of three separate destinations, each with its own page, search results and Back behavior.

**Quick menu** — Tap **Aa** from the book. Open one panel over the live page, using tabs for those same three sections. Keep the scope indicator and the preview in place while switching tabs.

```text
Main Settings                         Quick menu over the book
└─ Formatting options                 ┌──────────────────────────────────────┐
   ├─ Character                 →     │ This book’s style ▾      Reset  ⋮  ×│
   ├─ Paragraph                 →     │ Character   Paragraph   Reading themes│
   └─ Reading themes            →     │                                      │
                                      │ Controls for the selected tab        │
                                      │ Use default           More options   │
                                      └──────────────────────────────────────┘
```

- Start on **Character** on first use. Remember the last deliberately selected quick tab across closing, rotating, restarting and opening another book on this device. A direct visit from Settings or search should not overwrite the quick button's memory.
- Open on the book’s local values. The scope selector chooses the editing target. Reading themes use global defaults for each missing local field. Use global defaults clears the book’s theme and texture choices. Character and Paragraph overrides stay in force for their fields until cleared. Preserve local edits underneath it.
- Copy selections once, without incorporating overrides. Local custom theme edits create a separate swatch. Shared fonts, textures and library theme management remain device resources.
- Character controls the glyphs. Paragraph controls the arrangement of lines, blocks and margins. Reading themes controls the reading surface. Keep app colors and the app font elsewhere. Use the reference image for grouping. Kerning, glyph scaling, baseline shift, hyphenation and other new typesetting features are outside this inventory.
- Fixed-layout PDF pages keep a direct Reading themes shortcut. In a generated text view, use the three-tab Aa panel. Opening a fixed-layout PDF must not erase the last text tab.

## Original inventory and proposed hierarchy

Each row lists existing choices at its proposed permanent address. The grouping and names are proposals. **Device** stays on this installation. **Reader** means a reading default, with separate text and PDF values where they already differ. **Book** means an existing document-specific choice. **Live** means a command or current session. A shared page does not require shared storage.

### 1. Formatting options

| Submenu and quick tab | Existing controls | Proposed edit scope |
|---|---|---|
| Character | Original, bundled or imported font, size, weight and letter spacing. Link to the shared custom font manager. | This book’s style by default |
| Paragraph | Publisher/default, left, right or justified alignment, line height, paragraph gap, horizontal and vertical margins, two-page gap | This book’s style by default |
| Reading themes | System, built-in and custom themes, background and text colors, light/dark appearance, texture selection/import and transparency. PDF adds original colors, reverse-color algorithm and preserve image colors. | This book’s style by default |

### 2. Reading

| Section | Existing choices to bring together | Scope |
|---|---|---|
| Page layout | Paginated or vertical, left-to-right or right-to-left pagination, Auto / Single / Two pages where supported, standalone first page for PDF and a link to Paragraph for text spread gap | Reader by format |
| Illustrations | Image size and hide images. Preserve book-specific image sizing. | Text reader and book where supported |
| Text replacements | Rules can change the displayed text. Apply the final enabled set when leaving the drawer. | Library and book |
| Page turns | Tap to turn, volume keys for text paging or scrolling, page animation on/off and Classic Curl / Rolling Curl where available. Present animation as one Off / Classic / Rolling choice. | Reader |
| Screen | Follow system / portrait / landscape, system brightness or manual level, keep screen on | Device, preserve format-specific keep-awake values |
| Bars & progress | System bars always / with controls / hidden. Text reading progress always / with controls / hidden and top / bottom. PDF page number overlay, tab strip, top and bottom toolbar visibility | Reader by format |
| Reading guides | Perception lines on/off, color, opacity, width and inset | Text reader |
| Auto-scroll | Speed, min/max, slider control, musician mode and local settings. Start, pause and stop stay in the reader. | Reader and book, separate text/PDF profiles |
| PDF & comics | Vertical page gaps, lock panning, saved scale/offset and scroll lock. Split workspace, pane orientation and document selection remain contextual. | Reader, book and live |

### 3. Controls & shortcuts

| Section | Existing choices to bring together | Scope |
|---|---|---|
| Customize controls | One editor for top, bottom, shade and available tools, order, compact/wide, optional compact labels, undo, cancel, save and reset. Separate text/PDF layouts. Keep PDF visibility controls linked to Bars & progress. | Device by format |
| Navigation | Navigation slider in Visual options. Obsolete per-book values are discarded. | Global across EPUB and PDF |
| Text selection | Online dictionary preference and external dictionary, translation and search apps | Device |
| Highlights | Text highlight style and palette, PDF preferred highlight style and custom highlight colors | Reader by format |
| PDF markup | Stylus-only, pen/highlighter variants, palettes, color, thickness, highlighter snap, text font, size, foreground, background, bold, italic, underline and strike-through. Keep tool and text dock positions in the editor. | Device and editor state |
| Text recognition | OCR language and existing book language choice. Start OCR from PDF tools. | PDF default and document context |

### 4. Read Aloud & audio

| Section | Existing choices to bring together | Scope |
|---|---|---|
| Engine & voice | Device or supported cloud engine, installed voice, cloud speaker and language filter, favorites, sample text and voice preview. Link to credentials under Services. | Reader and Listen have separate saved choices |
| Playback | Speed, pitch, Sync, controller size (small, medium, large). Expose Sync in the controller as today. Pause, previous, next, return to speech and stop remain live commands. | Reader and live |
| Pronunciation | Speech-only rules, master switch and optional local rules. Enabled global rules run first for every book. | Library and book |
| Listen & narration | Source selection per title, authored narration where present, audiobook or synthetic speech where supported, playback rate including overlay rate and separate Listen voice preferences | Book and player |
| Sleep timer | Saved custom durations. Start, cancel and stop at end of chapter stay in the player. | Device presets and live timer |

### 5. App & library

| Section | Existing choices to bring together | Scope |
|---|---|---|
| App appearance | System/light/dark, standard/medium/high contrast, dynamic or seed color, custom themes, separate light/dark text dimming, interface font and the shared custom font manager for import, inspection and removal | Device |
| E-ink | Enable profile, monochrome/color panel, paper/ink appearance, periodic ghost refresh where supported. Suppress unavailable motion effects while retaining the chosen style. | Device only |
| Language & startup | App language, Home or last reading session, tabs | Device |
| Library display | Section, shelf/list or grid choices, pins, sorting by recent, date added, title, author, percent or size, search inside files, file type, folder, reading status and tag filters. Retain these controls in the library. | Remembered library state |
| Imports | External opens (ask, keep, delete or temporary), strict file filtering, PDF filename as display name, last source and shelf selection | Device and library |
| Folders & catalogues | Local folders, scan and sync choices, OPDS catalogues and download destination. Keep add, scan, import and removal in the source manager. | Library |

### 6. Services & privacy

| Section | Existing choices to bring together | Scope |
|---|---|---|
| AI features | Hide reader AI, provider keys, common model or separate dictionary, summary and recap models. Keep provider availability checks. | Online builds |
| Speech services | Cloud speech key, model and voice service setup. Shared key management for Gemini, Groq and Fish where supported. Link here from Engine & voice. | Online builds |
| Accounts & sync | Sign in/out, cloud sync, folder sync, selected roots and storage choices, device management where enabled. Preserve the existing build and entitlement checks. | Conditional, absent from the normal OSS hub |
| Privacy | Screen capture protection | Device |
| Storage | Clear book cache, clear generated text views and, where supported, clear cloud data stored locally. Show consequences and confirm separately. | Device maintenance |

### 7. Help & about

| Section | Existing choices to bring together | Scope |
|---|---|---|
| Help | Feedback, support project and About | Build-dependent links |
| Diagnostics | Export logs, FPS overlay, marketing theme, panel detection and speech-bubble detection tests. Retain each build gate. | Developer tools |

Keep the Settings search index aware of old names such as *EPUB & Text*, *Visual options*, *Speech & AI*, *Page spread*, *Sidebar*, *Replacements* and *PDF & Comics*. Search results should identify both scope and format. A result should open the actual field, with the current value visible.

## Initial proposal for default controls

The default should fit a phone in portrait and leave the overview as large as possible. Keep Back, title, narration when available, overflow, Edit and Settings as fixed navigation. The existing EPUB slider already opens Contents. One tool on the optional bottom bar adds a full row of height, so leave it empty by default. Allow readers to populate it. Place every adjustable tool once per format. If a bar shrinks, move its overflow into the shade for that window only.

```text
EPUB & text                            PDF & comics
← Book       Search   Aa   Read   ⋮    ← File       Search   Edit   Read   ⋮

[ Visual options                 ]     [ Reading mode                   ]
[ Brightness    ][ Orientation   ]     [ Brightness    ][ Theme         ]
[ Reading mode                   ]     [ Page spread   ][ Orientation   ]
[ Bookmark      ][ Keep awake    ]     [ Bookmark      ][ Keep awake    ]
[ Gestures      ][ Replacements  ]     [ Tap to turn   ][ Lock panning  ]

Edit                      Settings     Edit                      Settings

Contents ─────────●──────── 42/160     Contents ─────────●──────── 42/160
```

This diagram records the original alternatives, including the proposed PDF toolbar. The current Android text layout uses labeled compact buttons initially. See the guide for current placements.

**Which buttons earn a place?** A movable tool should perform a frequent reading action or offer a focused adjustment with immediate feedback. A destination that only opens a settings category, manages files, edits rules or configures integrations belongs in the menu for that task. A tile that opens a useful picker can stay neutral. Coloring it as active just because the user has a preference would make almost everything look switched on.

**Every tile has one tap target.** Single-column means compact width. The same tap works on a wide tile and in either bar. Widening adds a label and current value. A switch shows active color only while on. A picker shows the value with its icon and accessibility description. Commands are neutral unless there is a running session. A disabled control explains why. A long press can offer details where meaningful, with an equivalent accessible action. Keep play-button hold for Sync and editor long press for dragging.

## Catalogue decisions

Top, Shade and Optional are proposed placements. Optional means available in the editor. Fixed, Settings, Document and Context are excluded from the movable catalogue. The last column gives a destination for excluded commands and describes the feedback for retained tools. The IDs below refer to the existing definitions unless marked new. Text includes generated text views where applicable.

### Shared and text controls

| ID | Proposed placement | Single-column tap or replacement | Feedback and scope |
|---|---|---|---|
| `search` | Top | Open search in the current document | Neutral. Preserve search return behavior |
| `format` | Top, text | Open Aa on the last Character, Paragraph or Reading themes tab | Neutral. Wide shows last tab and scope. One placement for all three |
| `tts_controls` | Top | Start Read Aloud, or stop an existing session | Use the current start/stop icons and labels. Play/pause belongs to the controller |
| `reading_mode` | Shade, wide | Choose paginated LTR, paginated RTL or vertical where supported | Show current value. Disable when switching would interrupt speech |
| `brightness` | Shade | Open system brightness switch and manual slider | Show System or percent, never jump to a preset |
| `theme` | Merged into Aa for text, Shade for PDF | Open Reading themes directly on fixed-layout PDF | No duplicate text tile. Show current swatch and name on PDF |
| `page_spread` (new) | Shade | Pick Auto, Single or Two pages in either reader | Show selected policy even when Auto resolves to Single. Paginated only |
| `screen_orientation` | Shade | Lock the current axis or return to System | Hold to open Visual options at orientation above page spread |
| `bookmark` | Shade | Add or remove the bookmark at the displayed position | Filled when bookmarked. Offer Undo on removal |
| `keep_screen_on` | Shade | Toggle keep awake | On/off |
| `tap_to_turn` | Gestures | Open Gestures | Toggle taps in paginated mode |
| `volume_scroll` | Merged into Gestures | Same dialog | Toggle volume navigation |
| `auto_scroll` | Shade in vertical mode | Start or stop automatic scrolling | Running state and speed. Respect speech and mode restrictions |
| `page_turn_anim` | Visual options | No standalone tool | Rolling Curl, Off, Classic Curl |
| `perception_lines` | Optional, text | Toggle the guides using saved values | Change from today's sheet-only tap. Details adjusts width, inset, opacity and color |
| `tts_settings` | Read Aloud | Hold Read Aloud or use the large controller gear | Compact controllers omit the gear |
| `ai_features` | Optional | Open actions for this text or book | Neutral. Only with reader AI available and enabled. No automatic submission |
| `toc` | Fixed beside slider | Open the existing sidebar with contents and saved items | If the slider is hidden or unavailable, expose the same command in the overflow. Never strand navigation |
| `slider` | Visual options | No standalone EPUB tool | Global switch |
| `visual_options` | First wide tile in the EPUB shade | Open Visual options | Neutral. Keep the label visible by default |
| `dictionary` | Settings | Choose external handlers in Text selection | Actual lookup, translation and web search belong on selected text |
| `book_replacements` | EPUB drawer | Open Replacements on the last tab, initially Read Aloud | Neutral. Local by default |
| `tts_replacements` | Merged into Replacements on EPUB | Read Aloud and Text share the drawer | Standalone speech editor remains on PDF |
| `file_info` | Document | Open details from the book title or document menu | Neutral inspection, no persistent reader setting |
| `export_annotations` | Annotations | Contents then Annotations then Export | No standalone tool |

### PDF-specific controls

| ID | Proposed placement | Single-column tap or replacement | Feedback and scope |
|---|---|---|---|
| `edit_mode` | Top | Enter or leave markup mode | Active while editing. Preserve save and discard prompts |
| `lock_panning` | Shade | Lock or unlock the current view | Show lock state. Preserve zoom and offset |
| `split_view` | Optional | Open split setup or return to the existing panes | Active for a split. Confirm before discarding a workspace |
| `highlight_all` | Optional | Toggle highlighting of selectable text | Active while visible. Never create annotations |
| `ocr_language` | Optional | Pick the recognition language | Show selected language. Changing it must not launch a batch job |
| `reflow` | Optional | Open an existing text view or show creation options | Show current representation. Keep creation explicit |
| `page_management` | Document | Open page manager | Structural editing needs context and undo |
| `share` | Document | Open the share sheet | Explicit file action |
| `save_copy` | Document | Choose a destination and save a copy | Explicit file action |
| `print` | Document | Open print preview | Explicit file action |

The generated text reader adds two contextual actions outside the normal catalogue. **Return to original** is the reverse of Text view and should stay reachable in the document menu. **Delete text view** belongs next to the generated copy with confirmation, never in the quick grid. Before removing any current tile, provide its replacement entry even when bars are hidden. Keep the existing fixed controls for editing, closing, returning to speech and managing playback. Do not add a second Sync switch to the default shade.

## Design decisions and validation order

1. **One editor, two entrances (complete).** Android Settings and the shade pencil edit the same control layout, including widths and labels, without requiring an open book.
2. **Share reader panels (complete for Android text).** Formatting, visual options, screen settings, reading mode, gestures, lookup, perception lines and replacements are linked from Settings. The library targets global formatting and replacements. An open text book supplies its identity. PDF keeps its own direction and writes only changed fields.
3. **Keep controls distinct from settings.** Define each tool once with its stable ID, availability, action, value, accessibility label and optional settings destination. Resolve live state from the reader. The editor should know placement and width only. Preserve the PDF toolbar until feature parity. Add document and selection entry points before retiring shortcuts.
4. **Try the suggested layout first.** New installations begin with labeled compact controls. Saved layouts and legacy placements remain intact. Restore suggested layout changes the editor draft. Undo and Cancel remain available until Done. Defer any forced reset until after review.
5. **Check both directions.** Change a default from the library, override it on one book, edit via a compact button and reopen both books. Check reset, search deep links, Back during speech, small windows, landscape, RTL, TalkBack, offline, e-ink and PDF editing. Confirm no unrelated pagination, lost search, duplicate actions or split storage. Compare settled interaction smoothness before and after.

## Wiring history and regression risks

These findings come from reading the Android and shared code at the stated revision. They are not device reproductions.

- [App navigation](../../../app/src/main/kotlin/AppNavigation.kt) and [Android settings](../../../app/src/main/kotlin/SettingsScreen.kt) already lead to the same [searchable hub](../../../modules/shared/src/commonMain/kotlin/shared/ui/SharedSettingsHub.kt). Keep that route and reuse its filter and navigation history. The [hub definitions](../../../modules/shared/src/commonMain/kotlin/shared/SettingsHubModels.kt) and [Android capability flags](../../../app/src/main/kotlin/AndroidSettingsHubModels.kt) determine which groups appear.
- **Page layout.** Android Settings uses the live text reader picker and Visual options. PDF direction now has separate read and write coverage. Retain cold-reopen coverage of both modes in release checks.
- **Editor compatibility.** Android counts placed, available controls using the live layout. Keep legacy ordering for initial import and keep PDF controls independent.
- **Keep storage semantics explicit.** [Reader preferences](../../../app/src/main/kotlin/epubreader/EpubReaderPreferences.kt), [PDF preferences](../../../app/src/main/kotlin/pdf/PdfPreferences.kt), [markup](../../../app/src/main/kotlin/pdf/data/AnnotationSettingsRepository.kt), [global appearance](../../../modules/shared/src/commonMain/kotlin/shared/ui/SharedAppThemeSettings.kt), [main preferences](../../../app/src/main/kotlin/MainViewModel.kt), [speech rules](../../../modules/shared/src/commonMain/kotlin/shared/ReaderTtsReplacements.kt), [display rules](../../../modules/shared/src/commonMain/kotlin/shared/ReaderWordReplacements.kt) and [Listen voice choices](../../../app/src/main/kotlin/tts/ListenTtsVoicePreferences.kt) are distinct. A common menu should not collapse those scopes. Existing edge-padding fallback, legacy PDF dark mode and historical toolbar migration values are compatibility details, not new switches.

## Main-menu action inventory and original proposed homes

This table maps every declared hub action, including actions excluded from the installed OSS build. Some entries are links, explanations or commands. The comparison is against the definitions at the top of this document.

| Existing action | Proposed destination |
|---|---|
| `TEXT_READER_DEFAULTS` | Reading and Formatting options, split by field |
| `PDF_READER_DEFAULTS` | Reading and Formatting options, PDF sections |
| `READER_TOOLBAR` | Controls & shortcuts → Customize controls |
| `TTS_REPLACEMENTS` | Read Aloud & audio → Pronunciation |
| `LOCAL_OVERRIDE_NOTE` | Inline scope explanation, no separate setting |
| `APP_THEME` | App & library → App appearance and E-ink |
| `LANGUAGE` | App & library → Language & startup |
| `TABS_TOGGLE` | App & library → Language & startup |
| `STRICT_FILE_FILTER` | App & library → Imports |
| `PDF_FILENAME_DISPLAY_NAME` | App & library → Imports |
| `EXTERNAL_FILE_BEHAVIOR` | App & library → Imports |
| `STARTUP_BEHAVIOR` | App & library → Language & startup |
| `SCREEN_CAPTURE_PROTECTION` | Services & privacy → Privacy |
| `CUSTOM_FONTS` | Formatting options | Manage the custom font collection. |
| `SIGN_IN` | Services & privacy → Accounts, gated |
| `SIGN_OUT` | Services & privacy → Accounts, gated |
| `DELETE_ACCOUNT` | Shared definition only, Android does not expose it |
| `CLOUD_SYNC` | Services & privacy → Accounts, gated |
| `FOLDER_SYNC` | Services & privacy → Accounts, gated |
| `DEVICE_MANAGEMENT` | Services & privacy → Accounts, gated debug action |
| `AI_SETTINGS` | Services & privacy → AI and speech providers |
| `HIDE_READER_AI` | Services & privacy → AI features, positive Show reader AI label |
| `TTS_SETTINGS` | Read Aloud & audio → Engine & voice |
| `CLEAR_BOOK_CACHE` | Services & privacy → Storage |
| `CLEAR_REFLOW_CACHE` | Services & privacy → Storage |
| `CLEAR_CLOUD_LOCAL_DATA` | Services & privacy → Storage, gated debug action |
| `TEST_PANEL_DETECTION` | Help & about → Diagnostics, gated |
| `TEST_SPEECH_BUBBLE_DETECTION` | Help & about → Diagnostics, gated |
| `EXPORT_LOGS` | Help & about → Diagnostics, gated |
| `FPS_OVERLAY` | Help & about → Diagnostics, debug |
| `DEBUG_MARKETING_THEME` | Help & about → Diagnostics, debug |
| `HELP_FEEDBACK` | Help & about → Feedback |
| `SUPPORT` | Help & about → Support |
| `ABOUT` | Help & about → About |
