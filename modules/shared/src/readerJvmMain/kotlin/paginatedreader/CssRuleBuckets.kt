/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.paginatedreader

import java.util.PriorityQueue

internal data class SortedCssRuleBuckets(
    val byTag: Map<String, List<CssRule>>,
    val byClass: Map<String, List<CssRule>>,
    val byId: Map<String, List<CssRule>>,
    val otherComplex: List<CssRule>
)

private val cssRuleCascadeComparator =
    compareBy<CssRule> { it.selector.specificity }.thenBy { it.sourceOrder }

private data class CssRuleMergeCursor(
    val listIndex: Int,
    val ruleIndex: Int,
    val rule: CssRule
)

internal fun mergeCssRuleBuckets(lists: List<List<CssRule>>): List<CssRule> {
    if (lists.isEmpty()) return emptyList()
    if (lists.size == 1) return lists.single()

    val queue = PriorityQueue<CssRuleMergeCursor> { left, right ->
        cssRuleCascadeComparator.compare(left.rule, right.rule)
            .takeIf { it != 0 }
            ?: left.listIndex.compareTo(right.listIndex)
    }
    lists.forEachIndexed { listIndex, rules ->
        rules.firstOrNull()?.let { queue += CssRuleMergeCursor(listIndex, 0, it) }
    }
    val merged = ArrayList<CssRule>(lists.sumOf { it.size })
    val seen = HashSet<CssRule>()
    while (queue.isNotEmpty()) {
        val cursor = queue.remove()
        if (seen.add(cursor.rule)) merged += cursor.rule
        val nextIndex = cursor.ruleIndex + 1
        lists[cursor.listIndex].getOrNull(nextIndex)?.let { nextRule ->
            queue += CssRuleMergeCursor(cursor.listIndex, nextIndex, nextRule)
        }
    }
    return merged
}

internal fun OptimizedCssRules.sortedForMatching(): SortedCssRuleBuckets {
    val hasBuckets = byTag.isNotEmpty() || byClass.isNotEmpty() || byId.isNotEmpty() || otherComplex.isNotEmpty()
    if (!hasBuckets) {
        return SortedCssRuleBuckets(
            byTag = emptyMap(),
            byClass = emptyMap(),
            byId = emptyMap(),
            otherComplex = toFlatList().sortedWith(cssRuleCascadeComparator)
        )
    }

    fun Map<String, List<CssRule>>.sortedValues(): Map<String, List<CssRule>> {
        return mapValues { (_, rules) -> rules.sortedWith(cssRuleCascadeComparator) }
    }

    /** Bucket keys are matched case-insensitively, as HTML tag and class names are. */
    fun Map<String, List<CssRule>>.sortedCaseInsensitiveValues(): Map<String, List<CssRule>> {
        return entries
            .groupBy({ it.key.lowercase() }, { it.value })
            .mapValues { (_, groupedRules) -> groupedRules.flatten().sortedWith(cssRuleCascadeComparator) }
    }

    return SortedCssRuleBuckets(
        byTag = byTag.sortedCaseInsensitiveValues(),
        byClass = byClass.sortedCaseInsensitiveValues(),
        byId = byId.sortedValues(),
        otherComplex = otherComplex.sortedWith(cssRuleCascadeComparator)
    )
}

internal fun String.hasUnsupportedPseudoElement(): Boolean {
    val lower = lowercase()
    return lower.contains(":first-line") ||
        lower.contains("::first-line") ||
        lower.contains(":marker") ||
        lower.contains("::marker") ||
        lower.contains(":selection") ||
        lower.contains("::selection")
}
