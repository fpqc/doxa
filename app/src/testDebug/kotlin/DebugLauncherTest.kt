package io.github.fpqc.doxa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class DebugLauncherTest {
    @Test fun debugInstallsAlongsideProductionWithBothLauncherShapesBadged() {
        val manifest = File(requireNotNull(System.getProperty("doxa.test.mergedManifest")))
        val xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest)
        assertEquals("io.github.fpqc.doxa.debug", xml.documentElement.getAttribute("package"))
        val root = listOf(File("src/debug/res"), File("app/src/debug/res")).first { it.isDirectory }
        for (name in listOf("ic_launcher", "ic_launcher_round")) {
            assertTrue(root.resolve("mipmap-anydpi-v26/$name.xml").readText().contains("@drawable/doxa_debug_foreground"))
        }
        val layers = root.resolve("drawable/doxa_debug_foreground.xml").readText()
        assertTrue(layers.contains("@mipmap/ic_launcher_foreground"))
        assertTrue(layers.contains("@drawable/doxa_debug_badge"))
    }
}
