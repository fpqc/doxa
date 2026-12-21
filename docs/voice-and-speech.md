# Voice and speech on Android

## What am I choosing?

Choose **who reads the book aloud**. To compare narrators, type a short passage into **Voice preview text**, press the play icon beside each candidate, then tap the row you prefer. The check mark shows the selection. A star adds a favorite without selecting it. Choose **System Default Voice** to let Android choose again.

Several rows can say English because the speech engine can offer several voices for the same language and region. Each row represents one engine voice ID. They are alternatives for the same job. There is no separate assignment for dialogue, headings or narration. An engine can even offer local and network variants of the same voice. Listen to the samples to judge the sound. The IDs alone do not reliably describe accent, gender or style.

| Control | Effect |
| --- | --- |
| Active TTS Engine | Chooses Android's speech engine or a configured cloud provider. Device voices can themselves require a network connection. Offline builds filter those out. |
| Device Voices, Cloud Voices | Browse the two catalogs. The engine switch selects the active catalog. Opening a tab alone leaves the engine unchanged. Device-only configurations omit the switch and tabs. |
| Language Filter | Narrows the visible voices. All restores the full list. Favorites shows starred voices. This does not translate the book or change the app language. The device filter resets when the panel closes. The cloud filter is saved. |
| Preview text and Reset | Set the sample sentence for comparisons or restore the default sentence. This has no effect on the book. Cloud providers can supply their own recorded samples. |
| Quality | A rating reported by the engine. It describes the offered voice, independent of speech speed or pitch. |
| Read and highlight by paragraph | Experimental EPUB option. Groups speech and highlighting into paragraphs instead of the usual shorter units, splitting long passages at the engine limit of 4,000 characters. It leaves paragraph layout unchanged. |
| Clear samples | Removes downloaded auditions. The selected narrator and generated book audio are separate. |
| Cloud Cache | Inspect generated speech by book and voice. The filter chooses which files to display. The trash icon deletes that chapter's matching files. Clear Cache for a voice deletes that voice's generated files for the book. Listening again can require regeneration. |

EPUB and PDF share the reader voice. Audiobook **Listen** stores its own choices. Recorded narration already has a narrator. Use the playback controller for speed, pitch and transport. Use speech replacements for pronunciation.

## Design audit

The original Android host at `a52badd` provided a voice browser, a preview player and a book cache manager in one sheet. The shared picker kept the voice identifier for playback but presented a locale above its language. This explains the repeated English labels. A quality label is optional. Doxa added paragraph grouping in `5595e333` and put it under Advanced in `35215fba`. Settings search originally indexed the enclosing action only.

The original reader lock protected already queued audio. Device speech applied the saved voice at engine initialization. Cloud speech could already have generated later chunks in the previous voice. Saving a preference alone could leave the old voice audible. Listen has an independent session restart path. The global settings host also supplied a placeholder book title to a book-specific cache browser.

### Requirements for the menu

- Lead with the selected narrator and a way to compare voices. Show a distinct name or variant, region when supplied, and whether a connection is required. Explain selection, samples and favorites in place.
- Make each persistent control discoverable by its visible name in Settings. Keep the reader shortcut compact and use the same preferences.
- Apply a voice change to the current session without a manual stop. Discard queued old audio and respect pause. Keep unrelated sessions separate.
- Offer book cache management where a book is known. Separate generated chapters from preview samples.

### Implementation references

- [Android host and paragraph preference](../app/src/main/kotlin/AndroidTtsSettings.kt)
- [Voice enumeration and samples](../app/src/main/kotlin/tts/SharedMobileEpubTtsAdapter.kt)
- [Shared picker and cache actions](../shared/src/mobileMain/kotlin/shared/ui/SharedMobileReaderTtsSettings.kt)
- [Playback and queued audio](../app/src/main/kotlin/tts/TtsPlaybackManager.kt)
- [EPUB speech grouping](../app/src/main/kotlin/epubreader/ReaderSpeechBook.kt)
