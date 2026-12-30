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

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import java.util.IdentityHashMap

internal class HtmlCfiPaths {
    private val children = IdentityHashMap<Node, List<Node>>()

    /**
     * Computes a structural CFI-style path from this element up to (excluding) the body element.
     *
     * Android benchmark parity (app/src/main/assets/epub_reader.js
     * getCfiPathForElement): siblings are ELEMENT nodes only, text nodes are
     * folded into the trailing `:charOffset`. Including non-blank TextNodes
     * here shifted every `/4/...` step vs the legacy WebView and broke
     * cross-mode CFI resolution, so this stays element-only.
     *
     * The per-parent element-children lookup is cached: every element in a
     * chapter walks the same ancestor chain, and re-filtering each ancestor's
     * children made parsing quadratic on large documents (ANR traces).
     */
    fun path(element: Element): String {
        val steps = mutableListOf<Int>()
        var current: Node = element
        while (current !is Element || current.tagName() != "body") {
            val parent = current.parent() ?: break
            val siblings = children.getOrPut(parent) { parent.childNodes().filterIsInstance<Element>() }
            val index = siblings.indexOf(current)
            if (index >= 0) steps.add((index + 1) * 2)
            current = parent
        }
        steps.add(4)
        return steps.asReversed().joinToString("/", prefix = "/")
    }
}
