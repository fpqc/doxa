package io.github.fpqc.doxa

import android.content.Context
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epubreader.*
import io.github.fpqc.doxa.shared.ReaderWordReplacementRule as Word
import io.github.fpqc.doxa.shared.ReaderTtsReplacementRule as Speech
import java.util.UUID

internal enum class PropertyChoice { Both, Styles, Replacements }

internal data class BookRules(val words: List<Word>, val speech: List<Speech>) {
    val empty get() = words.isEmpty() && speech.isEmpty()
}

internal data class RuleMerge<T>(val rules: List<T>, val conflicts: Int)

private data class Match(val from: String, val regex: Boolean, val case: Boolean, val whole: Boolean)

private fun Word.match() = Match(if (matchCase || isRegex) from else from.lowercase(), isRegex, matchCase, wholeWord)

// IDs are local editor identities. Compare the matching behavior, output and enabled state.
internal fun mergeRules(existing: List<Word>, incoming: List<Word>, replace: Boolean): RuleMerge<Word> {
    val result = existing.toMutableList()
    val ids = existing.mapTo(mutableSetOf()) { it.id }
    var conflicts = 0
    for (rule in incoming) {
        if (result.any { it.copy(id = rule.id) == rule }) continue
        val index = result.indexOfFirst { it.match() == rule.match() }
        if (index >= 0) {
            conflicts++
            if (replace) result[index] = rule.copy(id = result[index].id)
        } else {
            val id = if (ids.add(rule.id)) rule.id else UUID.randomUUID().toString()
            result += rule.copy(id = id)
        }
    }
    return RuleMerge(result, conflicts)
}

private fun Speech.word() = Word(id, from, to, enabled, isRegex, matchCase, wholeWord)
private fun Word.speech() = Speech(id, from, to, enabled, isRegex, matchCase, wholeWord)

internal data class TransferGroups(
    val tabs: Set<FormatTab>,
    val words: Boolean,
    val speech: Boolean,
) {
    fun supports(book: RecentFileItem) = book.bookId.isNotBlank() && !book.isDeleted &&
        ((book.canUseStyles() && (tabs.isNotEmpty() || words)) ||
            (speech && (book.canUseStyles() || book.type == FileType.PDF)))
}

internal fun List<RecentFileItem>.targetsFor(sourceId: String, groups: TransferGroups) =
    filter { it.bookId != sourceId && groups.supports(it) }.distinctBy { it.bookId }

internal fun RecentFileItem.matchesPropertySearch(query: String) =
    listOfNotNull(cardTitle(), title, author).any { it.contains(query.trim(), ignoreCase = true) }

private class RuleStore(private val context: Context) {
    val text = loadBookReplacementPreferences(context)
    val tts = loadTtsReplacementPreferences(context)
    operator fun get(id: String) = BookRules(text.rulesForFile(id), tts.rulesForBook(id))

    fun write(updates: Map<String, BookRules>) {
        if (updates.isEmpty()) return
        val words = text.fileRules.toMutableMap()
        val speech = tts.bookRules.toMutableMap()
        for ((id, rules) in updates) {
            if (rules.words.isEmpty()) words.remove(id) else words[id] = rules.words
            if (rules.speech.isEmpty()) speech.remove(id) else speech[id] = rules.speech
        }
        if (words != text.fileRules) saveBookReplacementPreferences(context, text.copy(fileRules = words))
        if (speech != tts.bookRules) saveTtsReplacementPreferences(context, tts.copy(bookRules = speech))
    }
}

internal class PropertySource(private val context: Context, val book: RecentFileItem) {
    private val store = BookStyles(context)
    private val id = book.bookId
    val style = store.base(id)
    val rules = RuleStore(context)[id]
    val masked = store.overrides().keys
    fun groups(choice: PropertyChoice) = TransferGroups(
        if (choice != PropertyChoice.Replacements && book.canUseStyles()) FormatTab.entries.toSet() else emptySet(),
        choice != PropertyChoice.Styles && book.canUseStyles() && rules.words.isNotEmpty(),
        choice != PropertyChoice.Styles && (book.canUseStyles() || book.type == FileType.PDF) && rules.speech.isNotEmpty(),
    )
    val eligible get() = groups(PropertyChoice.Both).supports(book)

    fun review(targets: List<RecentFileItem>, groups: TransferGroups, skip: Boolean, replace: Boolean): PropertyPlan {
        val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE).all
        val fields = StyleField.entries.filter { it.tab in groups.tabs }
        val current = RuleStore(context)
        val before = mutableMapOf<String, BookRules>()
        val after = mutableMapOf<String, BookRules>()
        val styleTargets = mutableListOf<RecentFileItem>()
        var customized = 0
        var conflicts = 0
        for (target in targets.targetsFor(id, groups)) {
            val key = target.bookId
            val old = current[key]
            val useWords = groups.words && target.canUseStyles()
            val text = mergeRules(old.words, if (useWords) rules.words else emptyList(), replace)
            val audio = mergeRules(old.speech.map { it.word() },
                if (groups.speech) rules.speech.map { it.word() } else emptyList(), replace)
            conflicts += text.conflicts + audio.conflicts
            val local = (target.canUseStyles() && fields.any { it.prefix + key in prefs }) ||
                (useWords && old.words.isNotEmpty()) || (groups.speech && old.speech.isNotEmpty())
            if (local) {
                customized++
                if (skip) continue
            }
            if (groups.tabs.isNotEmpty() && target.canUseStyles()) styleTargets += target
            val next = BookRules(text.rules, audio.rules.map { it.speech() })
            if (next != old) {
                before[key] = old
                after[key] = next
            }
        }
        val styles = store.preview(id, style, styleTargets, groups.tabs)
        return PropertyPlan(customized, conflicts, (styles.changedIds + after.keys).size) {
            val latest = RuleStore(context)
            if (before.any { (key, value) -> latest[key] != value } ||
                latest[id] != rules || store.base(id) != style) return@PropertyPlan null
            val undo = if (styles.changedIds.isEmpty()) null else
                styles.applyToBooks(false) ?: return@PropertyPlan null
            latest.write(after)
            PropertyUndo {
                val live = RuleStore(context)
                val safe = before.filterKeys { live[it] == after[it] }
                live.write(safe)
                val restored = undo?.restore() ?: 0
                restored == styles.changedIds.size && safe.size == after.size
            }
        }
    }
}

internal class PropertyPlan(
    val customized: Int, val conflicts: Int, val count: Int, private val commit: () -> PropertyUndo?,
) {
    private var used = false
    fun applyOnce(): PropertyUndo? {
        if (used || count == 0) return null
        used = true
        return commit()
    }
}

internal class PropertyUndo(val restore: () -> Boolean)
