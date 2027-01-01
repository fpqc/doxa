package io.github.fpqc.doxa.pdf

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorRect
import io.github.fpqc.doxa.shared.pdf.invertPdfArgbIfUnprotected
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

// Nonlinear conversion is intentionally serialized. A fling can invalidate
// several page/tile jobs in one frame; allowing every cancelled job to copy a
// multi-megapixel bitmap concurrently causes a native-memory spike and blocks
// the renderer long enough to produce jank. Row-level cancellation below lets
// the newest visible job take over quickly.
private val pdfReverseTransformMutex = Mutex()
private const val MAX_REVERSE_TILE_CACHE_ENTRIES = 16
private const val MAX_REVERSE_TILE_CACHE_BYTES = 32L * 1024L * 1024L


@Composable
internal fun rememberPdfReverseBitmap(
    bitmap: Bitmap?,
    mode: PdfReverseColorMode,
    protectedRects: List<Rect> = emptyList(),
    targetWidth: Int = bitmap?.width ?: 0,
    targetHeight: Int = bitmap?.height ?: 0,
    targetOriginX: Int = 0,
    targetOriginY: Int = 0,
    forceBitmapTransform: Boolean = false,
    transformGeneration: Long? = null,
): Bitmap? {
    return produceState<Bitmap?>(
        initialValue = if (mode == PdfReverseColorMode.RGB && !forceBitmapTransform) bitmap else null,
        bitmap,
        mode,
        protectedRects,
        targetWidth,
        targetHeight,
        targetOriginX,
        targetOriginY,
        forceBitmapTransform,
    ) {
        val source = bitmap
        if (source == null || (mode == PdfReverseColorMode.RGB && !forceBitmapTransform)) {
            value = source
            return@produceState
        }
        val activeTransformGeneration = transformGeneration
            ?: PdfReverseTransformGeneration.begin(mode)
        var transformed: Bitmap? = null
        try {
            transformed = withContext(Dispatchers.Default) {
                source.copyWithPdfReverseColor(
                    mode = mode,
                    protectedRects = protectedRects,
                    targetWidth = targetWidth,
                    targetHeight = targetHeight,
                    targetOriginX = targetOriginX,
                    targetOriginY = targetOriginY,
                    forceBitmapTransform = forceBitmapTransform,
                    transformGeneration = activeTransformGeneration,
                )
            }
            value = transformed
            // Bitmap.recycle() is process-fatal when HWUI still has a reference
            // to the image from a previous frame. Retire it after Compose has
            // dropped this producer and HWUI has crossed several frames.
            awaitCancellation()
        } finally {
            transformed
                ?.takeUnless { it === source }
                ?.let { PdfReverseBitmapRetirement.schedule(it, "bitmap-producer-dispose") }
        }
    }.value
}

