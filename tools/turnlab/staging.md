# Instant turns and the 17 ms layout

## Does deferring the turn help?

Turn Lab Debug, Foundation 1.11.4, Pixel 8 Pro Test 11, 1008 × 2244 at 120 Hz, thermal status 0. All nine queue requests #2207–2215 exited zero with matching SUCCESSFUL status. Two warmups, 1600 ms idle, 12 timer commands spaced 1500 ms apart per process, zero animation. Across six solid pages, start at 1 and go forward three and back three twice. Each side has one neighbor. Both pager APIs launch through the same coroutine path. ABBAAB followed by its complement, assignments reversed in the second process. The primary pair #2207–08 used one APK with ordinary app probes and Perfetto.

| Median ms except counts, 12 each | scrollToPage | requestScrollToPage |
|---|---:|---:|
| Inside call | 23.00 | 3.39 |
| Command to return | 26.53 | 6.66 |
| Command to start of owner layout | 9.74 | 14.97 |
| Owner layout duration | 17.15 | 9.73 |
| Command to changed traversal draw marker | 28.45 | 25.37 |
| Main thread CPU through that marker | 26.63 | 22.88 |
| Command to frame completion | 32.88 | 29.55 |
| Command to display | 55.32 | 50.74 |
| Frames over app deadline | 12/12 | 9/12 |

The call saved 19.61 ms by returning before layout. The difference between display medians was 4.58 ms. Pairing by command ordinal across processes gave 9 of 12 wins and a median saving of 2.57 ms. At 120 Hz one interval is 8.33 ms. Android's per-frame deadline is a separate quantity. The changed frame still cost roughly 51 ms to reach the display from the timer command.

For example, #2207 turn 4 returned at 6.85 ms and reported settled at 11.70 ms. Traversal started at 19.38 ms, measured for 6.06 ms and laid out for 1.88 ms. Destination centered at 27.47 ms, draw marker at 27.70 ms, display at 56.35 ms. A page index or coroutine completion alone would have given the wrong answer.

Every measured turn had a single app frame in the next second. We checked the new index, a full-width destination at x=0 before SyncQueued and a full-page change during traversal. The global position callback can follow the root draw listener within that traversal. In all 108 turns exactly one new page token appeared and its child measured once, always one index away from the destination. The destination was already present. The work of bringing the next neighbor into the layout happens before the changed frame can be submitted. A token indicates entry into the page composition, even when Compose reuses a node.

## Does it require a pager?

#2209–10 shared a second APK with the same item lambda in both implementations. SlotBench.kt uses SubcomposeLayout directly, holds stable lambdas for six indices, keeps up to seven inactive slots of one type and places the three full-width layers at minus one, zero and plus one page. It drops LazyLayout, scrolling, pager state management and saveable item wrappers. Immediate mode forces remeasure after changing the index. Deferred mode leaves the state change to trigger measurement. Six turns per cell, medians in ms.

| Path | Layout | Command to draw | Command to display |
|---|---:|---:|---:|
| Pager immediate | 17.08 | 28.30 | 53.06 |
| Direct SubcomposeLayout immediate | 13.59 | 21.13 | 46.97 |
| Pager deferred | 11.56 | 24.98 | 50.49 |
| Direct SubcomposeLayout deferred | 7.32 | 20.70 | 43.20 |

About 80% of immediate layout time survived removal of the pager. This includes the shared Compose tree, composition and placement. It cannot all be assigned to the SubcomposeLayout class. In the detailed repeats #2212 and #2214 the direct layout displayed at 45.27 versus 46.03 ms immediate versus deferred. No consistent display advantage for deferral there.

## Where the time went

#2211 and #2213 pager, #2212 and #2214 direct. Each column has 12 turns. Means of exclusive wall times in ms inside Compose owner layout before the changed draw. Deepest named scope wins, with a per-turn sum check. Rounding affects totals.

