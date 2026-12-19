# Doxa reader benchmarks

Pixel 8 Pro, Test profile, signed Android 0.9.5 production builds. The reference is `a344d120`. These measurements describe one phone and one reading configuration. They are not release guarantees.

## Opening books

Cold starts with selecting a fresh EPUB in the file picker. Warm starts with relaunching a stopped app on the same book. Both end at the paginator's final count with its queue drained. A readable page may appear earlier. The pagination column measures only the interval between the current layout's start and ready events. Peak PSS is the largest process memory sample from launch or import through completion. Sampling roughly once a second can miss short peaks.

The English fixture repeats river passages. One variant uses a single XHTML file and the other uses 300 files. Each import uses a fresh title and identifier with the same content across revisions.

| Reference workload | To final count | Pagination only | Peak PSS (MiB) |
| --- | ---: | ---: | ---: |
| One file, cold | 6.81 s | 6.35 s | 396 |
| One file, warm | 1.21 s | 0.42 s | 157 |
| 300 files, cold | 12.31 / 13.46 s | 11.81 / 12.78 s | 322 / 270 |
| 300 files, warm | 0.98 / 1.02 s | 0.19 / 0.16 s | 151 / 150 |

Each entry shows the individual runs. The one-file book reopens much faster than it imports. A warm reopen still includes app startup.

## Reading and overview

Wait for a stable process and final layout, warm up with the same gestures, then reset Android gfxinfo before each batch. Count the application summary once per batch. Report Android's janky frames, the range of batch p99s and median post-batch PSS. Discard interrupted runs and layout changes.

| Reference workload | Janky frames | Rate | Batch p99 | PSS (MiB) |
| --- | ---: | ---: | ---: | ---: |
| Page turns | 11 / 591 | 1.86% | 18–22 ms | 146 |
| Vertical scroll | 4 / 1,057 | 0.38% | 15–16 ms | 245 |
| Overview flings | 9 / 5,017 | 0.18% | 12–14 ms | 180 |

Use *War and Peace* at page 172 of 2,097 for two batches of six alternating edge taps spaced 950 ms apart. From that same position, use four batches of 20 horizontal swipes (626 px in 48 ms, then 320 ms rest), reversing direction each batch. Exclude repositioning between batches. For vertical scrolling start at the top of the single-file fixture and use two batches of six alternating 600 px swipes lasting 420 ms each, with 950 ms rests. The workloads have different frame counts and cadence, so compare like gestures across builds.

## Local Read Aloud

On the first page of the reopened single-file book, the interval from tapping Read Aloud to the first Android English TTS success event for the reader process was 2.42 s on the reference. One trial. This timestamps the engine event, not sound at the speaker.