@Composable
internal fun rememberPdfReverseTiles(
    tiles: List<PdfTile>,
    mode: PdfReverseColorMode,
    protectedRects: List<Rect> = emptyList(),
    forceBitmapTransform: Boolean = false,
    transformGeneration: Long? = null,
): List<PdfTile> {
    // Tile state is appended/replaced incrementally while a zoom settles. Keep
    // transformed copies by source identity so adding one tile does not copy
    // and walk every already-visible tile again (the old map() implementation
    // made a 12-tile viewport perform roughly 78 full conversions).
    val transformedCache = remember(mode, forceBitmapTransform, protectedRects) {
        IdentityHashMap<Bitmap, PdfTile>()
    }
    DisposableEffect(transformedCache) {
        onDispose {
            val retired = synchronized(transformedCache) {
                val values = transformedCache.entries
                    .filter { (source, transformed) -> source !== transformed.bitmap }
                    .map { it.value }
                transformedCache.clear()
                values
            }
            retired.forEach { tile ->
                PdfReverseBitmapRetirement.schedule(tile.bitmap, "tile-cache-dispose")
            }
        }
    }
    return produceState(
        initialValue = if (mode == PdfReverseColorMode.RGB && !forceBitmapTransform) tiles else emptyList(),
        tiles,
        mode,
        protectedRects,
        forceBitmapTransform,
    ) {
        if (mode == PdfReverseColorMode.RGB && !forceBitmapTransform) {
            value = tiles
            return@produceState
        }
        val activeTransformGeneration = transformGeneration
            ?: PdfReverseTransformGeneration.begin(mode)
        var latestTransformed: List<PdfTile>? = null
        try {
            val transformed = withContext(Dispatchers.Default) {
            val activeSources = tiles.mapTo(HashSet()) { it.bitmap }
            val removed = mutableListOf<PdfTile>()
            synchronized(transformedCache) {
                val iterator = transformedCache.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (entry.key !in activeSources) {
                        removed += entry.value
                        iterator.remove()
                    }
                }
            }
            removed.forEach { PdfReverseBitmapRetirement.schedule(it.bitmap, "tile-source-removed") }
            tiles.map { tile ->
                var staleCached: PdfTile? = null
                val cached = synchronized(transformedCache) {
                    val candidate = transformedCache[tile.bitmap]
                    if (
                        candidate != null &&
                        candidate.tileId == tile.tileId &&
                        candidate.renderScale == tile.renderScale &&
                        candidate.renderRect == tile.renderRect
                    ) {
                        PdfReverseBitmapRetirement.retain(candidate.bitmap)
                        candidate
                    } else {
                        staleCached = candidate
                        transformedCache.remove(tile.bitmap)
                        null
                    }
                }
                staleCached
                    ?.takeUnless { it.bitmap === tile.bitmap }
                    ?.let { PdfReverseBitmapRetirement.schedule(it.bitmap, "tile-cache-stale") }
                cached?.let { return@map it }
                val tileProtectedRects = protectedRects.mapNotNull { rect ->
                    val left = max(rect.left, tile.renderRect.left)
                    val top = max(rect.top, tile.renderRect.top)
                    val right = min(rect.right, tile.renderRect.right)
                    val bottom = min(rect.bottom, tile.renderRect.bottom)
                    if (right <= left || bottom <= top) return@mapNotNull null
                    Rect(left, top, right, bottom)
                }
                var convertedBitmap: Bitmap? = null
                try {
                    convertedBitmap = tile.bitmap.copyWithPdfReverseColor(
                        mode = mode,
                        protectedRects = tileProtectedRects,
                        targetWidth = tile.renderRect.width(),
                        targetHeight = tile.renderRect.height(),
                        targetOriginX = tile.renderRect.left,
                        targetOriginY = tile.renderRect.top,
                        forceBitmapTransform = forceBitmapTransform,
                        transformGeneration = activeTransformGeneration,
                    )
                    currentCoroutineContext().ensureActive()
                    val outputBitmap = convertedBitmap
                    val converted = tile.copy(bitmap = outputBitmap)
                    convertedBitmap = null
                    PdfReverseBitmapRetirement.retain(converted.bitmap)
                    val cacheIt = synchronized(transformedCache) {
                        val existing = transformedCache[tile.bitmap]
                        val currentBytes = transformedCache.values.sumOf { cachedTile ->
                            cachedTile.bitmap.allocationByteCount.toLong().coerceAtLeast(0L)
                        } - (existing?.bitmap?.allocationByteCount?.toLong() ?: 0L)
                        if (
                            transformedCache.size < MAX_REVERSE_TILE_CACHE_ENTRIES &&
                            currentBytes + converted.bitmap.allocationByteCount <= MAX_REVERSE_TILE_CACHE_BYTES
                        ) {
                            transformedCache[tile.bitmap] = converted
                            true
                        } else {
                            false
                        }
                    }
                    if (!cacheIt) {
                        // The current produceState value owns this output until
                        // the next generation; its finally block retires it if
                        // it was intentionally left outside the bounded cache.
                    }
                    converted
                } finally {
                    convertedBitmap
                        ?.takeUnless { it === tile.bitmap }
                        ?.let { PdfReverseBitmapRetirement.schedule(it, "tile-transform-cancelled") }
                }
            }
            }
            latestTransformed = transformed
            value = transformed
            awaitCancellation()
        } finally {
            latestTransformed?.forEach { tile ->
                val isCached = synchronized(transformedCache) {
                    transformedCache.values.any { cached -> cached.bitmap === tile.bitmap }
                }
                if (!isCached && tile.bitmap !== tiles.firstOrNull { it.bitmap === tile.bitmap }?.bitmap) {
                    PdfReverseBitmapRetirement.schedule(tile.bitmap, "tile-producer-dispose")
                }
            }
        }
    }.value
}