| Scope | Pager immediate | Pager deferred | Direct immediate | Direct deferred |
|---|---:|---:|---:|---:|
| Composition including wrappers | 5.607 | 3.140 | 3.815 | 1.799 |
| Applying changes to the tree | 2.005 | 1.044 | 1.946 | 0.827 |
| Lazy item and slot lookup, reuse, retirement and surrounding work | 2.227 | 1.061 | 3.117 | 1.087 |
| Pager policy, page geometry and publishing results | 2.522 | 1.676 | 0 | 0 |
| Placement | 1.443 | 1.192 | 1.674 | 1.139 |
| Remaining owner, parent and measure work | 3.005 | 2.321 | 3.041 | 2.347 |
| Child measure inside the page modifier | 0.148 | 0.093 | 0.156 | 0.090 |
| **Total** | **16.956** | **10.528** | **13.750** | **7.289** |

Only 0.242 ms of the immediate pager total was off CPU on average. In #2211 turn 3 the three getAndMeasure calls took about 0.53, 0.21 and 7.82 ms. The new neighbor accounted for the last call, including 4.55 ms composing and 1.61 ms applying changes. These nested durations are already included above.

#2213 alone added inner probes. Its six immediate turns averaged 5.28 ms composing. About 0.85 ms was inside the lab item including instrumentation, 1.19 ms in the item provider including pinning, 1.59 ms in the saveable state wrapper and 1.66 ms in remaining composition. These are exclusive scopes. The wrapper time does not establish disk access or serialization. The child measurement row covers only the measured leaf between app markers. Around 3 ms of broader layout remains unresolved at this probe depth.

## What timing can explain

In #2207–08 the main thread spent a median 0.63 versus 1.57 ms runnable and unscheduled through draw, with zero median uninterruptible sleep. Immediate layout started on CPUs 0–3 in 6/12 turns and deferred in 0/12. Median reported frequency at entry was 1263 versus 1557 MHz. The deferred work started later and ran faster across several scopes. The traces cannot separate core speed from changes in executed instructions. They show substantial foreground work and give no reason to blame a background cache timer for the 17 ms.

Detailed pager probes gave median layout 17.30 and 10.55 ms, display 54.71 and 51.42 ms, with 11/12 late in each case. #2215 disabled Perfetto and framework probes, retaining lab markers and frame stats. Six per API gave 23.55 and 2.93 ms inside the call, 27.50 and 23.22 ms through draw, 6 and 4 over deadline. No display estimate for this control. The probes cannot explain the large call gap. Small differences in deadlines and display timing remain uncertain.

The next discriminating control would keep three live children and identical placement while changing only whether the neighbor enters composition on the turn. If layout stays near 14 ms with no new composition, slot turnover is a weak explanation for the shared cost. This study measures timer commands and Android display timeline ends. Human input, optical timing, optimized builds and Doxa remain outside this comparison.

## Reproduction and evidence

Build with build.ps1 normally or add -PtraceLayout for the final Debug-only ASM visitor. It adds synchronous entry and normal-return sections around selected non-suspending methods. Inspect incomplete slices before accepting a trace. The archive contains final sources and the actual measured APKs. Plain corresponds to #2207–08, slots #2209–10, detail #2211–12, content #2213–14 and control #2215. Earlier APK stages have fewer probes. The shared queue command below runs one session from the workspace root after the required Pixel probe. Use reverse for the complementary assignment, sub for direct layout, and omit --perfetto for the control.

~~~powershell
python .\local-tools\adb_session.py run lab-stage .\doxa\turnlab\run.py pager --frames --probe bare --ms 0 --count 12 --stage paired --install --perfetto
Set-Location doxa/turnlab
python paired.py 2207 2208
python paired.py 2209 2210
python paired.py 2211 2213 2212 2214
python paired.py 2215
python schedule.py 2207 2208
python cost.py 2211 2213
python cost.py 2212 2214
python cost.py 2213
~~~

display.sql matches app vsync to SurfaceFlinger display token and actual display end. calls.sql exports main slices and scheduler states. cost.py partitions their union. Use only aggregate layout duration for comparisons with builds lacking framework probes. paired.csv uses defer=1 for both requestScrollToPage and the direct deferred control.
