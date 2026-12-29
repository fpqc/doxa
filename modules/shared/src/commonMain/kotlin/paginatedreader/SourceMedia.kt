package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.isSpecified

/** One collector per source parse. The nesting stack includes inactive groups so
 * outcome slots do not shift when an outer condition switches off. */
class SourceMedia(val print: Boolean = false) {
    constructor(program: List<Condition>) : this() {
        program.forEachIndexed { i, condition ->
            require(condition.parent == null || condition.parent in 0 until i)
            conditions.add(condition)
        }
    }

    private var recorded: List<Boolean>? = null
    private val stack = mutableListOf<Int>()
    private val conditions = mutableListOf<Condition>()
    data class Condition(val query: String, val parent: Int?, val active: Boolean)
    val ordered: List<Condition> get() = conditions
    val outcomes: List<Boolean> get() = conditions.map { it.active }

    internal val constantForScreen get() = conditions.none { feature.containsMatchIn(it.query) }

    fun evaluate(bounds: Constraints, dark: Boolean): List<Boolean> {
        if (conditions.isEmpty()) return emptyList()
        val result = ArrayList<Boolean>(conditions.size)
        for ((query, parent) in conditions) {
            result.add((parent == null || result[parent]) && applies(query, bounds, dark))
        }
        return result
    }

    internal fun enter(header: String, bounds: Constraints, dark: Boolean): Boolean {
        val parent = stack.lastOrNull()
        val query = header.drop(6).trim().lowercase()
        val active = recorded?.get(conditions.size)
            ?: ((parent == null || conditions[parent].active) && applies(query, bounds, dark))
        stack.add(conditions.size)
        conditions.add(Condition(query, parent, active))
        return active
    }

    internal fun leave() { stack.removeAt(stack.lastIndex) }

    internal fun applies(query: String, bounds: Constraints, dark: Boolean): Boolean =
        CssParser.splitCssList(query, ',').any { matches(it.trim(), bounds, dark) }

    private fun matches(value: String, bounds: Constraints, dark: Boolean): Boolean {
        val negate = value.startsWith("not ")
        val clause = value.removePrefix("not ").removePrefix("only ").trim()
        val medium = clause.substringBefore(' ').substringBefore('(')
        // Preserve the reader's existing handling of vendor-specific media types.
        val accepts = when (medium) {
            "print" -> print
            "screen" -> !print
            else -> true
        }
        val matches = accepts && feature.findAll(clause).all { match ->
            val name = match.groupValues[1]
            val target = match.groupValues[2].trim()
            when (name) {
                "orientation" -> target == if (bounds.maxWidth > bounds.maxHeight) "landscape" else "portrait"
                "prefers-color-scheme" -> target == if (dark) "dark" else "light"
                else -> {
                    val actual = if (name.endsWith("height")) bounds.maxHeight else bounds.maxWidth
                    val threshold = CssParser.parseCssDimension(target, 16f, 1f, actual)
                    when {
                        !threshold.isSpecified -> true
                        name.startsWith("min-") -> actual >= threshold.value
                        name.startsWith("max-") -> actual <= threshold.value
                        else -> actual.toFloat() == threshold.value
                    }
                }
            }
        }
        return if (medium !in listOf("screen", "print", "all", "")) matches else matches != negate
    }

    internal companion object {
        fun replay(outcomes: List<Boolean>) = SourceMedia().apply { recorded = outcomes }
        val feature = Regex("""\(\s*((?:(?:min|max)-)?(?:width|height)|orientation|prefers-color-scheme)\s*:\s*([^)]+)\)""")
    }
}
