package io.github.fpqc.doxa

import android.graphics.Bitmap
import io.github.fpqc.doxa.ml.SpeechBubble
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

private data class SpeechBubbleCacheKey(
    val documentId: String,
    val pageIndex: Int
)

private data class CachedSpeechBubble(
    val leftFraction: Float,
    val topFraction: Float,
    val rightFraction: Float,
    val bottomFraction: Float,
    val maskBitmap: Bitmap?
)

/** Share one detection per document page and scale the result to each caller's bitmap. */
internal class SpeechBubbleCache(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
) {
    private val registration = Any()
    private val speechBubbleCache = ConcurrentHashMap<SpeechBubbleCacheKey, List<CachedSpeechBubble>>()
    private val speechBubbleDetectionJobs = mutableMapOf<SpeechBubbleCacheKey, Deferred<List<CachedSpeechBubble>>>()

    private fun normalizeSpeechBubbles(
        bubbles: List<SpeechBubble>,
        width: Int,
        height: Int
    ): List<CachedSpeechBubble> {
        if (width <= 0 || height <= 0) return emptyList()
        val widthF = width.toFloat()
        val heightF = height.toFloat()
        return bubbles.mapNotNull { bubble ->
            val bounds = bubble.bounds
            if (bounds.width() <= 0f || bounds.height() <= 0f) {
                null
            } else {
                CachedSpeechBubble(
                    leftFraction = (bounds.left / widthF).coerceIn(0f, 1f),
                    topFraction = (bounds.top / heightF).coerceIn(0f, 1f),
                    rightFraction = (bounds.right / widthF).coerceIn(0f, 1f),
                    bottomFraction = (bounds.bottom / heightF).coerceIn(0f, 1f),
                    maskBitmap = bubble.maskBitmap
                )
            }
        }
    }

    private fun scaleCachedSpeechBubbles(
        bubbles: List<CachedSpeechBubble>,
        width: Int,
        height: Int
    ): List<SpeechBubble> {
        if (width <= 0 || height <= 0) return emptyList()
        val widthF = width.toFloat()
        val heightF = height.toFloat()
        return bubbles.mapNotNull { bubble ->
            val bounds = android.graphics.RectF(
                bubble.leftFraction * widthF,
                bubble.topFraction * heightF,
                bubble.rightFraction * widthF,
                bubble.bottomFraction * heightF
            )
            if (bounds.width() <= 0f || bounds.height() <= 0f) {
                null
            } else {
                SpeechBubble(bounds = bounds, maskBitmap = bubble.maskBitmap)
            }
        }
    }

    fun hasCachedSpeechBubbles(documentId: String, pageIndex: Int): Boolean {
        return speechBubbleCache.containsKey(SpeechBubbleCacheKey(documentId, pageIndex))
    }

    suspend fun get(
        documentId: String,
        pageIndex: Int,
        bitmap: Bitmap,
        detect: suspend () -> List<SpeechBubble>,
    ): List<SpeechBubble> {
        val key = SpeechBubbleCacheKey(documentId = documentId, pageIndex = pageIndex)

        val cachedBeforeLock = speechBubbleCache[key]
        if (cachedBeforeLock != null) {
            return scaleCachedSpeechBubbles(cachedBeforeLock, bitmap.width, bitmap.height)
        }

        var suppliedImage = false
        val detectionJob: Deferred<List<CachedSpeechBubble>>
        synchronized(registration) {
            val cachedInsideLock = speechBubbleCache[key]
            if (cachedInsideLock != null) {
                detectionJob = CompletableDeferred(cachedInsideLock)
            } else {
                // Register before starting, even on an immediate dispatcher. The deferred
                // itself identifies this generation of the page across clear/reload.
                detectionJob = speechBubbleDetectionJobs[key] ?: scope.async(dispatcher, start = CoroutineStart.LAZY) {
                    val detected = detect()
                    ensureActive()
                    val normalized = normalizeSpeechBubbles(detected, bitmap.width, bitmap.height)
                    synchronized(registration) {
                        if (speechBubbleDetectionJobs[key] === coroutineContext.job) {
                            speechBubbleCache[key] = normalized
                        }
                    }
                    normalized
                }.also { job ->
                    suppliedImage = true
                    speechBubbleDetectionJobs[key] = job
                }
            }
        }

        val cached = try {
            detectionJob.await()
        } finally {
            // The detector runs in the cache scope. Its caller may recycle the input
            // as soon as get exits, even after cancellation. Only the request that
            // supplied the bitmap needs to wait for its last reader.
            if (suppliedImage) {
                if (!detectionJob.isCompleted) withContext(NonCancellable) { detectionJob.join() }
                synchronized(registration) {
                    if (speechBubbleDetectionJobs[key] === detectionJob) speechBubbleDetectionJobs.remove(key)
                }
            }
        }

        return scaleCachedSpeechBubbles(cached, bitmap.width, bitmap.height)
    }

    fun clear() {
        val retired = synchronized(registration) {
            speechBubbleCache.clear()
            speechBubbleDetectionJobs.values.toList().also { speechBubbleDetectionJobs.clear() }
        }
        retired.forEach { it.cancel() }
    }
}
