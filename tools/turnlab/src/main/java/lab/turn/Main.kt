package lab.turn

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import android.view.MotionEvent
import android.view.Choreographer
import android.view.View
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

private const val BLUE = 0xff1869ac.toInt()
private const val GOLD = 0xffffbc42.toInt()

class Main : ComponentActivity() {
    private var resident: ResidentViewport? = null
    private var turnClock: TurnClock? = null
    private var hints = 0
    private var stationary = "normal"
    private lateinit var composeOwner: View
    private var startupCpu = 0L
    private external fun openHint(): Int
    private external fun increase(down: Boolean): Int
    private external fun reportHint(duration: Long): Int
    private external fun closeHint()
    private val handler = Handler(Looper.getMainLooper())
    private val mode by lazy { intent.getStringExtra("mode") ?: "pager" }
    private val auto by lazy { intent.getBooleanExtra("auto", false) }
    private val ms by lazy { intent.getIntExtra("ms", 700) }
    private val count by lazy { intent.getIntExtra("count", 6).coerceIn(1, 60) }
    private val cadence by lazy { intent.getIntExtra("cadence", 1500).toLong() }
    private val idle by lazy { intent.getIntExtra("idle", 1600).toLong() }
    private val probe by lazy { intent.getStringExtra("probe") ?: "full" }
    private val curve by lazy { intent.getStringExtra("curve") ?: "default" }
    private val tracing by lazy { intent.getBooleanExtra("trace", false) }
    private val direct by lazy { intent.getBooleanExtra("direct", false) }
    private val predict by lazy { intent.getBooleanExtra("predict", false) }
    private val lab by lazy { intent.getBooleanExtra("lab", false) }
    private val pairedTouch by lazy { intent.getBooleanExtra("pairedTouch", false) }
    private var intercept = false
    private var surface: SheetSurface? = null
    private var sheetPage = 0
    private val pipeline by lazy { intent.getStringExtra("pipeline") ?: "off" }
    private val lean by lazy { intent.getBooleanExtra("lean", false) }
    private val stress by lazy { intent.getBooleanExtra("stress", false) }
    private val retained by lazy {
        RetainedPager(window.decorView, 6, 1, { name, value -> mark(name, value) }) { page ->
            mark("settled", page.toLong())
            if (!stress || page == 3 && stressFinal) done()
        }
    }
    private var stressFinal = false
    private var inset by mutableIntStateOf(0)
    private var revision by mutableIntStateOf(0)
    private val slots = SlotBench()
    private val stage by lazy { intent.getStringExtra("stage") ?: "off" }
    private fun deferred(id: Int): Boolean {
        // ABBAAB followed by the complement on the same six positions.
        val i = id - 3
        val second = if (id <= 2) id == 2 else
            (i % 6 in 1..2 || i % 6 == 5) xor (i / 6 % 2 == 1)
        return second xor (stage == "reverse")
    }

    private val instant by lazy { ms == 0 }
    private val windowPages by lazy { intent.getIntExtra("windowPages", 1) }
    private var colorPage by mutableIntStateOf(0)
    private var commandTime = 0L
    private val strip = Strip { page, x ->
        if (busy && mode == "strip" && page == origin.toInt()) mark("layer", -x.toLong())
    }
    private val virtual = Strip(inPager = true) { page, x ->
        if (page == destination) mark("incoming", -x.toLong())
    }
    private val neighbor by lazy { intent.getStringExtra("neighbor") ?: "off" }
    private var prepare: ((Int) -> Unit)? = null
    private var cancelPrep: (() -> Unit)? = null
    private var serial = 0L
    private var destination = -1
    private var placed = false

    private fun prepared(id: Int): Boolean = when (neighbor) {
        "ready" -> true
        "paired" -> (id - 3) / 6 % 4 in 1..2
        else -> false
    }
    private fun step(id: Int) = if (id <= 2) (if (id == 1) 1 else -1)
        else if ((id - 3) % 6 < 3) 1 else -1
    private var turn = 0
    private var busy = false
    private var armed = false
    private lateinit var start: (Int) -> Unit
    private lateinit var position: () -> Float
    private var origin = 0f
    private var width = 0
    private val times = LongArray(60000)
    private val cpu = LongArray(times.size)
    private val names = arrayOfNulls<String>(times.size)
    private val values = LongArray(times.size)
    private val ids = IntArray(times.size)
    private var n = 0
    private var center by mutableIntStateOf(0)
    private var driven by mutableFloatStateOf(0f)
    private var frame: Choreographer.FrameCallback? = null

