# Doxa Remote · Stage 3b review

## Scope

K2 and K3 cover the Kotlin annotation model, persistence and event projection for Libre. The helper and the on-disk store are unchanged.

- Reader records carry an optional envelope with immutable UUIDv7 item ID, creation and update times, author and writer, event ID and observed note heads. Android keeps a random v4 installation ID under no-backup storage. Local aliases remain separate. Reading a legacy record never mints a cloud identity. The publication boundary requires the upgraded record to be saved before sending it.
- EPUB edits target an ID. PDF bookmarks distinguish virtual insertions and support same-page selections by ID. Codecs preserve anchors, comments and ink point times. The compact ink codec now preserves float precision instead of rounding to five decimals. PDF event geometry uses fixed-width hex float bits. Empty snapshots cannot manufacture a peer clear.
- Event rows are checked against their digest, schema and book generation. The client keeps immutable facts and projects per-field winners, deletion ties, revivals, causal note heads, metadata overrides, visibility and provenance. Invalid origins, identity collisions and cycles are quarantined. Missing predecessors remain pending. Conflict resolution refers only to heads actually shown.
- Local times are distinct from accepted event times. A suspect clock with no usable estimate defers minting. Replay does not change timestamps. The read-only writer produces no event.

## Checks in Ubuntu-Calibre

Used the monitored Windows runner with one Gradle worker and in-process Kotlin on ext4. Ran `:cloud-library:test`, `:shared:testAndroidHostTest`, `:app:compileLibreDebugKotlin` and `:app:testLibreDebugUnitTest`. All 20 cloud tests, 3,318 shared host tests and 1,898 Libre Debug app unit tests passed without skips. Inspected test XML, Git status and diffs. Consulted the Stage 3b specification and existing Rust event validation. No Rust build, live library, Pixel, Apple target or optimized APK was exercised.

The first tests exposed stale location-based edit and rounded ink expectations. The revised tests check independent same-range creation and exact round trips, including 1.5 million points. Three unrelated Android assertions about the flavor, Home and page-cache decoder were corrected separately.

## Handoff

Stop at the review checkpoint. This stage does not enable network sync in the reader. Stage 3c must connect durable drafts, explicit deletions, per-device sequencing, clock samples, triggers and conflict UI to these APIs. Save the identity upgrade and accepted row before delivery, retry those same bytes and retain pending drafts. Use the displayed heads for resolution. Never infer deletions from absent records or partial views. Real transport interoperability and recovery drills remain for Stage 4.
