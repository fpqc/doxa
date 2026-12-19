# Doxa reader benchmarks

Signed Android 0.9.5 production builds on one Pixel 8 Pro in its Test profile. The reference is `a344d120` and the updated build is `b5fc065a`. Each row reports the measured runs. Small differences on this phone may be noise.

## Opening books

The 300-file book reopened in about a second on both builds. The updated worker reads anchors directly from parsed blocks and starts MathJax only when a file needs it. The main improvement was lower memory use near the end of preparation. The median cold import took 0.35 s longer. The one-file result is a single pair of runs.

| EPUB | Build | To final count (s) | Pagination only (s) | Peak PSS (MiB) |
| --- | --- | ---: | ---: | ---: |
| 1 file, cold | Reference | 6.81 | 6.35 | 396 |
| 1 file, cold | Updated | 7.50 | 7.03 | 269 |
| 1 file, warm | Reference | 1.21 | 0.42 | 157 |
| 1 file, warm | Updated | 1.30 | 0.53 | 159 |
| 300 files, cold | Reference | 12.31 / 13.46 / 14.15 | 11.81 / 12.78 / 13.58 | 322 / 270 / 283 |
| 300 files, cold | Updated | 13.81 / 13.63 / 15.21 | 13.25 / 13.15 / 14.66 | 263 / 309 / 304 |
| 300 files, warm | Reference | 0.98 / 1.02 / 0.97 | 0.19 / 0.16 / 0.18 | 151 / 150 / 150 |
| 300 files, warm | Updated | 0.99 / 1.04 / 0.97 | 0.15 / 0.19 / 0.17 | 154 / 144 / 153 |

The synthetic English EPUBs repeat passages about a river. Each run used a fresh book title and identifier. The content of each fixture stayed identical across revisions. Cold runs start with selecting the new EPUB. Warm runs start with relaunching a stopped app on the same book. Both end at the final page count with an empty pagination queue. Reading can begin earlier. The pagination column measures the current layout's start-to-ready interval.

PSS is proportional set size, which includes the app's share of shared memory. We sampled the process about once a second during startup and pagination. Short peaks can fall between samples. Slashes separate individual runs.

For the 300-file cold imports, the last PSS samples at the ready event were 215 / 199 / 194 MiB on the reference and 146 / 158 / 149 MiB on the updated build. That is a median reduction of about 50 MiB. Median sampled peak PSS went from 283 to 304 MiB. These samples include memory that the runtime may reclaim later.

## Reading and overview

| Workload | Build | Janky frames | Rate | Batch p99 | Median PSS (MiB) |
| --- | --- | ---: | ---: | ---: | ---: |
| Page turns | Reference | 11 / 591 | 1.86% | 18–22 ms | 146 |
| Page turns | Updated | 12 / 592 | 2.03% | 19–21 ms | 143 |
| Vertical scroll | Reference | 4 / 1,057 | 0.38% | 15–16 ms | 244 |
| Vertical scroll | Updated | 2 / 1,054 | 0.19% | 14 ms | 198 |
| Overview flings | Reference | 9 / 5,017 | 0.18% | 12–14 ms | 180 |
| Overview flings | Updated | 8 / 5,052 | 0.16% | 13 ms | 188 |

Wait for a stable process and a settled layout. Warm up with the same gestures, then reset Android gfxinfo before each batch. Count the application summary once per batch. Report Android's janky frames, the range of batch p99s and median post-batch PSS. Discard interrupted runs and layout changes. Android reported thermal status zero for every frame batch.

- **Page turns** use *War and Peace* at page 172 of 2,097. Two batches of six alternating edge taps with 950 ms pauses.
- **Overview** starts at the same position. Four batches of 20 horizontal swipes, each 626 px over 48 ms with 320 ms pauses. Reverse direction each batch. Exclude repositioning between batches.
- **Vertical scrolling** starts at the top of the one-file fixture. Two batches of six alternating 600 px swipes lasting 420 ms each, with 950 ms pauses.

Compare the same gesture across builds. The workloads have different frame counts and pacing. PSS here describes the process after each gesture batch. Heap collection timing can affect the readings. Two or four samples cannot establish long-term memory growth.

## Local Read Aloud

On the first page of the reopened single-file book, the interval from tapping Read Aloud to the first Android English TTS success event for the reader process was 2.42 s on the reference and 2.52 s on the updated build. One trial each. This measures the engine event. We did not record sound at the speaker.
