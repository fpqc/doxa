# Doxa settings guide

Open **Library → ☰ → Settings** or use the **gear** in the reader shade. Both open the same menu. The library drawer also links directly to App Theme, Custom Fonts and AI keys when available. Search for the thing you want to change, such as *curl*, *tracking*, *volume* or *pronunciation*. Search results open a page or control. Selecting a result never runs a destructive command.

## Five things to try

| I want to… | Go here |
| --- | --- |
| Fix a cramped book | Tap **Aa → Paragraph**. Check **This book’s style** before changing margins. |
| Give a series the same look | Open the shelf menu, tap **Apply style to shelf…** and choose a source book. |
| Stop a landscape spread | **Reader controls → Page layout & display → Page Spread → Single**. Auto uses one page in portrait and two in landscape. |
| Correct a pronunciation without changing the printed text | From a book, open **Speech & AI → Speech replacements** and check **Local rules**. |
| Try the suggested toolbar without losing my own | Open **Reader controls → Customize reader controls** or the shade pencil. Tap the reset arrow, inspect the preview, then **Undo** or **Cancel**. **Done** saves it. |

## Which books will I change?

**Aa opens Styles.** Start with **This book’s style** to adjust Character, Paragraph or Reading themes. Aa remembers the last tab. Switching the editing scope alone changes nothing on the page.

**To copy a style**, open the book that looks right. In **Aa → ⋮**, choose another book or a shelf. You can also start from the shelf menu and choose a source book. In the preview, select the tabs to copy and check how many books will change. Shelves skip books with local changes by default. Tap **Apply** and use **Undo** on the confirmation before dismissing it if you change your mind.

Only current, direct members that use the text reader are eligible. Doxa skips the source and counts each book once. A copy is independent. You can change the original, move a book or add another volume later without changing the copies. Repeat the copy to include new volumes. Imported fonts and theme textures still need their files on the device. Editing a custom theme from a book’s local style creates a copy. Manage shared theme definitions from the library.

**Reading themes → Global defaults** sets the theme and texture strength for books without their own choices. A book can keep its own theme and still follow the default texture strength. Themes copied onto shelf members count as individual choices. To follow both defaults again, choose **This book’s style → Use global defaults**. This keeps the book’s fonts and margins.

**Global overrides** apply to Character and Paragraph settings across books. From library Settings, open **Formatting options** and choose a section. Change a field or use **Manage overrides** to pin its displayed value. For example, override font size and every book uses that size while keeping its own font and margins. Highlighted rows show which fields are overridden. Local edits still save and a short message explains why the page looks unchanged. **Clear** reveals each book’s saved value. **Clear this tab** removes all overrides in that section. Copying a style always uses the source book’s own values, even when an override hides them.

**Replacement rules work differently.** Enabled global rules still apply when local rules are enabled. From a book, the drawer opens on local rules. Choose global explicitly for a library-wide correction. The warning can be turned back on in Global rules. Use speech rules for pronunciation. Text rules affect displayed words and can require new pages. Save multiple edits in one visit and close the drawer to apply them together.

**Page layout & display** and **Gestures** are reader preferences. Orientation, spread, page turns and navigation slider visibility stay set across books. Turning off the slider does not remove access to Contents. The reader supplies a shortcut in the shade if Table of Contents has no other placement.

## Where everything lives

| Settings category | What you can change |
| --- | --- |
| **Formatting options** | **Character** has font, size, weight and letter spacing. **Paragraph** has alignment, line height, paragraph gap, image size, margins and spread gap. **Reading themes** has colors, textures and custom themes. **Custom fonts** manages the font collection. |
| **Reader controls** | **Reading mode** chooses paginated reading in either direction or vertical scrolling. **Page layout & display** has orientation, spread, turn animation, images, status bar, position, navigation slider and system bars. **Brightness and Keep Screen On** adjusts reading brightness and Keep Screen On. **Perception lines** sets up visual guides. **Gestures** groups taps and volume keys. **Customize reader controls** edits both bars and the shade. **Dictionary and translation** selects lookup apps. **Text replacements** edits displayed words. |
| **PDF & Comics** | Theme, texture, reading direction, page gap and page number overlay. Use the open document for OCR, annotations, text view, page management and other PDF tools. PDF has its own toolbar. |
| **App & Library** | App appearance, language, reader tabs, startup, opening external files, file filtering and whether to show PDF filenames. Sorting, shelves, search filters and grid/list layout stay in the library. |
| **Speech & AI** | **[Voice and speech](voice-and-speech.md)** opens speech settings. **Speech replacements** opens the Read Aloud tab. AI keys, model choices and reader AI visibility appear when supported. |
| **Storage & Privacy** | Clear generated book or PDF text-view caches and change screen capture protection. Some builds include diagnostic exports or cloud cleanup. |
| **Help & About** | Feedback, project support where available and version details. Debug builds can show the FPS overlay, diagnostic tools and the marketing theme here. |
| **Sync & Account** | Only in builds with account services. Sign-in, cloud library sync and folder backup depend on the build and account. This group is absent on Doxa OSS. |

### Read Aloud by paragraph

Search Settings for **paragraph** and select **Read and highlight by paragraph**. The switch is at the top of **Speech & AI → Voice and speech**. In the reader, hold **Read Aloud** and expand **Advanced** to reach the same switch. It starts off and applies across text books in paginated and scrolling modes.

