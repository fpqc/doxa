# Voice and speech on Android

## Browsing while listening

**Sync** controls what a page turn does to Read Aloud. In paginated EPUB reading with Sync off, browse the overview while the narrator continues. Use **Back to Read Aloud** to find the spoken passage again. With Sync on, a manual page turn moves speech to the new page. Long-press **Play** to toggle Sync. A tap on Play in overview with Sync on shows the hint and keeps overview open.

[Cloud Library](../../guides/cloud-library.md) handles reading data between devices. **Listen** plays recorded audiobooks. Neither requires turning on Read Aloud Sync.

## What am I choosing?

Choose **who reads the book aloud**. To compare narrators, type a short passage into **Voice preview text**, press the play icon beside each candidate, then tap the row you prefer. The check mark shows the selection. A star adds a favorite without selecting it. Choose **System Default Voice** to let Android choose again.

Each row offers a choice for the same job. The list comes from your selected Android speech engine. Some entries represent a default or a configured profile. Others specify a single voice. Doxa does not assign separate rows to dialogue and narration. Listen to the samples to judge the sound. The IDs alone do not reliably describe accent, gender or style.

### Why did I see English several times?

**TTS Server Android** can advertise its default and each of its configured profiles using the same language. The old picker displayed the language for all of them. It also offered System Default Voice. Doxa now shows the default once and uses the profile name where available. Choosing a profile asks the engine to use that configuration. The engine controls which voice actually speaks.

**Google speech** exposes language defaults and individual variants. A row such as *aua · English (Australia) · On device* identifies a variant by its engine code. The matching network option can have the same code. **Language default** lets Google choose within that locale. **System Default Voice** follows Android across languages and engines. **Download needed** means the engine reports that local voice data is missing. A network entry can also require data setup.

In a Pixel 8 Pro Test comparison, Google returned 634 entries including 68 English entries. TTS Server Android 0.9 returned two entries with the same US English locale. One was its default and one a named profile. The count depends on the installation. Google reported 189 network entries and nine installed US English local variants. Both TTS Server entries required a connection. In live tests switching between Read and System Default Voice, the server reported no advancing word position. In that case, switching voices or resuming can repeat the current sentence or paragraph.

| Control | Effect |
| --- | --- |
| Active TTS Engine | Chooses Android's speech engine or a configured cloud provider. Device voices can themselves require a network connection. Offline builds filter those out. |
| Device Voices, Cloud Voices | Browse the two catalogs. The engine switch selects the active catalog. Opening a tab alone leaves the engine unchanged. Device-only configurations omit the switch and tabs. |
| Language Filter | Narrows the visible voices. All restores the full list. Favorites shows starred voices. This does not translate the book or change the app language. The device filter resets when the panel closes. The cloud filter is saved. |
| Preview text and Reset | Set the sample sentence for comparisons or restore the default sentence. This has no effect on the book. Cloud providers can supply their own recorded samples. |
| Speed and pitch | Speed changes the pace. Pitch changes how high or low the voice sounds. Both use 1.0 as the normal value. |
| Sync | Turning pages can move Read Aloud to the page you choose. When off, you can browse without moving the speech cursor. |
| Read Aloud controller size | Choose how much space the playback controls occupy over the book. |
| Quality | A rating reported by the engine. It describes the offered voice, independent of speech speed or pitch. |
| Read and highlight by paragraph | Experimental EPUB option. Groups speech and highlighting into paragraphs instead of the usual shorter units, splitting long passages at the engine limit of 4,000 characters. It leaves paragraph layout unchanged. |
| Clear samples | Removes downloaded auditions. The selected narrator and generated book audio are separate. |
| Cloud Cache | Inspect generated speech by book and voice. The filter chooses which files to display. The trash icon deletes that chapter's matching files. Clear Cache for a voice deletes that voice's generated files for the book. Listening again can require regeneration. |

EPUB and PDF share the reader voice. Audiobook **Listen** stores its own choices. Recorded narration already has a narrator. Settings and the playback controller share speed, pitch, Sync and controller size. The controller handles play, pause, skip and stop. Use speech replacements for pronunciation.

## Changing voices while reading

Choose another voice while speech is playing or paused. A short interruption is normal while Doxa discards queued speech and prepares the new voice. Device speech resumes at the last reported word when available. Cloud voices and engine changes can replay the current speech unit. A paused session stays paused. Listen applies the change when you close its picker.

## Design audit

The original Android host at `a52badd` provided a voice browser, a preview player and a book cache manager in one sheet. The shared picker kept the voice identifier for playback but presented a locale above its language. This explains the repeated English labels. A quality label is optional. Doxa added paragraph grouping in `5595e333` and put it under Advanced in `35215fba`. Settings search originally indexed the enclosing action only.

The original reader lock protected already queued audio. Device speech applied the saved voice at engine initialization. Cloud speech could already have generated later chunks in the previous voice. Saving a preference alone could leave the old voice audible. Listen has an independent session restart path. The global settings host also supplied a placeholder book title to a book-specific cache browser.

### Requirements for the menu

- Lead with the selected narrator and a way to compare voices. Show a distinct name or variant, region when supplied, and whether a connection is required. Explain selection, samples and favorites in place.
- Make each persistent control discoverable by its visible name in Settings. Keep the reader shortcut compact and use the same preferences.
- Apply a voice change to the current session without a manual stop. Discard queued old audio and respect pause. Keep unrelated sessions separate.
- Offer book cache management where a book is known. Separate generated chapters from preview samples.

### Implementation references

- [Android host and paragraph preference](../../../app/src/main/kotlin/AndroidTtsSettings.kt)
- [Voice enumeration and samples](../../../app/src/main/kotlin/tts/SharedMobileEpubTtsAdapter.kt)
- [Shared picker and cache actions](../../../modules/shared/src/mobileMain/kotlin/shared/ui/SharedMobileReaderTtsSettings.kt)
- [Playback and queued audio](../../../app/src/main/kotlin/tts/TtsPlaybackManager.kt)
- [EPUB speech grouping](../../../app/src/main/kotlin/epubreader/ReaderSpeechBook.kt)
