package io.github.fpqc.doxa

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingReaderOpensTest {
    private val active = startReaderSession(ReaderScreenState(), "first", FileType.EPUB)
    private val reader = MutableStateFlow(active)
    private val pending = PendingReaderOpens(reader)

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
}