Page breaks do not interrupt a paragraph. Starting partway through reads from that point. A new section or the 4,000-character limit can split a paragraph into shorter units. This setting leaves PDF, Listen and publisher narration unchanged.

### What stays with the book

Use the open book for search, Contents, bookmarks, file information and annotation commands. The quick layout applies to EPUB and other reflowable text readers. PDF keeps its own controls. Set speed, pitch, Sync and controller size in Voice and speech or use the live controller. Return to speech, timer and authored narration depend on a live session. Hold Read Aloud or use the large player's gear to get to voice settings. The reading mode picker is unavailable during an active reader speech session.

## Suggested layout for text books

Existing arrangements stay in place. The gear opens the app menu. The pencil changes tool placement. New layouts start with compact labels visible. Turn off **Show labels in shade** and tap **Done** for an icon-only compact grid. The editor always shows compact tool names and Cancel discards the change. Wide tiles keep their labels.

```text
←  Book title                  Search   Aa   Read Aloud   ⋮

                         ┌────────────────────────────────┐
                         │ Brightness                     │
                         ├────────────────┬───────────────┤
                         │ Rotation       │ Spread        │
                         ├────────────────┴───────────────┤
                         │ Reading mode                   │
                         ├────────────────┬───────────────┤
                         │ Bookmark       │ Keep awake    │
                         ├────────────────┴───────────────┤
                         │ Edit                  Settings │
                         └────────────────────────────────┘

Contents  ─────────────────────●──────────────────  page count
```

In a wider shade, compact labels sit beside their icons. The optional bottom bar starts empty to leave more space for the book. Drag a tool there for thumb access. Tools occupy one editable location each. If a bar is too narrow, overflow moves into the shade for that window. Wide tiles show additional detail. A wide Brightness tile also provides a slider.

| Compact or wide tool | Tap |
| --- | --- |
| Search, Aa, Read Aloud | Search the book, reopen the last formatting tab, or start/stop speech respectively. |
| Brightness | Drag the wide track to adjust the reader. The start of the track follows System. Tap the brightness icon for detailed settings. Only the slider track requests an exemption from Android’s Back gesture. Compact and bar shortcuts open those settings directly. |
| Page layout & display, Reading mode | Open the matching panel or picker. |
| Rotation | Lock the current orientation or return to System. The phone outline shows portrait or landscape when locked. System shows the rotation symbol. Hold to open the orientation setting. |
| Bookmark, Keep screen on | Toggle the current bookmark or the reader's keep-awake preference. |
| Spread | Pick Auto, Single or Two pages. Hold to open the same setting in Page layout & display. Available in paginated mode. |
| Auto-scroll | Appears in vertical mode. Start scrolling when speech is idle. |
| File information | Tap the book title. A movable shortcut is also available in the editor. |
| Optional tools in Available | Table of Contents opens book navigation. Gestures, Perception lines and Replacements open their controls. Dictionary and translation opens the app chooser settings. AI opens the reader AI tools where available. |

Open Aa or Replacements from the top bar and the drawer drops down. Open it from the bottom and it slides up. In the shade it comes from the right. The handle sits on the edge nearest the book.

A filled bookmark marks a saved page. Keep Screen On and Perception lines have a check mark when active. The square on Read aloud stops speech. A short tap on Perception lines still opens the reading guides panel.

The circular arrow beside Undo previews the suggested layout. The editor also supports selecting a tool and a destination without dragging. Restoring changes placement, widths and label visibility only.

## Why these defaults

- A known location makes a frequent action easy to repeat. In [Findlater and McGrenere's menu experiment](https://doi.org/10.1145/985692.985704), a stable menu beat automatic reordering on speed. That's a useful reason to let readers choose their own arrangement. The study did not test Doxa.
- [Bruce Tognazzini's design principles](https://asktog.com/atc/principles-of-interaction-design/) favor understandable defaults that are easy to replace. Auto spread responds to orientation, System respects the device, and the layout preview is reversible.
- [Android's settings guidance](https://developer.android.com/design/ui/mobile/guides/patterns/settings) puts frequent adjustments close to the feature. Aa is the fast route while reading. Settings remains the place to discover all three sections.
- [Nielsen's usability heuristics](https://www.nngroup.com/articles/ten-usability-heuristics/) favor recognition and user control. Showing labels initially helps readers learn the icons. Readers can reclaim visual space later.

## Recognizing settings

Look for the same symbol in the menu and its search result. Aa opens Styles, the lines of text mark Paragraph and the palette marks Reading themes. The monitor opens Page layout & display. The half-lit circle adjusts brightness and the pointing hand opens Gestures. The symbols stay beside their labels even if you hide compact tile labels in the shade.

The [Android icon guidance](https://developer.android.com/develop/ui/compose/graphics/images/material) informs the choice of symbols. Doxa uses local vectors on a 24 dp grid. The Paragraph symbol mirrors for right-to-left menus. Settings badges are decorative inside labeled rows, following [Compose accessibility guidance](https://developer.android.com/develop/ui/compose/accessibility/api-defaults). A row has a single tap target at least 56 dp tall. Inline switches report their state on that same target.

## Review prompts

1. Can you find margin, orientation and pronunciation without using search?
2. Is the scope clear before you change a word or a theme?
3. Would you trade a row of reading space for any permanent bottom-bar action?
4. Which quick tool would you move up, hide or widen after a day of reading?
