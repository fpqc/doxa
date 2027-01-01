package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingReaderOpensTest {
    private val active = startReaderSession(ReaderScreenState(), "first", FileType.EPUB)
    private val reader = MutableStateFlow(active)
    private val pending = PendingReaderOpens(reader)

    @Test fun closingPreservesTheQuestionButAnotherOpenRetiresItEvenForTheSameBook() {
        val prompt = ExternalCopyPrompt(PendingExternalFileRemoval("first", "file:///first.epub"))
        val closed = active.copy(externalCopyPrompt = prompt).closeDocument()
        assertSame(prompt, closed.externalCopyPrompt)
        assertSame(null, startReaderSession(closed, "first", FileType.EPUB).externalCopyPrompt)
        reader.value = closed
        pending.beginImport(temporary = false)
        assertSame(null, reader.value.externalCopyPrompt)
    }

    @Test fun startupCannotDisplaceAnExplicitLookupDuringTheLibraryDelayOrBookRead() {
        val home = MutableStateFlow(ReaderScreenState())
        val opens = PendingReaderOpens(home)
        val restore = opens.startup
        assertTrue(restore.isCurrent())
        val notification = opens.begin()
        assertFalse(restore.isCurrent())
        assertFalse(opens.startup.isCurrent())
        assertTrue(notification.isCurrent())
    }

    @Test fun cancellingATextTabDoesNotResurrectStartupRestore() {
        val opens = PendingReaderOpens(MutableStateFlow(ReaderScreenState()))
        opens.begin(textTab = "second")
        opens.cancelTextTab("second")
        assertFalse(opens.startup.isCurrent())
    }

    @Test fun latestLibraryOrTabTapWinsEvenForTheSameBookAndSession() {
        val first = pending.begin(textTab = "second")
        val again = pending.begin(textTab = "second")
        assertFalse(first.isCurrent())
        assertTrue(again.isCurrent())
        val library = pending.begin()
        assertFalse(again.isCurrent())
        assertTrue(library.isCurrent())
        val last = pending.begin(textTab = "second")
        assertFalse(library.isCurrent())
        assertTrue(last.isCurrent())
        assertSame(active, reader.value)
    }

    @Test fun directOpenOrClosingTheReaderInvalidatesDelayedTabWork() {
        val request = pending.begin(textTab = "second")
        reader.value = startReaderSession(reader.value, "first", FileType.PDF)
        assertFalse(request.isCurrent())
        val next = pending.begin(textTab = "second")
        reader.value = closeReaderSession(reader.value)
        assertFalse(next.isCurrent())
    }

    @Test fun closingThePendingTabOrItsGroupCancelsOnlyThatSwitch() {
        val request = pending.begin(textTab = "second")
        pending.cancelTextTab("other")
        assertTrue(request.isCurrent())
        pending.cancelTextTab("second")
        assertFalse(request.isCurrent())
        val next = pending.begin(textTab = "third")
        pending.cancelTextTab()
        assertFalse(next.isCurrent())
        val library = pending.begin()
        pending.cancelTextTab()
        assertTrue(library.isCurrent())
    }

    @Test fun disablingTabsDuringTheWaitAllowsReadingWithoutRestoringGroups() {
        val request = pending.begin(textTab = "second")
        reader.value = setTabsEnabled(reader.value, false)
        assertTrue(request.isCurrent())
        val current = reader.value.tabState
        assertFalse(current.isEnabled)
        assertSame(current, current.forTabAction(emptyList()).open(io.github.fpqc.doxa.shared.ReaderTabKind.TEXT, "second"))
    }

    @Test fun lateDownloadCannotStealANewerLookupOrToggleASelection() {
        val download = pending.begin()
        assertTrue(download.canOpenDownload())
        val newer = pending.begin()
        assertFalse(download.canOpenDownload())
        val book = io.github.fpqc.doxa.data.RecentFileItem("id", null, FileType.PDF, "Title", 1L)
        reader.value = active.copy(contextualActionItems = setOf(book))
        assertFalse(newer.canOpenDownload())
        reader.value = active
        pending.close()
        assertFalse(newer.canOpenDownload())
    }

    @Test fun sameIdRetapReplacesQueuedDeliveryAndCancellationInvalidatesInFlightClaim() {
        val download = PendingDownloadOpen()
        val first = pending.begin()
        download.await("a", first)
        val inFlight = download.forBook("a")!!
        val latest = pending.begin()
        download.await("a", latest)
        assertFalse(download.consume(inFlight))
        assertSame(null, download.forBook("b"))
        assertTrue(download.consume(latest))
        assertFalse(download.consume(latest))

        download.await("b", pending.begin())
        val cancelled = download.forBook("b")!!
        download.clear("a")
        assertSame(cancelled, download.forBook("b"))
        download.clear("b")
        assertFalse(download.consume(cancelled))
        assertSame(null, download.forBook("b"))
    }

    @Test fun staleDownloadAdmissionCannotReplaceANewerBook() {
        val download = PendingDownloadOpen()
        val old = pending.begin()
        val latest = pending.begin()
        download.await("b", latest)
        download.await("a", old)
        assertSame(null, download.forBook("a"))
        assertSame(latest, download.forBook("b"))
        pending.close()
        assertFalse(download.consume(latest))
        assertSame(null, download.forBook("b"))
        download.await("c", pending.begin())
        download.clear()
        assertSame(null, download.forBook("c"))
    }

    @Test fun cancelledOrResetDownloadReleasesOnlyItsOwnRecoveryGate() {
        val slot = PendingDownloadOpen()
        for (activeId in listOf("a", null)) {
            val tap = pending.begin()
            slot.await("a", tap)
            slot.clear("other")
            assertTrue(pending.hasLiveLookup())
            slot.clear(activeId)
            assertFalse(pending.hasLiveLookup())
            assertFalse(slot.consume(tap))
            assertFalse(pending.startup.isCurrent())

            slot.await("a", pending.begin())
            val newer = pending.begin(textTab = "other")
            slot.clear(activeId)
            assertTrue(newer.isCurrent())
            assertTrue(pending.hasLiveLookup())
        }
    }

    @Test fun completionDuringSelectionDeclinesTheOpenAndReleasesTheRecoveryGate() {
        val slot = PendingDownloadOpen()
        val tap = pending.begin()
        slot.await("a", tap)
        val item = io.github.fpqc.doxa.data.RecentFileItem("a", null, FileType.PDF, "Title", 1L)
        reader.value = active.copy(contextualActionItems = setOf(item))
        assertFalse(slot.consume(tap))
        assertFalse(pending.hasLiveLookup())
        assertSame(null, slot.forBook("a"))
    }

    @Test fun searchClaimRejectsReplacedHitsAndReopenedSessions() {
        val hit = SharedGlobalSearchHit("first", 0, ReaderLocator(chapterIndex = 1), "word", score = 1.0)
        val link = SharedLibrarySearchDeepLink("first", "word", hit)
        reader.value = active.copy(librarySearchDeepLink = link)
        assertFalse(reader.claimSearchLink(active.readerOpenId, link.copy()))
        assertFalse(reader.claimSearchLink(active.readerOpenId + 1, link))
        assertSame(link, reader.value.librarySearchDeepLink)
        assertTrue(reader.claimSearchLink(active.readerOpenId, link))
        assertFalse(reader.claimSearchLink(active.readerOpenId, link))
        assertSame(null, reader.value.librarySearchDeepLink)
    }
}
