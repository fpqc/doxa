# Android minimum version audit

## Decision for 1.0

Doxa requires Android 15 (API 35) for both Libre and OSS. The app and shared Android module now match the Compose Content renderer. Android checks the renderer requirement during manifest merging. The compile SDK remains 37.2 and the target SDK remains 36.

This keeps the experimental renderer available on the supported Android versions. The existing renderer selection and feature checks still apply. The separate Turnlab app and native library ABI targets have their own requirements.

## Baseline at 432080c0

The app and shared module previously declared API 26 and the app overrode the renderer minimum. The counts below document the original comparison.

## Counted sites

Static source review of app/src/main and modules/shared/src/androidMain. Count SDK_INT comparisons, including separate UI expressions for the same feature. Exclude two diagnostic reads, test code, tools, turnlab and external modules. Count RequiresApi declarations separately. These are source simplifications, not a measure of speed, APK size or proven device compatibility.

| Floor | Newly constant comparisons | Newly redundant API annotations |
|---|---:|---:|
| Previous 26 | 1 | 0 |
| 33 | 15 | 2 |
| 35 after 33 | 4 | 18 |

* Already constant at 26. MediaNotificationPinning checks for pre-O devices.
* Through 33. PlaybackForegroundStartGuard and TtsService have two Q foreground-service checks. Theme, EpubReaderPreferences, UniversalDocument and SharedMobileEpubPlatform.android have four S checks. Four dictionary queries, three TtsService checks, MediaTransportDiagnostics and AndroidRollingPageCurl account for nine API 33 checks. Keep notification permission checks and user preferences. The shared curl implementation still has other consumers. Its two API annotations become redundant only if shared also moves to 33.
* From 33 to 35. SafeWindowSizeClass can drop the early return before API 34. Keep the missing-method workaround for broken platform implementations. CloudLibraryDemo enables the same switch twice at API 35. EpubOverviewPager can drop one API comparison, retaining its independent renderer and page eligibility checks. Three API 34 and fifteen API 35 annotations cover the reader, pagination, PDF, navigation and entry points. An annotation alone neither guards a call at runtime nor proves that a device crashes.

## Follow-through

The app no longer requests the storage permission capped at API 32. Review redundant API branches and the backup policy separately. Preserve notification permission checks, user preferences, hardware checks and adaptive icons.

Verify the merged manifests and packaged APKs. Test clean launch, upgrade, EPUB overview and curl, PDF, split screen, dictionary lookup, TTS permission denial and playback, key import and reconnect on API 35 and a current OS. Record device results separately from host tests.
