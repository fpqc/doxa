# Android minimum version audit

Baseline 432080c0 and the Cloud Library sign-in change. No SDK level changed. The app and shared Android module declare 26. The app targets 36. The sibling compose-content renderer declares 35. The app's manifest overrides that library minimum.

## Recommendation

Choose 33 for the bulk of the explicit branch cleanup if Android 13 and 14 coverage matters. Choose 35 if we want to support the renderer's declared platform range without the manifest exception. I favor 35 for the latter reason if we cannot commit to testing 33 and 34. Raising the floor for SSH is unnecessary.

## Counted sites

Static source review of app/src/main and shared/src/androidMain. Count SDK_INT comparisons, including separate UI expressions for the same feature. Exclude two diagnostic reads, test code, tools, turnlab and external modules. Count RequiresApi declarations separately. These are source simplifications, not a measure of speed, APK size or proven device compatibility.

| Floor | Newly constant comparisons | Newly redundant API annotations |
|---|---:|---:|
| Existing 26 | 1 | 0 |
| 33 | 15 | 2 |
| 35 after 33 | 4 | 18 |

* Already constant at 26. MediaNotificationPinning checks for pre-O devices.
* Through 33. PlaybackForegroundStartGuard and TtsService have two Q foreground-service checks. Theme, EpubReaderPreferences, UniversalDocument and SharedMobileEpubPlatform.android have four S checks. Four dictionary queries, three TtsService checks, MediaTransportDiagnostics and AndroidRollingPageCurl account for nine API 33 checks. Keep notification permission checks and user preferences. The shared curl implementation still has other consumers. Its two API annotations become redundant only if shared also moves to 33.
* From 33 to 35. SafeWindowSizeClass can drop the early return before API 34. Keep the missing-method workaround for broken platform implementations. CloudLibraryDemo enables the same switch twice at API 35. EpubOverviewPager can drop one API comparison, retaining its independent renderer and page eligibility checks. Three API 34 and fifteen API 35 annotations cover the reader, pagination, PDF, navigation and entry points. An annotation alone neither guards a call at runtime nor proves that a device crashes.

## Follow-through for either choice

Remove the READ_EXTERNAL_STORAGE declaration capped at 32. Review the v28 backup resource against its default before consolidating. Retain v26 adaptive icons. Audit the Office Oxide NDK target strings independently of the app minimum. Raising minSdk does not remove ABIs or justify removing native libraries. Keep the shared module floor independent if it has older consumers.

At 35 remove the compose-content override after verifying the merged manifests. At 33 retain the override only with a tested fallback. Run clean launch, EPUB overview and curl, PDF, split screen, dictionary lookup, TTS permission denial and playback, key import and reconnect on the proposed minimum and a current OS. Include API 34 when retaining 33. This audit did not run that device matrix.
