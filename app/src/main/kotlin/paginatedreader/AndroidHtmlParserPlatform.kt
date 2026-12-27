package io.github.fpqc.doxa.paginatedreader

import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import io.github.fpqc.doxa.epub.safeFileInRoot
import java.io.File
import java.net.URLDecoder
import java.nio.file.Paths

object AndroidHtmlResourceResolver : HtmlResourceResolver {
    override fun resolvePath(chapterAbsPath: String, extractionBasePath: String, src: String): String? {
        if (src.isBlank()) return null
        val decodedSrc = try {
            URLDecoder.decode(src, "UTF-8")
        } catch (_: Exception) {
            src
        }
        val parentPath = File(chapterAbsPath).parent ?: ""
        return try {
            // Publisher CSS can contain stale file: URLs or invalid path characters.
            val relativePath = Paths.get(parentPath, decodedSrc).normalize().toString()
            val extractionRoot = File(extractionBasePath)
            val fromRelativeFile = safeFileInRoot(extractionRoot, relativePath)
            val fromRootFile = safeFileInRoot(extractionRoot, decodedSrc)
            when {
                fromRelativeFile?.exists() == true -> fromRelativeFile.absolutePath
                fromRootFile?.exists() == true -> fromRootFile.absolutePath
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun readText(path: String): String? {
        return runCatching { File(path).readText() }.getOrNull()
    }

    override fun imageDimensions(path: String): Pair<Float?, Float?>? {
        return runCatching {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            if (options.outWidth > 0 && options.outHeight > 0) {
                options.outWidth.toFloat() to options.outHeight.toFloat()
            } else {
                null
            }
        }.getOrNull()
    }
}

object AndroidHtmlFontFamilyLoader : HtmlFontFamilyLoader {
    override fun headingDescent(family: String, size: Float, lineHeight: Float, density: Float): Float? {
        // Don't substitute a system font for an unmeasured embedded face.
        val face = when (family.lowercase()) {
            "sans-serif" -> Typeface.SANS_SERIF
            "serif" -> Typeface.SERIF
            "monospace" -> Typeface.MONOSPACE
            else -> return null
        }
        val metrics = Paint().apply {
            typeface = Typeface.create(face, Typeface.BOLD)
            textSize = size * density
        }.fontMetrics
        val halfLeading = (lineHeight * density - (metrics.descent - metrics.ascent)) / 2f
        return (metrics.descent + halfLeading).coerceAtLeast(0f) / density
    }

    override fun load(fontFaces: List<FontFaceInfo>, extractionBasePath: String): Map<String, FontFamily> {
        return loadFontFamilies(fontFaces, extractionBasePath)
    }
}

fun androidHtmlToSemanticBlocks(
    html: String,
    cssRules: OptimizedCssRules,
    textStyle: androidx.compose.ui.text.TextStyle,
    chapterAbsPath: String,
    extractionBasePath: String,
    density: androidx.compose.ui.unit.Density,
    fontFamilyMap: Map<String, FontFamily>,
    constraints: androidx.compose.ui.unit.Constraints,
    imageDimensionsCache: Map<String, Pair<Float, Float>> = emptyMap(),
    mathSvgCache: Map<String, String> = emptyMap(),
    adaptThemeColors: Boolean = false,
    legacyQuotes: Boolean = false,
    bookLanguage: String = "",
    media: SourceMedia? = null,
    dark: Boolean = false, work: HtmlWork? = null
): List<SemanticBlock> {
    return htmlToSemanticBlocks(
        html = html,
        cssRules = cssRules,
        textStyle = textStyle,
        chapterAbsPath = chapterAbsPath,
        extractionBasePath = extractionBasePath,
        density = density,
        fontFamilyMap = fontFamilyMap,
        constraints = constraints,
        imageDimensionsCache = imageDimensionsCache,
        mathSvgCache = mathSvgCache,
        resourceResolver = AndroidHtmlResourceResolver,
        fontFamilyLoader = AndroidHtmlFontFamilyLoader,
        adaptThemeColors = adaptThemeColors, legacyQuotes = legacyQuotes, bookLanguage = bookLanguage,
        media = media, dark = dark, work = work
    )
}
