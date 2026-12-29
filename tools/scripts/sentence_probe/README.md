# Sentence boundary experiment

The experimental branch now uses [Heurisplit](../../../modules/heurisplit/README.md) in the Android source index. Its public [parity job](https://github.com/fpqc/heurisplit/actions/workflows/parity.yml) checks the independent native implementations. Doxa only links Kotlin. The original desktop comparison below is historical. Its Java veto is a frozen control, separate from the app.

On the Pixel Test profile run SentenceProbeTest through the shared ADB queue. The probe rows record raw Android boundaries. Filtered rows record actual source starts, including any additional breaks. The pinned multilingual fixtures also exercise the source index on the device.

## Original baseline

Branch experiment/sentence-boundaries, based on 1d57add8. All examples in the TSV were written for this test. A pipe marks an internal sentence break and becomes one space. Offsets use UTF-16. Each extra boundary costs 1 and each missed boundary costs 0.3. Lower loss wins. Count internal boundaries only. A degenerate never-split policy costs 20.1 on the challenge and 23.4 on fiction.

## Results

64 challenge passages, 67 internal boundaries. The independent sample is 45 paragraphs from two fiction documents in the English GUM test set, 78 boundaries. Each paragraph joins its gold sentences with one space. Pixel 8 Pro Test #907 and #914 verified Doxa SourceText against Android java.text.BreakIterator for the challenge. Fiction uses desktop ICU4J 76.1 as a proxy. Model inference for accuracy ran on the PC. The hybrid rows combine measured platform positions with offline vetoes.

| Strategy | Extra | Missed | Challenge loss | Fiction extra / missed | Fiction loss |
| --- | ---: | ---: | ---: | ---: | ---: |
| Default English | 35 | 0 | 35 | 1 / 8 | 3.4 |
| en-US-u-ss-standard | 25 | 0 | 25 | 1 / 8 | 3.4 |
| Doxa speech regex alone | 4 | 19 | 9.7 | 1 / 9 | 3.7 |
| OpenNLP alone | 30 | 3 | 30.9 | 1 / 8 | 3.4 |
| English NNSplit export alone | 25 | 10 | 28 | 6 / 9 | 8.7 |
| Standard + OpenNLP veto | 17 | 2 | 17.6 | 1 / 8 | 3.4 |
| Standard + NNSplit veto | 11 | 7 | 13.1 | 1 / 8 | 3.4 |
| Standard + fitted title list | 10 | 2 | 10.6 | 1 / 8 | 3.4 |
| Standard + speech regex veto | 4 | 12 | 7.6 | 1 / 8 | 3.4 |

The veto removes existing boundaries only at short capitalized words or dotted initials before an uppercase word. Models see the paragraph during scoring. No evaluation of narrowed windows for accuracy yet. The English, US and UK defaults agreed on totals. All four Android locale choices split St. John, Messrs. Smith and Lieut. Dan. NNSplit joined the first two. The speech veto joined all three but missed nine true boundaries in the 13-boundary ending category. The fitted title list was designed after reading the challenge and is exploratory. No winner on independent fiction. Test additional languages, unedited books and real TTS before adopting anything.

## Cost

Pixel Test #911–913 ran the English model in debug instrumentation with ONNX Runtime Android 1.32.0 CPU, one intra/inter-op thread, separate instrumentation processes. Setup took 124, 107 and 94 ms. After 10 warmups, 100 calls per size included tensor creation and reading the float buffer. The median of run medians was 5.64 / 10.97 / 21.09 ms for 128 / 256 / 500 padded bytes. Corresponding median p95 was 5.74 / 11.12 / 21.28 ms. These are isolated timings, excluding book parsing, feature selection, scheduling and text conversion. No GPU, energy or reader frame measurements. Pre-load PSS was unstable. Two runs gained about 44 MiB from before setup to after inference, one gained 87 MiB. Do not interpret this as a precise model footprint.

The uncompressed native libraries in the test APK total 36,399,584 bytes for ARM64 and 25,852,580 bytes for ARMv7. Model asset 4,063,047 bytes, 3,782,717 compressed. The test APK also includes x86 targets. A reduced operator build could be smaller. The ordinary test APK was restored in #914.

Prefer a deterministic English veto trial. If evidence later favors models, use opt-in versioned language packs, verify digests and licenses, and pin the segmenter in the logical cache identity. Missing weights must never cause a silent mid-book change. Persist boundaries, keep source offsets and avoid inference on reflow or playback.

## Reproduction

Keep external files under ignored build/sbd. Use JDK 24, Python 3.13 with numpy and onnxruntime 1.32.0. Download these files before disconnecting. No text is submitted for inference.

- [English ONNX export](https://huggingface.co/the-vedantic-coder/sentence-splitter/tree/7f82888c9e9fa2291200f6be4cbfdcac0789efe8) as split.onnx, SHA-256 af3b2f98a5964501e270d6ef34caec17da6b112fe24a20d0d09b155de822d73e. Follow [NNSplit defaults](https://github.com/dell-research-harvard/nnsplit/blob/main/nnsplit/src/lib.rs) with padding 5, stride 250, maximum 500, cutoff 0.8.
- [English GUM test corpus](https://github.com/UniversalDependencies/UD_English-GUM/blob/r2.16/en_gum-ud-test.conllu) as gum.conllu.
- Maven Central jars in that directory for org.apache.opennlp opennlp-tools 2.5.4 and opennlp-models-sentdetect-en 1.3.0, org.slf4j slf4j-api 2.0.17, com.ibm.icu icu4j 76.1.
- For the optional CPU probe only, put com.microsoft.onnxruntime onnxruntime-android 1.32.0 AAR at ort.aar, copy split.onnx to mobile/split.onnx and add `-I tools/scripts/sentence_probe/mobile.gradle --no-configuration-cache` to `:app:assembleOssDebugAndroidTest`. This adds the model and runtime only to instrumentation. The ordinary probe needs no model.

Use only the shared ADB queue and Test user. Install matching debug and instrumentation APKs, run the individual instrumentation class with raw output via the supervised runner, and save the SentenceProbeTest output to build/sbd/pixel.txt. NeuralCostTest is the optional timing probe. Require successful queue and test results.

Run `python tools/scripts/sentence_probe/compare.py --pixel build/sbd/pixel.txt`. Omit --pixel to use ICU4J only for platform scoring. The default run needs no ONNX or numpy. Add --neural to reproduce the original model runs. No weights or external corpora belong in Git.


## English context veto

Use `python tools/scripts/sentence_probe/compare.py --pixel build/sbd/pixel.txt --all-genres --errors` with a JDK on PATH. The comparison compiles the same test-only Java filter used in Android instrumentation. Pixel Test #916–917 verified the original fixture. The additional Android assertions check decisions independently of the platform's own candidate list. There is no production integration or model dependency.

The earlier speech veto tested short capitalized tokens and dotted uppercase initials only. It missed volume numbers (vol. II), lowercase abbreviations (e.g. Apples) and two speech attributions after quoted ! and ?. It also vetoed real endings after short names. The new candidate uses English ICU standard filtering followed by recognized titles, initials, reference markers followed by numbers, e.g./i.e. and common attribution words. It preserves every source character and only removes proposed breaks. Do not apply these English rules to other languages.

| Sample | Old extra / missed | New extra / missed | Old → new loss |
| --- | ---: | ---: | ---: |
| 64 development passages | 4 / 12 | 0 / 4 | 7.6 → 1.2 |
| 45 GUM fiction paragraphs | 1 / 8 | 0 / 8 | 3.4 → 2.4 |
| 518 additional GUM paragraphs | 31 / 57 | 31 / 39 | 48.1 → 42.7 |

The development cases and fiction errors informed the filter. The other genres were first scored after writing it. Remaining challenge misses involve street addresses ending in St. twice, U.S. followed by Army and a standalone A. before B. The additional genres expose bracketed citations, numbered lists, legal cases and disputed spoken punctuation. Do not assume zero errors in books.

### Local EPUB sweep

Compile Corpus.java and app/src/androidTest/java/epubreader/EnglishBoundaryVeto.java with JDK 24, jsoup 1.17.2 and ICU4J 76.1. Run Corpus with arguments for a UTF-8 input manifest (pool, tab, absolute EPUB path per line), a separate output TSV and worker count. Use ignored local files only. The scanner reads OPF spine content via jsoup, segments block text and compares two vetoes against ICU standard. Output contains only row numbers, pool, language, status and counts. Both is the intersection of vetoed boundaries. The comparison uses the same English settings on all inputs for stress coverage. Only the English subset informs English behavior. This is a splitter test, with no Doxa import, layout, playback or ground-truth boundary labels.

Six workers took 193.5 s for 17,785 Gutenberg books, 194 library books and 8 W3C examples. All 17,987 yielded nonempty text across 262,765 documents and 32,613,673 blocks. A supplementary pass covered 11 local translation and 5 test EPUBs in 1.6 s. W3C examples contributed no internal sentence candidates.

For 14,261 English-tagged inventory books, ICU proposed 35,016,585 internal breaks. The previous hybrid suppressed 2,201,279 and the new one suppressed 2,392,487. The overlap was 1,408,437. That restores 792,842 breaks and suppresses 984,050 others. In 192 English library books the veto count fell from 20,324 to 14,132 while Gutenberg rose from 2,180,955 to 2,378,355. Manually adjudicate a stratified sample of these disagreements before making a merge decision.
