package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.Constraints

/** One cascade per paginator. A warm page or semantic cache hit never needs to compile it. */
internal class PaginationStylesheets(
    userAgent: String,
    publication: Map<String, String>,
    fontSizeSp: Float,
    density: Float,
    bounds: Constraints,
    source: Boolean,
    darkTheme: Boolean,
) {
    val dark = source && darkTheme

    // A jump or a concurrent source binding can request a different chapter during startup.
    private val compiled by lazy {
        val media = if (source) SourceMedia() else null
        var rules = OptimizedCssRules()
        fun append(path: String?, text: String) {
            val sheet = CssParser.parse(
                cssContent = text, cssPath = path, baseFontSizeSp = fontSizeSp,
                density = density, constraints = bounds, isDarkTheme = dark,
                adaptThemeColors = false, media = media,
            )
            rules = rules.merge(sheet.rules)
        }
        append(null, userAgent)
        for ((path, text) in publication) append(path, text)
        rules to media?.ordered?.toList()
    }

    val rules: OptimizedCssRules get() = compiled.first

    // Inline <style> blocks add conditions. A chapter must never modify its sibling's program.
    fun chapterMedia(): SourceMedia? = compiled.second?.let { SourceMedia(it) }
}
