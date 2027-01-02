package io.github.fpqc.doxa.paginatedreader.data

import io.github.fpqc.doxa.paginatedreader.MathMLRenderer
import io.github.fpqc.doxa.paginatedreader.RenderResult
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** The foreground renderer is already initialized. A worker starts its renderer only for math. */
internal suspend fun renderChapterMath(
    document: Document, index: Int, renderer: MathMLRenderer, startup: WorkerMathStartup? = null,
): Map<String, String> {
    val math = document.select("math")
    // Legacy Markdown books can still have spans instead of imported SVG.
    val legacy = if (startup == null) emptyList() else
        document.select("span.math-inline, span.math-display").filter { it.text().isNotBlank() }
            .sortedBy { it.hasClass("math-display") }
    startup?.prepare(math.isNotEmpty(), legacy.isNotEmpty())
    if (math.isEmpty() && legacy.isEmpty()) return emptyMap()
    val images = mutableMapOf<String, String>()

    fun replace(element: Element, ordinal: Int, result: RenderResult) {
        val id = "math-ch$index-eq$ordinal"
        val placeholder = Element("math-placeholder").attr("id", id)
        when (result) {
            is RenderResult.Success -> images[id] = result.svg
            is RenderResult.Failure -> placeholder.attr("alttext", result.altText)
        }
        element.replaceWith(placeholder)
    }
    math.forEachIndexed { ordinal, element ->
        val alt = element.attr("alttext").ifBlank { "Equation" }
        replace(element, ordinal, renderer.render(element.outerHtml(), alt))
    }
    legacy.forEachIndexed { ordinal, element ->
        val tex = element.text()
        replace(element, math.size + ordinal, renderer.renderTeX(tex, element.hasClass("math-display"), tex))
    }
    return images
}
