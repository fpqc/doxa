package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import org.junit.Assert.*
import org.junit.Test

class CloudNavigationTest {
    private val owner = CloudNavigation(true, true, true, true)
    private val reader = CloudNavigation(true, false, true, false)

    @Test fun bookManagementDoesNotGrantServerAdministration() {
        val manager = reader.copy(manage = true)
        assertEquals(listOf(CloudPage.ACTIVITY, CloudPage.PEOPLE), manager.tabs)
        assertEquals(CloudPage.HEALTH, manager.visible(CloudPage.HEALTH))
        for (page in listOf(CloudPage.STATUS, CloudPage.SERVER, CloudPage.SHARING))
            assertEquals(CloudPage.ACTIVITY, manager.visible(page))
        assertEquals(CloudPage.ACTIVITY, reader.visible(CloudPage.VERIFY))
        assertEquals(CloudPage.ACTIVITY, reader.visible(CloudPage.ISSUES))
        assertEquals(CloudPage.ACTIVITY, reader.visible(CloudPage.PREFERENCES))
    }

    @Test fun healthAndTransfersReturnToTheirOwnSections() {
        assertEquals(CloudPage.ACTIVITY, owner.parent(CloudPage.TRANSFER))
        assertEquals(CloudPage.SERVER, owner.parent(CloudPage.HEALTH))
        assertEquals(CloudPage.HEALTH, owner.parent(CloudPage.VERIFY))
        assertEquals(CloudPage.ACTIVITY, reader.copy(manage = true).parent(CloudPage.HEALTH))
        assertEquals(CloudPage.PEOPLE, reader.parent(CloudPage.CONNECTION))
        assertEquals(CloudPage.PEOPLE, reader.parent(CloudPage.KEYS))
        assertEquals(CloudPage.SERVER, owner.parent(CloudPage.KEYS))
        assertEquals(CloudPage.ACTIVITY, reader.copy(people = false).parent(CloudPage.KEYS))
    }

    @Test fun backReturnsToTheSourceOfConnectionDetails() {
        assertEquals(CloudPage.ACTIVITY, owner.parent(CloudPage.CONNECTION, CloudPage.ACTIVITY))
        assertEquals(CloudPage.SHARING, owner.parent(CloudPage.CONNECTION, CloudPage.SHARING))
        assertEquals(CloudPage.ACTIVITY, reader.parent(CloudPage.CONNECTION, CloudPage.SHARING))
        assertEquals(CloudPage.SERVER, owner.parent(CloudPage.SHARING, CloudPage.CONNECTION))
    }

    @Test fun interruptedUpgradeResumesTheReadingKeyWithoutTakingOverOwnerFallback() {
        val endpoint = Binding("books.example", 22, "reader", "SHA256:test", "/books", java.util.UUID.randomUUID().toString())
        val personal = ConnectionState(endpoint, Mode.SFTP)
        assertFalse(personal.needsUpgradeLink(false))
        assertTrue(personal.needsUpgradeLink(true))
        assertFalse(personal.copy(rootId = "1-2").needsUpgradeLink(true))
        assertFalse(personal.copy(mode = Mode.RESTRICTED).needsUpgradeLink(true))
    }

    @Test fun eachVisibleRouteReturnsToAReachableTabWithoutCycles() {
        for (flags in 0..15) {
            val nav = CloudNavigation(flags and 1 != 0, flags and 2 != 0, flags and 4 != 0, flags and 8 != 0)
            assertEquals(CloudPage.ACTIVITY, nav.tabs.first())
            for (page in CloudPage.entries) {
                val seen = mutableSetOf<CloudPage>()
                var current = nav.visible(page)
                while (true) {
                    assertTrue(seen.add(current))
                    assertEquals(current, nav.visible(current))
                    current = nav.parent(current) ?: break
                }
                assertTrue(current in nav.tabs)
            }
        }
    }
}
