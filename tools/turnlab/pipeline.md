# Why Animation Off still takes about 53 ms

**The stock pager asks Android for a frame early in its work.** It can then do much of its expensive layout while the retained pager waits for the frame callback. The retained pager gets a finished buffer to Android earlier. SurfaceFlinger, the Android display compositor, often holds that buffer for its scheduled refresh. These are two separate places where CPU savings can turn into waiting.

## The original injected taps

The [optimized comparison](retained.md) reported 14.70 versus 3.02 ms median UI CPU through SyncQueued, yet release to display changed from 53.99 to 53.22 ms. Those were separate six-tap runs #2229 and #2228. The old release calculation added integer uptime deltas to precise command-relative timings. Subtracting the millisecond event timestamp directly from display time gives medians of 54.80 and 53.80 ms. The difference is still about one millisecond. Input timestamps are quantized and injection is not a physical touch measurement.

Use **means** to account for every millisecond without summing medians. For the first full-page change of each command, these spans partition elapsed time. Values are milliseconds, rounded independently.

| Interval | Stock | Retained | Retained minus stock |
|---|---:|---:|---:|
| Injected release to command | 13.73 | 13.38 | −0.34 |
| UI running from command to SyncQueued | 14.45 | 3.11 | −11.34 |
| UI asleep or runnable during that same period | 0.90 | 6.00 | +5.10 |
| SyncQueued to GPU completion | 4.86 | 4.46 | −0.40 |
| GPU completion to SurfaceFlinger latch | 6.01 | 10.50 | +4.49 |
| Latch to display | 15.60 | 15.49 | −0.11 |
| **Command to display** | **41.82** | **39.57** | **−2.26** |
| **Release to display** | **55.55** | **52.95** | **−2.60** |

The UI called Choreographer#scheduleVsyncLocked at +1.62 ms stock and +0.57 ms retained on average. Stock finished its turn function at +13.42 ms and started doFrame at +14.61 ms. Retained finished at +1.32 ms and started doFrame at +8.18 ms. Through SyncQueued the retained main thread slept for 4.60 ms and was runnable for 1.40 ms on average. Stock slept for zero and was runnable for 0.90 ms. Neither spent time in uninterruptible sleep. The GPU finished at +20.21 versus +13.57 ms. It did not consume the savings.

**The display timing was tied to intended vsync.** All 12 displays occurred 33.13–33.98 ms after the intended app vsync, about four 120 Hz intervals. The app deadline was 16.60 ms after intended vsync. Both implementations finished all six injected frames before their deadlines. These are measurements of this device and configuration, not constants to assume for other devices.

### One turn, two opportunities

[Retained turn 4](evidence/2228/pipeline_turns.csv), app token 145453825, relative to the command.

| ms | Observation |
|---:|---|
| 0.58 | Request app vsync |
| 7.06 | Intended app vsync |
| 8.50 | Choreographer starts doFrame |
| 9.24 | UI queues work for RenderThread |
| 12.55 | GPU completion |
| 16.16 | SurfaceFlinger marks this token frameIsEarly for a possible +32.43 ms display, then records onCommitNotComposited |
| 25.43 | SurfaceFlinger latches the Turn Lab buffer |
| 40.87 | Linked display frame ends |

In all six retained turns and two stock turns the compositor logged that early check for the exact frame token and skipped composition before the later latch. The GPU was already finished at the check on four retained turns and one stock turn. In [Android's SurfaceFlinger source](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/services/surfaceflinger/SurfaceFlinger.cpp), frameIsEarly compares the token's predicted presentation with the display opportunity under consideration. The trace and subsequent latch are the device evidence. The linked source is an implementation reference, not a source fingerprint of this particular Pixel build.

## Causal test with a fixed pause

If CPU duration alone governed presentation, holding the UI thread for the same 10 ms should have had similar effects on both sides of the frame request. We kept the same prepared destination and changed only the placement of a sleep in the injected release handler. Sleep deliberately holds the UI thread without imitating the CPU cost or frequency response of real layout.

Optimized standalone Turn Lab, Pixel 8 Pro Test 11, 1008 × 2244 at 120 Hz, thermal 0 at both checks, no animation. Runs #2235 and #2236 exited zero with matching queued success, the same APK hash, two warmups and 18 measured taps each. Arms rotated across three repetitions of the route with reversed assignments in the other process. Every route position received every condition twice overall. A vsync observer was posted after invalidation for all three arms. The earlier unmodified runs did not need this observer.

| Means from command in ms, 12 turns each | Request | Intended vsync | UI queues frame | GPU done | Display | Display minus intended vsync |
|---|---:|---:|---:|---:|---:|---:|
| No pause | 0.38 | 5.38 | 8.39 | 14.35 | 38.82 | 33.45 |
| Pause before navigation | 11.12 | 16.06 | 19.07 | 23.59 | 49.38 | 33.31 |
| Pause after request | 0.42 | 5.76 | 13.65 | 17.02 | 39.08 | 33.32 |

Delaying the request cost 10.56 ms on average. Delaying the UI after requesting the frame cost 0.26 ms on average. The latter difference was +2.49 ms in the first run and −1.97 ms in the second. Refresh phase varies. The small pooled difference is not a precise constant. All 36 made their app deadlines and displayed within 0.89 ms of intended app vsync plus four refresh intervals. A longer delay can push the frame out of this window. In the previous timer comparison #2223 stock missed four of six app deadlines and two displays took five intervals. #2224 retained missed none and took four intervals every time.

Android's [FrameData API](https://developer.android.com/reference/android/view/Choreographer.FrameData) lists possible timelines and identifies the platform preference. In all 12 no-pause controls the callback's preferred ID matched the submitted frame and the earliest listed presentation was one 8.33 ms interval earlier. Eleven controls had a matching frameIsEarly check. The GPU was finished at seven of these checks. This is a reason to test earlier presentation eligibility. It does not establish that the same window could consistently make the earlier deadline. In three post-request delays Choreographer resynchronized and the callback's preferred ID differed from the submitted frame ID. Using the callback prediction alone would misreport those turns by about 16 ms.

## Verification

In this directory run **python pipeline.py --evidence**. Python standard library only. The check recomputes 60 individual rows from app-specific exports, compares them with the saved results, and prints count, mean, median, minimum and maximum for each metric. The earlier 24 rows include both timer and injected measurements. The new 36 are injected only. Raw system traces and APKs stay local.

With local traces, run **python pipeline.py 2229 2228 2223 2224 2235 2236**. pipeline.sql extracts app slices, main thread states and SurfaceFlinger checks. The shareable pipeline.csv retains command windows and relevant identifiers. The analyzer joins the first changed draw to gfxinfo through its traversal window, verifies the Choreographer frame token, then follows display.sql to the linked display commit and actual display end. The latch is the first Turn Lab latch in that commit. Scheduler running intervals are cross-checked with pager_cpu.sql. The skipped column gives the prospective display time from an early check. The extra column counts refreshes beyond four on this Pixel. All timestamps use the monotonic clock. No optical verification.

Reproduce on the shared host after building the lab Release APK. From the workspace root use the required queue probe and separate sessions. Change forward to reverse in the second run and omit --install when reusing the verified APK.

~~~powershell
python .\local-tools\adb_session.py probe
python .\local-tools\adb_session.py run lab-pipeline .\doxa\turnlab\run.py retained --ms 0 --release --frames --probe bare --lean --inject --perfetto --count 18 --pipeline forward --install
~~~

The timing experiment is opt-in. No Doxa application code, Android scheduling policy or production installation was changed.
