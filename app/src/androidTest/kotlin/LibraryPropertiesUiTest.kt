package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.shared.ReaderWordReplacementRule
import io.github.fpqc.doxa.shared.ReaderTtsReplacementRule
import io.github.fpqc.doxa.epubreader.*
import org.junit.After

class LibraryPropertiesUiTest {
    @get:Rule val compose = createComposeRule()
    private val ctx = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences("library_transfer_fixture_$name", mode)
    }
    private val book = RecentFileItem("source", null, FileType.EPUB, "First", 1)
    private val target = book.copy(bookId = "dest", displayName = "Other", author = "Jules Verne")
    private val third = book.copy(bookId = "third", displayName = "Third")
    private val word = ReaderWordReplacementRule("w", "fox", "wolf", enabled = false, matchCase = true)
    private val speech = ReaderTtsReplacementRule("s", "read", "red", wholeWord = false)
    private fun seed(): PropertySource {
        clean()
        saveBookReplacementPreferences(ctx, loadBookReplacementPreferences(ctx).copy(
            globalRules = listOf(word.copy(id = "global")), fileRules = mapOf("source" to listOf(word)),
        ))
        saveTtsReplacementPreferences(ctx, loadTtsReplacementPreferences(ctx).withBookRules("source", listOf(speech)))
        return PropertySource(ctx, book)
    }

    @After fun clean() {
        for (name in listOf("reader_prefs", SETTINGS_PREFS_NAME)) ctx.getSharedPreferences(name, 0).edit().clear().commit()
    }

    @Test fun combinedTransferIsIdempotentAndUndoRestoresStylesAndBothLists() {
        val source = seed()
        val destinations = listOf(book, target, third)
        val both = source.groups(PropertyChoice.Both)
        val plan = source.review(destinations, both, true, false)
        assertEquals(2, plan.count)
        val undo = requireNotNull(plan.applyOnce())
        assertNull(plan.applyOnce())
        assertEquals(0, source.review(destinations, both, false, false).count)
        assertEquals(2, source.review(destinations, both, true, false).customized)
        val key = StyleField.Size.prefix + target.bookId
        assertTrue(ctx.getSharedPreferences(SETTINGS_PREFS_NAME, 0).contains(key))
        assertEquals(source.rules, PropertySource(ctx, target).rules)
        assertEquals(source.rules, PropertySource(ctx, third).rules)
        assertEquals(1, loadBookReplacementPreferences(ctx).globalRules.size)
        assertTrue(undo.restore())
        assertFalse(ctx.getSharedPreferences(SETTINGS_PREFS_NAME, 0).contains(key))
        assertTrue(PropertySource(ctx, target).rules.empty)
        assertTrue(PropertySource(ctx, third).rules.empty)
    }

    @Test fun ttsAloneStylesAloneAndEmptyListsPreserveUnrelatedGroups() {
        val source = seed()
        val speechOnly = source.groups(PropertyChoice.Replacements).copy(words = false)
        val receipt = requireNotNull(source.review(listOf(target), speechOnly, false, false).applyOnce())
        assertEquals(BookRules(emptyList(), listOf(speech)), PropertySource(ctx, target).rules)
        val styles = requireNotNull(source.review(listOf(target), source.groups(PropertyChoice.Styles), false, false).applyOnce())
        assertEquals(BookRules(emptyList(), listOf(speech)), PropertySource(ctx, target).rules)
        assertFalse(PropertySource(ctx, third).groups(PropertyChoice.Replacements).supports(target))
        assertTrue(styles.restore())
        assertTrue(receipt.restore())
    }

    @Test fun chooserRetainsFilterAndScopeOnBackAndCancelsWithoutWriting() {
        val source = seed()
        val library = listOf(book, target, third)
        val shelf = Shelf("id", "Favorites", ShelfType.MANUAL, library)
        var closed = false
        compose.setContent { MaterialTheme { CopyLibraryProperties(source, library, listOf(shelf)) { closed = true } } }
        compose.onNodeWithText("Both").assertIsSelected()
        compose.onNodeWithText("Eligible books: 2").assertExists()
        compose.onNodeWithText("Replacements").performClick()
        compose.onNodeWithText("Book").performClick()
        compose.onNode(hasSetTextAction()).performTextInput(" VERNE ")
        compose.onNodeWithText("Results: 1").assertExists()
        compose.onNodeWithText("Other").performClick()
        compose.onNodeWithText("Review properties").assertExists()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Replacements").assertIsSelected()
        compose.onNodeWithText("Results: 1").assertExists()
        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.runOnIdle { assertTrue(closed) }
        assertTrue(PropertySource(ctx, target).rules.empty)
    }

    @Test fun shelfConflictsSkipEditedBooksAndUndoKeepsLaterChanges() {
        val source = seed()
        val conflict = word.copy(to = "dog")
        saveBookReplacementPreferences(ctx, loadBookReplacementPreferences(ctx).withFileRules("dest", listOf(conflict)))
        val groups = source.groups(PropertyChoice.Replacements)
        val targets = listOf(book, target, third)
        val skip = source.review(targets, groups, true, false)
        assertEquals(1, skip.customized)
        assertEquals(1, skip.conflicts)
        assertEquals(1, skip.count)
        val plan = source.review(targets, groups, false, false)
        assertEquals(2, plan.count)
        val undo = requireNotNull(plan.applyOnce())
        assertEquals(BookRules(listOf(conflict), listOf(speech)), PropertySource(ctx, target).rules)
        saveBookReplacementPreferences(ctx, loadBookReplacementPreferences(ctx).withFileRules("third", listOf(conflict)))
        assertFalse(undo.restore())
        assertEquals(BookRules(listOf(conflict), emptyList()), PropertySource(ctx, target).rules)
        assertEquals(listOf(conflict), PropertySource(ctx, third).rules.words)
    }

    @Test fun multipleBooksHideCopyImmediately() {
        var items by mutableStateOf(listOf(book))
        compose.setContent {
            MaterialTheme {
                LibrarySelectionSheet(items, emptyList(), emptyMap(), { _, _ -> }, {}, {}, {}, {}, {},
                    null, null, null, null, false, {}, onCopy = {})
            }
        }
        compose.onNodeWithTag("LibraryShortcuts").performScrollToNode(hasText("Copy properties to…"))
        compose.onNodeWithText("Copy properties to…").assertExists()
        compose.runOnIdle { items = listOf(book, target) }
        compose.onNodeWithText("Copy properties to…").assertDoesNotExist()
        compose.runOnIdle { items = listOf(book) }
        compose.onNodeWithTag("LibraryShortcuts").performScrollToNode(hasText("Copy properties to…"))
        compose.onNodeWithText("Copy properties to…").assertExists()
    }
}
