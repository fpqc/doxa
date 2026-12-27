package io.github.fpqc.doxa

import android.content.Context
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferencesJson
import io.github.fpqc.doxa.shared.ReaderWordReplacementEngine
import org.jsoup.nodes.Document
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

private const val READER_PREFS_NAME = "reader_prefs"
internal const val BOOK_REPLACEMENTS_KEY = "book_word_replacements_json"

// SharedPreferences can take its own monitor on the disk writer thread. Holding it
// across commit() can deadlock when an earlier apply() is still pending.
internal val replacementPreferencesLock = Any()

fun loadBookReplacementPreferences(context: Context): ReaderBookReplacementPreferences {
    val prefs = context.getSharedPreferences(READER_PREFS_NAME, Context.MODE_PRIVATE)
    return ReaderBookReplacementPreferencesJson.decodeOrEmpty(prefs.getString(BOOK_REPLACEMENTS_KEY, null))
}

fun saveBookReplacementPreferences(
    context: Context,
    preferences: ReaderBookReplacementPreferences,
) {
    val prefs = context.getSharedPreferences(READER_PREFS_NAME, Context.MODE_PRIVATE)
    synchronized(replacementPreferencesLock) {
        prefs.edit {
            putString(BOOK_REPLACEMENTS_KEY, ReaderBookReplacementPreferencesJson.encode(preferences))
        }
    }
}

internal fun applyBookReplacementsToHtmlDocument(
    document: Document,
    preferences: ReaderBookReplacementPreferences,
    fileId: String?,
): Boolean {
    val rules = preferences.activeRulesForFile(fileId)
    if (rules.isEmpty()) return false

    // Compile once per document: per-node compilation stalls the caller on
    // ICU regex setup for large chapters (same class as the TTS chunk path).
    val compiled = ReaderWordReplacementEngine.compileRules(rules)
    var changed = false

    fun rewriteTextNodes(node: Node) {
        if (node is TextNode && !node.hasReplacementBlockedAncestor()) {
            val original = node.wholeText
            val replaced = ReaderWordReplacementEngine.applyCompiled(original, compiled).text
            if (replaced != original) {
                node.text(replaced)
                changed = true
            }
            return
        }

        node.childNodes().forEach(::rewriteTextNodes)
    }

    document.body()?.let(::rewriteTextNodes)
    return changed
}

private fun TextNode.hasReplacementBlockedAncestor(): Boolean {
    var current: Node? = parent()
    while (current != null) {
        when (current.nodeName().lowercase()) {
            "script",
            "style",
            "noscript" -> return true
        }
        current = current.parent()
    }
    return false
}
