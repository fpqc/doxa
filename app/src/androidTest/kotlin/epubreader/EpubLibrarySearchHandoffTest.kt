package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.claimSearchLink
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class EpubLibrarySearchHandoffTest {
    @get:Rule val compose = createComposeRule()

    @Test fun equalHitOnReopenReplacesPendingReturnButQueryOutlivesClaimingEffect() {
        val origin = Locator(1, 2, 3).toEpubJumpLocator(4)
        val hit = SharedGlobalSearchHit("book", 0, ReaderLocator(chapterIndex = 5),
            "word", score = 1.0, chapterIndex = 5)
        val link = SharedLibrarySearchDeepLink("book", "word", hit, origin)
        val reader = MutableStateFlow(ReaderScreenState(readerOpenId = 1, librarySearchDeepLink = link))
        val resolving = CompletableDeferred<Unit>()
        val firstLookup = CompletableDeferred<Unit>()
        val finishQuery = CompletableDeferred<Unit>()
        val returns = mutableListOf<EpubLibraryReturn?>()
        val queries = mutableListOf<String>()
        val query: suspend (String) -> List<SearchResult> = {
            queries += it
            finishQuery.await()
            listOf(SearchResult(5, "Chapter", AnnotatedString(it), it, 0, 0))
        }
        lateinit var session: EpubSearchSession
        var disposedAfterClaim = false
        compose.setContent {
            val state by reader.collectAsState()
            val search = rememberBookSearch("book", rememberCoroutineScope(), query)
            session = search
            val id = state.readerOpenId
            val pending = state.librarySearchDeepLink
            LaunchedEffect(search, id, pending) {
                if (pending == null) {
                    disposedAfterClaim = true
                    return@LaunchedEffect
                }
                pending.enterEpubSearch(id, null, null, restore = { point ->
                    if (id == 1L) {
                        resolving.complete(Unit)
                        firstLookup.await()
                    }
                    point
                }, consume = reader::claimSearchLink) { back ->
                    returns += back
                    search.openLibrarySearch(pending, hit.locator, null)
                }
            }
        }
        compose.runOnIdle {
            assertTrue(resolving.isCompleted)
            reader.value = reader.value.copy(readerOpenId = 2, librarySearchDeepLink = link.copy())
        }
        compose.runOnIdle {
            assertTrue(disposedAfterClaim)
            assertNull(reader.value.librarySearchDeepLink)
            assertEquals(listOf("word"), queries)
            firstLookup.complete(Unit)
            finishQuery.complete(Unit)
        }
        compose.runOnIdle {
            assertEquals(listOf(EpubLibraryReturn(5, origin)), returns)
            assertEquals(0, session.pendingPreview)
            assertFalse(session.state.isSearchInProgress)
        }
    }
}