/**
 * Applies the Okular-compatible nonlinear reverse transform once to a bitmap copy.
 * [protectedRects] are in the target/page coordinate space; those pixels are copied
 * unchanged for the Preserve Image Colors policy.
 */
private suspend fun Bitmap.copyWithPdfReverseColor(
    mode: PdfReverseColorMode,
    protectedRects: List<Rect>,
    targetWidth: Int,
    targetHeight: Int,
    targetOriginX: Int = 0,
    targetOriginY: Int = 0,
    forceBitmapTransform: Boolean = false,
    transformGeneration: Long,
): Bitmap {
    if (mode == PdfReverseColorMode.RGB && !forceBitmapTransform) return this
    currentCoroutineContext().ensureActive()
    val transformStartedAt = SystemClock.uptimeMillis()
    Timber.tag("PdfReversePerf").d(
        "transform-start mode=${mode.id} generation=$transformGeneration " +
            "source=${width}x$height protected=${protectedRects.size}"
    )

    val safeTargetWidth = targetWidth.coerceAtLeast(1)
    val safeTargetHeight = targetHeight.coerceAtLeast(1)
    val protectedSourceRects = protectedRects.mapNotNull { rect ->
        val left = (((rect.left - targetOriginX).toFloat() / safeTargetWidth) * width)
            .toInt().coerceIn(0, width)
        val top = (((rect.top - targetOriginY).toFloat() / safeTargetHeight) * height)
            .toInt().coerceIn(0, height)
        val right = (((rect.right - targetOriginX).toFloat() / safeTargetWidth) * width)
            .toInt().coerceIn(0, width)
        val bottom = (((rect.bottom - targetOriginY).toFloat() / safeTargetHeight) * height)
            .toInt().coerceIn(0, height)
        Rect(left, top, right, bottom)
            .takeIf { it.width() > 0 && it.height() > 0 }
            ?.let { PdfReverseColorRect(it.left, it.top, it.right, it.bottom) }
    }

    return pdfReverseTransformMutex.withLock {
        currentCoroutineContext().ensureActive()
        if (!PdfReverseTransformGeneration.isCurrent(transformGeneration)) {
            throw CancellationException("stale reverse-color transform generation")
        }
        // Lease the source only for the native copy. All pixel iteration below
        // is performed on the independent result, so a page/tile can be
        // returned to the pool as soon as this snapshot has been made.
        val result = PdfBitmapUseRegistry.withLease(this@copyWithPdfReverseColor) {
            copy(config ?: Bitmap.Config.ARGB_8888, true)
        } ?: throw CancellationException("source bitmap unavailable")
        if (width <= 0 || height <= 0) return@withLock result

        try {
            val pixels = IntArray(width)
            for (y in 0 until height) {
                currentCoroutineContext().ensureActive()
                if (!PdfReverseTransformGeneration.isCurrent(transformGeneration)) {
                    throw CancellationException("stale reverse-color transform generation")
                }
                result.getPixels(pixels, 0, width, 0, y, width, 1)
                for (x in 0 until width) {
                    pixels[x] = invertPdfArgbIfUnprotected(pixels[x], x, y, mode, protectedSourceRects)
                }
                result.setPixels(pixels, 0, width, 0, y, width, 1)
                }
            Timber.tag("PdfReversePerf").d(
                "transform-complete mode=${mode.id} generation=$transformGeneration " +
                    "size=${width}x$height bytes=${result.allocationByteCount} " +
                    "duration=${SystemClock.uptimeMillis() - transformStartedAt}ms"
            )
            result
        } catch (error: Throwable) {
            // A cancelled transform has not been handed to Compose/HWUI yet,
            // so dispose its private copy immediately instead of retaining a
            // multi-megapixel bitmap until the next GC cycle.
            safeRecyclePdfBitmap(result)
            if (error is CancellationException) {
                Timber.tag("PdfReversePerf").d(
                    "transform-cancel mode=${mode.id} generation=$transformGeneration " +
                        "size=${width}x$height duration=${SystemClock.uptimeMillis() - transformStartedAt}ms"
                )
            } else {
                Timber.tag("PdfReversePerf").e(error, "transform-failed mode=${mode.id}")
            }
            if (error is CancellationException) throw error
            throw error
        }
    }
}
