# Offline English sentence boundary experiment

Branch experiment/sentence-boundaries, based on 1d57add8. Production code and dependencies are unchanged. All examples in the TSV were written for this test. A pipe marks an internal sentence break and becomes one space. Offsets use UTF-16. Each extra boundary costs 1 and each missed boundary costs 0.3. Lower loss wins. Count internal boundaries only. A degenerate never-split policy costs 20.1 on the challenge and 23.4 on fiction.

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
- For the optional CPU probe only, put com.microsoft.onnxruntime onnxruntime-android 1.32.0 AAR at ort.aar, copy split.onnx to mobile/split.onnx and add `-I scripts/sentence_probe/mobile.gradle --no-configuration-cache` to `:app:assembleOssDebugAndroidTest`. This adds the model and runtime only to instrumentation. The ordinary probe needs no model.

Use only the shared ADB queue and Test user. Install matching debug and instrumentation APKs, run the individual instrumentation class with raw output via the supervised runner, and save the SentenceProbeTest output to build/sbd/pixel.txt. NeuralCostTest is the optional timing probe. Require successful queue and test results.

Run `python scripts/sentence_probe/compare.py --pixel build/sbd/pixel.txt`. Omit --pixel to use ICU4J only for platform scoring. No weights or external corpora belong in Git.
