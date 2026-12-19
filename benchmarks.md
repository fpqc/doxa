# Doxa reader benchmarks

Signed Android 0.9.5 production builds on one Pixel 8 Pro in its Test profile. The reference is `a344d120` and the updated build is `a1208482`. Each row reports the measured runs. Small differences on this phone may be noise.

## Opening books

The one-file book reopened in about 1.2 seconds on both builds. The 300-file book reopened in about a second. The updated worker collects anchors directly from parsed blocks, saving a protobuf decode per newly processed file. The timings do not establish a general speedup.

| EPUB | Build | To final count (s) | Pagination only (s) | Peak PSS (MiB) |
| --- | --- | ---: | ---: | ---: |
| 1 file, cold | Reference | 6.81 | 6.35 | 396 |
| 1 file, cold | Updated | 6.69 | 6.27 | 266 |
| 1 file, warm | Reference | 1.21 | 0.42 | 157 |
| 1 file, warm | Updated | 1.22 | 0.44 | 156 |
| 300 files, cold | Reference | 12.31 / 13.46 / 14.15 | 11.81 / 12.78 / 13.58 | 322 / 270 / 283 |
| 300 files, cold | Updated | 12.94 / 14.58 / 14.17 | 12.09 / 13.98 / 13.62 | 342 / 309 / 375 |
| 300 files, warm | Reference | 0.98 / 1.02 / 0.97 | 0.19 / 0.16 / 0.18 | 151 / 150 / 150 |
| 300 files, warm | Updated | 1.01 / 1.05 / 0.94 | 0.20 / 0.21 / 0.16 | 150 / 145 / 157 |

The synthetic English EPUBs repeat passages about a river. Each run used a fresh book title and identifier. The content of each fixture stayed identical across revisions. Cold runs start with selecting the new EPUB. Warm runs start with relaunching a stopped app on the same book. Both end at the final page count with an empty pagination queue. Reading can begin earlier. The pagination column measures the current layout's start-to-ready interval.

PSS is proportional set size, which includes the app's share of shared memory. We sampled the process about once a second during startup and pagination. Short peaks can fall between samples. Slashes separate individual runs.

## Reading and overview

| Workload | Build | Janky frames | Rate | Batch p99 | Median PSS (MiB) |
| --- | --- | ---: | ---: | ---: | ---: |
| Page turns | Reference | 11 / 591 | 1.86% | 18–22 ms | 146 |
| Page turns | Updated | 11 / 593 | 1.85% | 21–23 ms | 162 |
| Vertical scroll | Reference | 4 / 1,057 | 0.38% | 15–16 ms | 244 |
| Vertical scroll | Updated | 3 / 1,054 | 0.28% | 15 ms | 285 |
| Overview flings | Reference | 9 / 5,017 | 0.18% | 12–14 ms | 180 |
| Overview flings | Updated | 5 / 5,007 | 0.10% | 12–14 ms | 162 |

Wait for a stable process and a settled layout. Warm up with the same gestures, then reset Android gfxinfo before each batch. Count the application summary once per batch. Report Android's janky frames, the range of batch p99s and median post-batch PSS. Discard interrupted runs and layout changes. Android reported thermal status zero for every frame batch.

- **Page turns** use *War and Peace* at page 172 of 2,097. Two batches of six alternating edge taps with 950 ms pauses.
- **Overview** starts at the same position. Four batches of 20 horizontal swipes, each 626 px over 48 ms with 320 ms pauses. Reverse direction each batch. Exclude repositioning between batches.
- **Vertical scrolling** starts at the top of the one-file fixture. Two batches of six alternating 600 px swipes lasting 420 ms each, with 950 ms pauses.

Compare the same gesture across builds. The workloads have different frame counts and pacing. Vertical PSS varied from 200 to 289 MiB on the reference and 265 to 304 MiB on the updated build. Java heap usage accounted for most of that variation. Two samples cannot establish long-term memory growth.

## Local Read Aloud

On the first page of the reopened single-file book, the interval from tapping Read Aloud to the first Android English TTS success event for the reader process was 2.42 s on the reference and 2.56 s on the updated build. One trial each. This measures the engine event. We did not record sound at the speaker.
