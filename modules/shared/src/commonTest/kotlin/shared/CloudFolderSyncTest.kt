package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CloudFolderSyncTest {
    @Test
    fun `logical root ids have UUID strength and do not expose the seed`() {
        val id = cloudFolderRootId("device-generated-uuid-1234")
        val suffix = id.removePrefix("folder_root_")
        assertEquals(32, suffix.length)
        assertTrue(suffix.all { it in '0'..'9' || it in 'a'..'f' })
        assertFalse(id.contains("device-generated-uuid-1234"))
        assertTrue(id != cloudFolderRootId("other-device-generated-uuid"))
    }
}
