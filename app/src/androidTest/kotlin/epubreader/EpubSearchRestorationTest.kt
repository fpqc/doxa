package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EpubSearchRestorationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun activeSearchRequeriesOnRestoreAndKeepsExactReturnAnchor() {
        val restore = StateRestorationTester(compose)
        val queries = mutableListOf<String>()
        val search: suspend (String) -> List<SearchResult> = { query ->
            queries += query
            // The selected occurrence is still present, but now at a different list index.
            val occurrences = if (queries.size == 1) listOf(0, 1) else listOf(1)
            occurrences.map { SearchResult(1, "Section", AnnotatedString(query), query, it, 0) }
        }
        lateinit var session: EpubSearchSession
        restore.setContent {
            session = rememberBookSearch("book", rememberCoroutineScope(), search)
        }
        val origin = Locator(4, 8, 27)
        val marker = EpubOverviewReturn(OverviewPagePosition(4, 2))
        val first = compose.runOnIdle {
            session.open(origin.toEpubJumpLocator(30), marker)
            session.draft = "word"
            session.submit()
            session
        }
        compose.runOnIdle {
            requireNotNull(session.select(1))
            session.draft = "unsubmitted"
        }

        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertNotSame(first, session)
            assertEquals(listOf("word"), queries)
            // The host waits until pagination is ready before consuming restored state.
            assertTrue(session.restoreSearch("book"))
            assertFalse(session.restoreSearch("book"))
        }
        var saved: Pair<OverviewPagePosition, Locator?>? = null
        compose.runOnIdle {
            assertEquals(listOf("word", "word"), queries)
            assertEquals("unsubmitted", session.draft)
            val index = requireNotNull(session.pendingPreview)
            assertEquals(0, index)
            requireNotNull(session.select(index))
            session.keep(
                index = index,
                useSlider = true,
                position = { OverviewPagePosition(1, 1) },
                current = { error("Unexpected history lookup") },
                saveSlider = { preview, anchor -> saved = preview.position to anchor },
                record = { _, _ -> error("Unexpected history entry") },
                finish = { session.close() },
            )
        }
        compose.runOnIdle { assertEquals(marker.position to origin, saved) }
    }
}
