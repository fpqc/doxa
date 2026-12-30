# Reader performance on a Pixel 8 Pro

In 160 overview swipes through *Julius Caesar and the Roman People*, Android flagged **16 of 10,297 frames (0.16%)** as late. Jumping around with the slider was more demanding. The phone missed the deadline on **1.16%** of frames during 84 rapid taps.

## Reading and browsing

| Action | Frames flagged by Android | Rate | 99th percentile frame time |
| --- | ---: | ---: | ---: |
| Fling through page previews | 16 of 10,297 | 0.16% | 12–14 ms |
| Jump with the slider | 21 of 1,809 | 1.16% | 21–25 ms |
| Turn pages by tapping the edge | 31 of 3,059 | 1.01% | 16–18 ms |
| Scroll vertically | 12 of 1,601 | 0.75% | 16–17 ms |

The first three tests used a 1,586-page EPUB. Scrolling used a separate 150-page book. Each test started after pagination and a warm-up. The last column gives the range across batches. A value of 14 ms means 99% of frames in that batch took about 14 ms or less. These are frame times, not the delay from a finger tap to a visible page turn.

## Opening a book

We put the same 1,200 paragraphs in two EPUBs and timed each twice. The timer stopped when Doxa finished counting **every page**. The first page can appear sooner.

| EPUB structure | First import | Reopen with cached data |
| --- | ---: | ---: |
| One chapter file, 151 pages | 1.98–2.40 s | 1.32–1.44 s |
| 300 chapter files, 300 pages | 6.19–6.68 s | 1.04–1.05 s |

For the import, timing began at file selection. For the reopen, Doxa started from a stopped app with the book already in the library.

## Read Aloud

With word highlighting on, Android flagged 9 of 115 frames across two 17-second samples. The 99th percentile frame times were 46 ms and 85 ms. With so few frames, a single slow update can move that number considerably. This test measured the highlight as the narrator moved through a paragraph. It did not measure speech startup or audio dropouts.

## About these results

These are snapshots from signed Libre builds on one phone on December 27, 2026. The reading tests used `27d81795`, opening and scrolling used `3b2f45e2`, and Read Aloud used `6796dde5`. All used renderer `935797d9`. The reader has changed since these runs.

A subsequent **development build** recorded 8 late frames out of 5,318 during 80 overview swipes and 9 out of 928 during 42 slider taps. Those runs used a newer pager, so the signed results above describe the earlier version.
