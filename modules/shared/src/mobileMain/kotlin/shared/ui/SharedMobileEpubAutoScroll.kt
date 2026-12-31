package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.readerAutoScrollPixelsPerSecond
import kotlinx.serialization.json.JsonPrimitive

internal fun sharedMobileEpubAutoScrollStartScript(speed: Float): String {
    val pixelsPerSecond = readerAutoScrollPixelsPerSecond(speed)
    // Android parity (epub_reader.js autoScroll loop): Android runs the pixel
    // accumulator off requestAnimationFrame, so the scroll moves in lockstep
    // with the display refresh. iOS used a 50ms setInterval, which can only
    // tick ~20 times a second and lands off-frame — that is what made the
    // EPUB auto-scroll visibly jitter. Drive the same accumulator from
    // requestAnimationFrame and scale it by the real frame delta, so the
    // speed stays $pixelsPerSecond px/s (readerAutoScrollPixelsPerSecond) on
    // 60Hz and 120Hz displays alike.
    return """
    (function () {
      if (window.readerIosAutoScrollFrame) window.cancelAnimationFrame(window.readerIosAutoScrollFrame);
      window.readerIosAutoScrollFrame = null;
      window.readerIosAutoScrollAccumulator = 0;
      window.readerIosAutoScrollLastFrame = 0;
      window.readerIosAutoScrollStep = function (timestamp) {
        if (!window.readerIosAutoScrollFrame) return;
        var previous = window.readerIosAutoScrollLastFrame || timestamp;
        var deltaSeconds = (timestamp - previous) / 1000;
        window.readerIosAutoScrollLastFrame = timestamp;
        window.readerIosAutoScrollFrame = window.requestAnimationFrame(window.readerIosAutoScrollStep);
        if (deltaSeconds <= 0 || deltaSeconds > 0.1) return;
        window.readerIosAutoScrollAccumulator += $pixelsPerSecond * deltaSeconds;
        var pixels = Math.floor(window.readerIosAutoScrollAccumulator);
        if (pixels >= 1) {
          window.readerIosAutoScrollAccumulator -= pixels;
          window.scrollBy(0, pixels);
        }
        var root = document.documentElement;
        if (window.scrollY + window.innerHeight >= root.scrollHeight - 2) {
          window.cancelAnimationFrame(window.readerIosAutoScrollFrame);
          window.readerIosAutoScrollFrame = null;
          if (window.kmpJsBridge && window.kmpJsBridge.callNative) {
            window.kmpJsBridge.callNative('readerAutoScrollChapterEnd', '{}');
          }
        }
      };
      window.readerIosAutoScrollFrame = window.requestAnimationFrame(window.readerIosAutoScrollStep);
    })();
""".trimIndent()
}

internal val SharedMobileEpubAutoScrollStopScript = """
    (function () {
      if (window.readerIosAutoScrollFrame) window.cancelAnimationFrame(window.readerIosAutoScrollFrame);
      window.readerIosAutoScrollFrame = null;
    })();
""".trimIndent()

/**
 * Stops the frame loop and jumps to the top of the current WebView document (one EPUB chapter).
 *
 * The jump is re-applied on the next frame and again after the document settles: iOS WebView can
 * clamp the first scroll against a stale scroll height while the chapter is still laying out.
 */
internal fun sharedMobileEpubScrollToTopScript(): String = """
    (function () {
      if (window.readerIosAutoScrollFrame) window.cancelAnimationFrame(window.readerIosAutoScrollFrame);
      window.readerIosAutoScrollFrame = null;
      window.scrollTo(0, 0);
      window.requestAnimationFrame(function () { window.scrollTo(0, 0); });
      window.setTimeout(function () { window.scrollTo(0, 0); }, 120);
    })();
""".trimIndent()

/**
 * Composes the navigation payload for one WebView evaluation.
 *
 * A direct command (scroll-to-top, musician jump) owns the channel: the locator restore must not
 * run after it, because that restore retries for up to several seconds and a late retry would undo
 * the jump. Auto-scroll start/stop commands are different — they must still travel with the
 * restore, otherwise the stop written on first composition would suppress reopening at the saved
 * position.
 */
internal fun sharedMobileEpubCompositeNavigationScript(
    directCommandScript: String?,
    autoScrollCommandScript: String?,
    restoreScript: String?,
): String {
    if (directCommandScript != null) return directCommandScript
    return listOfNotNull(autoScrollCommandScript, restoreScript).joinToString(separator = "\n")
}

internal fun sharedMobileEpubScrollToEndScript(chunkIndex: Int, chunkHtml: String?): String {
    val chunkInjection = when {
        chunkIndex < 0 || chunkHtml == null -> ""
        chunkHtml.length <= io.github.fpqc.doxa.shared.reader.ReaderHtmlDocumentBuilder.MaxInlineVirtualChunkChars ->
            "if (window.readerVirtualization) window.readerVirtualization.provideChunk($chunkIndex, ${JsonPrimitive(chunkHtml)});"
        else ->
            "if (window.readerVirtualization&&window.readerVirtualization.requestChunk) window.readerVirtualization.requestChunk($chunkIndex);"
    }
    return """
        (function () {
          $chunkInjection
          function scrollEnd() {
            var root = document.scrollingElement || document.documentElement;
            window.scrollTo(0, Math.max(0, root.scrollHeight - window.innerHeight));
          }
          scrollEnd();
          // Large tail chunks arrive via the bridge; re-scroll once loaded.
          window.setTimeout(scrollEnd, 500);
        })();
    """.trimIndent()
}