    private fun mark(name: String, value: Long = 0, id: Int = turn) {
        if (n == times.size) return
        if (lab && tracing) {
            Trace.beginSection("TL $id $name $value")
            Trace.endSection()
        }
        times[n] = System.nanoTime()
        cpu[n] = Debug.threadCpuTimeNanos()
        names[n] = name
        values[n] = value
        ids[n++] = id
    }

    private fun pixels() = ((position() - origin) * width).roundToInt().toLong()
    private var moved = false

    private fun sample() {
        val dx = (position() - origin) * width
        if (!moved && dx != 0f) {
            mark("motion", dx.toRawBits().toLong())
            moved = true
        }
        mark("offset", dx.roundToInt().toLong())
    }

    private inner class Clock(val base: MonotonicFrameClock) : MonotonicFrameClock {
        private var index = 0
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            mark("wait")
            val result = base.withFrameNanos {
                val trace = tracing && ++index <= 5
                if (trace) Trace.beginSection("LabTick $turn $index")
                mark("clock", it)
                val r = onFrame(it)
                if (probe == "clock") mark("exit") else sample()
                if (trace) Trace.endSection()
                r
            }
            mark("resume")
            return result
        }
    }

    @Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hints = intent.getIntExtra("hints", 0)
        stationary = intent.getStringExtra("stationary") ?: "normal"
        if (hints != 0) {
            System.loadLibrary("turnhint")
            check(openHint() == 0)
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        File(filesDir, "events.csv").delete()
        val easing = when (curve) {
            "linear" -> LinearEasing
            "threshold" -> Easing { t ->
                val value = FastOutSlowInEasing.transform(t)
                if (value * width < .5f) 0f else value
            }
            else -> FastOutSlowInEasing
        }
        val selected = if (!tracing) easing else Easing { t ->
            easing.transform(t).also { mark("requested", (it * width).toRawBits().toLong()) }
        }
        if (mode == "resident" || mode == "clockview") {
            check(android.os.Build.VERSION.SDK_INT >= 36)
            val proof = intent.getBooleanExtra("proof", false)
            val stamp = intent.getBooleanExtra("stamp", false)
            val control = if (mode == "clockview") Control().also { setContentView(it) } else null
            if (control == null) resident = ResidentViewport(this, 4) { page ->
                Box(Modifier.fillMaxSize().background(Color(if (page % 2 == 0) BLUE else GOLD))) {
                    if (proof) androidx.compose.foundation.text.BasicText(
                        "TURN LAB   /   PAGE ${page + 1}", Modifier.padding(48.dp))
                }
            }
            val clock = TurnClock().also { turnClock = it }
            var x = 0
            position = { if (width == 0) 0f else x.toFloat() / width }
            start = { direction ->
                val from = x
                val id = turn
                clock.run(ms, commandTime, width, { distance ->
                    x = from + direction * distance
                    val displacement = (direction * distance).toLong()
                    if (control != null) {
                        control.fraction = x.toFloat() / width
                        control.invalidate()
                    } else {
                        checkNotNull(resident).move(x, stamp)
                    }
                    mark("sent", displacement, id)
                }, ::done)
            }
        } else if (mode == "sheet") {
            check(android.os.Build.VERSION.SDK_INT >= 35)
            surface = SheetSurface(this, intArrayOf(BLUE, GOLD))
            position = { sheetPage.toFloat() }
            start = { direction -> sheetPage += direction }
        } else if (mode == "view") {
            setContentView(Control())
        } else setContent {
            composeOwner = androidx.compose.ui.platform.LocalView.current
            val scope = rememberCoroutineScope()
            val base = if (lab) 1 else 10
            val pager = rememberPagerState(initialPage = base) { if (mode == "burst") 11 else if (lab) 6 else 21 }
            val x = remember { Animatable(0f) }
            val full = Modifier.fillMaxSize()
            if (mode == "solid") {
                val composed = if (curve == "compose") colorPage else null
                Box(full.drawBehind {
                    val page = composed ?: colorPage
                    drawRect(Color(if (page % 2 == 0) BLUE else GOLD))
                    mark("paint", page.toLong())
                })
            } else if (mode == "pager" || mode == "commit" || mode == "sub" || mode == "retained" || mode == "burst") {
                val item: @Composable (Int) -> Unit = { page ->
                    val sheet = if (lab && !instant && mode == "commit")
                        full.then(virtual.page(page - base)).graphicsLayer {} else full
                    val version = if (stress && page == 5) revision else 0
                    val paper = sheet.background(Color(if ((page - base + version) % 2 == 0) BLUE else GOLD))
                    if (!lab && neighbor == "off") Box(paper) else {
                        val token = remember(page) { (++serial * 100 + page).also { mark("create", it) } }
                        val checked = if (stage == "off") paper else paper.onGloballyPositioned {
                            if (it.positionInRoot().x.roundToInt() == 0 && it.size.width == width)
                                mark("centered", page.toLong())
                        }
                        Box(checked.layout { measurable, constraints ->
                            if (lab) mark("measuring", token)
                            val child = measurable.measure(constraints)
                            check(child.width == constraints.maxWidth && child.height == constraints.maxHeight)
                            mark("measure", token)
                            layout(child.width, child.height) {
                                child.place(0, 0)
                                if (lab) mark("place", token)
                                if (!placed && page == destination) {
                                    placed = true
                                    mark("placed", token)
                                }
                            }
                        })
                    }
                }
                if (mode == "retained") retained.Render(if (stress) full.padding(inset.dp) else full, item)
                else if (mode == "sub") slots.Render(item)
                else HorizontalPager(
                    pager, full, beyondViewportPageCount = if (lab) windowPages else 0
                ) { page -> item(page) }
            } else if (mode == "fixed" || mode == "driven" || mode == "strip") {
                // Three reusable slots. Rebind only the far slot after settling.
                Box(full) {
                    for (slot in 0..2) {
                        val page = center + (slot - center + 1).mod(3) - 1
                        val motion = if (mode == "strip") full.then(strip.page(page)).graphicsLayer {}
                        else full.graphicsLayer {
                            val pos = if (mode == "fixed" && !predict) x.value else driven
                            translationX = ((page - pos) * size.width).roundToInt().toFloat()
                            if (turn > 0 && page == origin.toInt()) mark("layer", -translationX.toLong())
                        }
                        Box(motion.background(Color(if (page % 2 == 0) BLUE else GOLD)))
                    }
                }
            } else Canvas(full) {
                drawRect(Color(BLUE))
                drawRect(Color(GOLD), Offset(x.value * size.width, 0f), Size(size.width / 2, size.height))
            }
            SideEffect {
                if (neighbor != "off") prepare = { id ->
                    if (prepared(id)) {
                        val page = pager.currentPage + step(id)
                        mark("prepare", page.toLong())
                        val handle = pager.prefetchState.schedulePrecompositionAndPremeasure(
                            page, pager.premeasureConstraints
                        ) { mark("ready", page.toLong()) }
                        cancelPrep = { handle.cancel() }
                    }
                }
                position = if (mode == "retained") { { retained.position - base } } else if (mode == "sub") { { (slots.page - base).toFloat() } } else if (mode == "solid") { { colorPage.toFloat() } } else if (mode == "pager" || mode == "commit" || mode == "burst") {
                    { (pager.currentPage - base) + pager.currentPageOffsetFraction + virtual.position }
                } else if (mode == "strip") { { strip.position } }
                else if (mode == "driven" || predict) { { driven } } else { { x.value } }
                start = if (mode == "burst") { _ ->
                    scope.launch(Dispatchers.Main.immediate) {
                        val dir = if (turn % 2 == 1) 1 else -1
                        // In the control, substitute jumps for the first forward scroll.
                        // Both sequences end with a backward scroll then two jump batches.
                        val firstScroll = if (intent.getBooleanExtra("jumpsFirst", false)) -1 else -2
                        val pattern = intArrayOf(0, 8, 25, -1, firstScroll, 0, 8, 25, -1, -2, 8, 25)
                        val gap = if (turn <= 2) 8 else pattern[(turn - 3) % pattern.size]
                        mark("gap", gap.toLong())
                        suspend fun steps(advance: suspend (Int) -> Unit) {
                            repeat(8) { j ->
                                if (gap < 0) withFrameNanos { mark("tick", it) }
                                else if (j > 0 && gap > 0) delay(gap.toLong())
                                val to = pager.currentPage + dir
                                mark("step", to.toLong())
                                advance(to)
                                check(pager.currentPage == to && pager.currentPageOffsetFraction == 0f)
                                mark("arrive", to.toLong())
                            }
                        }
                        if (gap == -2) pager.scroll {
                            steps { scrollBy(dir * pager.layoutInfo.pageSize.toFloat()) }
                        } else steps { pager.scrollToPage(it) }
                        done()
                    }
                } else if (mode == "retained") { direction ->
                    val target = retained.target + direction
                    mark("entry", target.toLong())
                    retained.navigate(target, ms, commandTime)
                } else if (instant && mode == "solid") { direction ->
                    mark("mutate")
                    colorPage += direction
                    mark("mutated")
                    done()
                } else if (mode == "driven") ::drive else { direction ->
                    if (lab) mark("submit")
                    scope.launch(if (predict || lab) Dispatchers.Main.immediate else kotlin.coroutines.EmptyCoroutineContext) {
                        mark("launch")
                        if (mode == "sub") {
                            val target = slots.page + direction
                            mark("entry", target.toLong())
                            mark("mutate")
                            slots.move(target, deferred(turn))
                            mark("mutated")
                            done()
                            return@launch
                        }
                        if (instant || mode == "commit") {
                            val target = pager.currentPage + direction
                            mark("entry", target.toLong())
                            if (mode == "strip") {
                                mark("mutate")
                                strip.moveTo(origin + direction)
                                center = strip.position.roundToInt()
                                mark("mutated")
                                done()
                                return@launch
                            }
                            if (mode == "pager") {
                                mark("mutate")
                                if (stage != "off" && deferred(turn)) pager.requestScrollToPage(target)
                                else pager.scrollToPage(target)
                                mark("mutated")
                            } else {
                                pager.scroll {
                                    mark("locked")
                                    with(pager) { updateTargetPage(target) }
                                    if (!instant) {
                                        destination = target - base
                                        timeline { value ->
                                            virtual.moveTo(if (value < 1f) direction * value else 0f)
                                            if (value < 1f) sample()
                                        }
                                    }
                                    mark("mutate")
                                    with(pager) { updateCurrentPage(target) }
                                    mark("mutated")
                                }
                                mark("unlocked")
                            }
                            check(!pager.isScrollInProgress && pager.settledPage == target)
                            mark("settled", target.toLong())
                            done()
                            return@launch
                        }
                        if (predict) {
                            mark("entry")
                            if (mode == "pager") {
                                val target = pager.currentPage + direction
                                pager.scroll {
                                    val distance = direction * pager.layoutInfo.pageSize
                                    var consumed = 0f
                                    timeline { value -> consumed += scrollBy(value * distance - consumed) }
                                }
                                check(pager.currentPage == target && pager.currentPageOffsetFraction == 0f)
                            } else if (mode == "strip") {
                                timeline { value ->
                                    strip.moveTo(origin + direction * value)
                                    if (lab) sample()
                                }
                                center = strip.position.roundToInt()
                            } else {
                                timeline { value -> driven = origin + direction * value }
                                center = driven.roundToInt()
                            }
                            done()
                            return@launch
                        }
                        if (direct && turn > 2) {
                            val target = pager.currentPage + direction
                            pager.scroll {
                                // Undo the interior fraction so the next turn starts with no residual.
                                for ((i, delta) in floatArrayOf(0f, .31f, .69f, 1f, .31f, -.31f).withIndex()) {
                                    if (tracing) Trace.beginSection("LabDelta $turn ${i+1}")
                                    mark("delta", (direction * delta).toRawBits().toLong())
                                    val consumed = scrollBy(direction * delta)
                                    mark("consumed", consumed.toRawBits().toLong())
                                    sample()
                                    if (tracing) Trace.endSection()
                                }
                            }
                            pager.scrollToPage(target)
                            done()
                            return@launch
                        }
                        val observer = if (probe != "full") null else launch(start = CoroutineStart.UNDISPATCHED) {
                            snapshotFlow { position() }.first { it != origin }
                            mark("observed", pixels())
                        }
                        try {
                            suspend fun animate() {
                                val spec = tween<Float>(ms, easing = selected)
                                if (mode == "pager") {
                                    val target = pager.currentPage + direction
                                    mark("entry", target.toLong())
                                    pager.animateScrollToPage(target, animationSpec = spec)
                                } else {
                                    mark("entry")
                                    x.animateTo(if (mode == "fixed") origin + direction else if (origin == 0f) .5f else 0f, spec)
                                }
                            }
                            if (probe == "bare" && (!lab || lean)) animate()
                            else withContext(Clock(checkNotNull(coroutineContext[MonotonicFrameClock]))) { animate() }
                        } finally { observer?.cancel() }
                        if (mode == "fixed") center = x.value.roundToInt()
                        done()
                    }
                }
            }
        }
        val root = window.decorView
        root.viewTreeObserver.addOnDrawListener {
            if (turn > 0 && ::position.isInitialized) {
                val px = pixels()
                mark("draw", px)
                if (startupCpu != 0L && px != 0L) {
                    // The hint session covers startup only. Exclude time suspended
                    // for vsync and report after the first moving traversal.
                    val duration = cpu[n-1] - startupCpu
                    startupCpu = 0L
                    val id = turn
                    handler.post { mark("reported", reportHint(duration).toLong(), id) }
                }
            }
        }
        root.postDelayed({
            check(::start.isInitialized && root.width > 0)
            width = root.width
            if (stress) exercise() else if (auto) issue() else armed = true
        }, if (lab && auto) 8000 else 1000)
    }

    private fun exercise() {
        turn = count + 2
        origin = 0f
        fun go(page: Int, duration: Int) {
            mark("go", page.toLong())
            retained.navigate(page, duration, System.nanoTime())
        }
        go(2, 400)
        handler.postDelayed({ go(1, 400) }, 115)
        handler.postDelayed({ go(2, 0); go(3, 0); go(4, 0); go(3, 0) }, 550)
        handler.postDelayed({ check(retained.position == 3f); go(-2, 400) }, 850)
        handler.postDelayed({ check(retained.position == 0f); go(20, 0) }, 1150)
        handler.postDelayed({ check(retained.position == 5f); inset = 12; revision++ }, 1450)
        handler.postDelayed({ inset = 0; revision++ }, 1650)
        handler.postDelayed({ go(4, 400) }, 1850)
        handler.postDelayed({ stressFinal = true; go(3, 0) }, 1950)
    }

    // Android 13+ lab control. The curve starts at the command and is sampled
    // for the expected presentation of each frame, not its start timestamp.
    private suspend fun timeline(apply: (Float) -> Unit) {
        val clock = Choreographer.getInstance()
        var t = 0f
        while (t < 1f) {
            val present = suspendCancellableCoroutine<Long> { continuation ->
                val callback = Choreographer.VsyncCallback { data ->
                    continuation.resumeWith(Result.success(data.preferredFrameTimeline.expectedPresentationTimeNanos))
                }
                continuation.invokeOnCancellation { clock.removeVsyncCallback(callback) }
                clock.postVsyncCallback(callback)
            }
            mark("expected", present)
            t = ((present - commandTime) / (ms * 1e6f)).coerceIn(t, 1f)
            val value = FastOutSlowInEasing.transform(t)
            apply(value)
            if (lab && value >= 1f) break
        }
    }

    private fun drive(direction: Int) {
        val clock = Choreographer.getInstance()
        val zero = System.nanoTime()
        mark("entry")
        frame = object : Choreographer.FrameCallback {
            override fun doFrame(time: Long) {
                val t = ((time - zero) / (ms * 1e6f)).coerceIn(0f, 1f)
                driven = origin + direction * FastOutSlowInEasing.transform(t)
                if (t < 1f) clock.postFrameCallback(this) else {
                    frame = null
                    center = driven.roundToInt()
                    done()
                }
            }
        }.also { clock.postFrameCallback(it) }
    }

    private inner class Control : View(this@Main) {
        val paint = Paint().apply { color = GOLD }
        var fraction = 0f
        init {
            position = { fraction }
            start = if (instant) { direction ->
                mark("mutate")
                fraction += direction
                invalidate()
                mark("mutated")
                done()
            } else if (lab && ms == 400) { direction ->
                // Full-width color boundary with the same easing math as the pager.
                val animator = ValueAnimator.ofFloat(origin, origin + direction)
                animator.duration = ms.toLong()
                animator.interpolator = android.animation.TimeInterpolator { FastOutSlowInEasing.transform(it) }
                animator.addUpdateListener {
                    fraction = it.animatedValue as Float
                    if (stationary != "skip" || fraction != origin) invalidate()
                }
                animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = done()
                })
                mark("entry")
                animator.start()
            } else { _: Int ->
                val animator = ValueAnimator.ofFloat(origin, if (origin == 0f) .5f else 0f)
                animator.duration = ms.toLong()
                animator.interpolator = PathInterpolator(.4f, 0f, .2f, 1f)
                animator.addUpdateListener {
                    mark("update")
                    fraction = it.animatedValue as Float
                    sample()
                    invalidate()
                }
                animator.addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = done()
                })
                mark("entry")
                animator.start()
            }
        }
        override fun onDraw(canvas: Canvas) {
            if (instant) {
                canvas.drawColor(if (fraction.toInt() % 2 == 0) BLUE else GOLD)
                mark("paint", fraction.toLong())
                return
            }
            if (lab && ms == 400) {
                val left = kotlin.math.floor(fraction).toInt()
                val edge = ((1f - (fraction - left)) * width).roundToInt().toFloat()
                canvas.drawColor(if (left % 2 == 0) BLUE else GOLD)
                paint.color = if (left % 2 == 0) GOLD else BLUE
                canvas.drawRect(edge, 0f, width.toFloat(), height.toFloat(), paint)
                return
            }
            canvas.drawColor(BLUE)
            canvas.drawRect(width * fraction, 0f, width * (fraction + .5f), height.toFloat(), paint)
        }
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (lab && !auto && armed && (!busy || mode == "retained") && e.actionMasked == MotionEvent.ACTION_DOWN) {
            // One regular and one intercepted warmup. Invert assignment
            // on the second six-turn route so each position sees both.
            val id = turn + 1
            intercept = pairedTouch && (if (id <= 2) id == 2 else
                ((id - 3) % 6 in 1..2 || (id - 3) % 6 == 5) xor ((id - 3) / 6 % 2 == 1))
            mark("down", e.eventTime, id)
            if (hints and 1 != 0) mark("downHint", increase(true).toLong(), id)
            if (stationary == "down") composeOwner.invalidate()
            if (pairedTouch) mark("intercept", if (intercept) 1 else 0, id)
        }
        if (!auto && armed && (!busy || mode == "retained") && e.actionMasked == MotionEvent.ACTION_UP) {
            issue(e)
        }
        return if (intercept) true else super.dispatchTouchEvent(e)
    }

    private fun issue(e: MotionEvent? = null) {
        check(!busy || mode == "retained")
        turn++
        if (e != null) {
            if (lab) mark("receipt", e.eventTime)
            mark("downTime", e.downTime)
            mark("up", e.eventTime)
        }
        val now = SystemClock.uptimeMillis()
        if (stage != "off") mark("deferred", if (deferred(turn)) 1 else 0)
        mark("command", now)
        commandTime = times[n-1]
        if (hints != 0 && ms != 0) startupCpu = cpu[n-1]
        if (hints and 2 != 0) mark("upHint", increase(false).toLong())
        val deadline = now + cadence
        busy = true
        origin = position()
        if (stationary == "up") composeOwner.invalidate()
        moved = false
        if (probe != "bare") android.view.Choreographer.getInstance().postFrameCallback { mark("vsync", it) }
        if (neighbor != "off") {
            destination = 10 + origin.roundToInt() + step(turn)
            placed = false
            mark("target", destination.toLong())
        }
        when (pipeline) {
            "off" -> start(step(turn))
            "target", "invert" -> targetTurn()
            else -> pipelineTurn()
        }
        if (auto && turn > 2 && turn < count + 2) handler.postAtTime({ issue() }, deadline)
    }

    @android.annotation.TargetApi(35)
    private fun targetTurn() {
        check(android.os.Build.VERSION.SDK_INT >= 35)
        val id = turn
        val i = (id - 3).coerceAtLeast(0)
        val arm = if (id <= 2) id-1 else ((if (pipeline == "invert") 2-i%3 else i%3) + i/6)%3
        mark("targetArm", arm.toLong())
        start(step(id))
        fun submit(token: Long?) {
            mark("submitToken", token ?: -1, id)
            if (mode == "sheet") {
                checkNotNull(surface).present(sheetPage.mod(2), token)
                done()
            } else if (token != null) {
                val tx = android.view.SurfaceControl.Transaction().setFrameTimeline(token)
                check(checkNotNull(window.decorView.rootSurfaceControl).applyTransactionOnDraw(tx))
            }
            mark("submitted", 0, id)
        }
        if (mode == "sheet" && arm == 2) submit(null)
        else Choreographer.getInstance().postVsyncCallback { data ->
            val preferred = data.preferredFrameTimeline
            val first = data.frameTimelines.first()
            mark("defaultId", preferred.vsyncId, id)
            mark("defaultTime", preferred.expectedPresentationTimeNanos, id)
            mark("firstId", first.vsyncId, id)
            mark("firstTime", first.expectedPresentationTimeNanos, id)
            mark("firstDeadline", first.deadlineNanos, id)
            submit(when (arm) { 0 -> preferred.vsyncId; 1 -> first.vsyncId; else -> null })
        }
    }

    // Rotate the assignment for each six-turn route. Every direction and
    // destination sees all three cases. Sleep holds the UI thread without
    // burning CPU. Post the observer only after the actual draw invalidation.
    private fun pipelineTurn() {
        val id = turn
        val i = (id - 3).coerceAtLeast(0)
        val arm = if (id < 3) 0 else ((if (pipeline == "reverse") 2 - i % 3 else i % 3) + i / 6) % 3
        mark("arm", arm.toLong())
        if (arm == 1) SystemClock.sleep(10)
        mark("beforeStart")
        start(step(id))
        mark("afterStart")
        Choreographer.getInstance().postVsyncCallback { data ->
            val preferred = data.preferredFrameTimeline
            mark("preferredId", preferred.vsyncId, id)
            mark("preferredPresent", preferred.expectedPresentationTimeNanos, id)
            mark("preferredDeadline", preferred.deadlineNanos, id)
            mark("earliestPresent", data.frameTimelines.first().expectedPresentationTimeNanos, id)
        }
        if (arm == 2) SystemClock.sleep(10)
        mark("unblocked")
    }

    private fun done() {
        mark("end", pixels())
        if (hints != 0 && ms == 0) {
            val duration = times[n-1] - commandTime
            val id = turn
            handler.post { mark("reported", reportHint(duration).toLong(), id) }
        }
        cancelPrep?.invoke()
        cancelPrep = null
        if (prepare != null && turn in 2 until count + 2) {
            val next = turn + 1
            handler.postDelayed({ if (turn + 1 == next) prepare?.invoke(next) }, 100)
        }
        busy = false
        if (lab) {
            mark("available")
            handler.post { mark("queue") }
        }
        if (turn == 2 && auto) handler.postDelayed({ issue() }, idle)
        if (turn == count + 2) {
            armed = false
            if (lean) handler.postDelayed({ window.decorView.invalidate() }, 1050)
            handler.postDelayed({
                val tmp = File(filesDir, "events.tmp")
                tmp.bufferedWriter().use { out ->
                    out.appendLine("turn,event,ns,cpu,value")
                    for (i in 0 until n)
                        out.appendLine("${ids[i]},${names[i]},${times[i]},${cpu[i]},${values[i]}")
                }
                check(tmp.renameTo(File(filesDir, "events.csv")))
                if (intent.getBooleanExtra("export", false)) {
                    val bytes = java.io.ByteArrayOutputStream()
                    java.util.zip.DeflaterOutputStream(bytes).use { it.write(File(filesDir, "events.csv").readBytes()) }
                    android.util.Base64.encodeToString(bytes.toByteArray(), android.util.Base64.NO_WRAP)
                        .chunked(3000).forEachIndexed { i, text -> android.util.Log.i("TurnData", "$i $text") }
                    android.util.Log.i("TurnData", "END $n")
                }
            }, if (lean) 1200 else 350)
        } else if (turn == 1 && auto) handler.postDelayed({ issue() }, 300)
    }

    override fun onDestroy() {
        turnClock?.cancel()
        resident?.close()
        if (hints != 0) closeHint()
        surface?.close()
        if (mode == "retained") retained.cancel()
        frame?.let { Choreographer.getInstance().removeFrameCallback(it) }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
