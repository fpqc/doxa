package io.github.fpqc.doxa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.hypot
import org.w3c.dom.Element

/** Checks the deployed Doxa glyph, adaptive safe zone and launcher masks. */
class AndroidLauncherIconContractTest {

    @Test
    fun adaptiveIconDeclaresAllThreeLayers() {
        listOf("ic_launcher.xml", "ic_launcher_round.xml").forEach { name ->
            val doc = parse("mipmap-anydpi-v26/$name")
            assertEquals(
                "$name background must be the flat field vector",
                "@drawable/ic_launcher_background",
                doc.child("background").getAttribute("android:drawable"),
            )
            assertEquals(
                "$name foreground must carry the artwork",
                "@mipmap/ic_launcher_foreground",
                doc.child("foreground").getAttribute("android:drawable"),
            )
            assertEquals(
                "$name must reference a monochrome layer",
                "@drawable/ic_launcher_monochrome",
                doc.child("monochrome").getAttribute("android:drawable"),
            )
        }
    }

    @Test
    fun inAppAndThemedIconsUseTheDoxaSourcePaths() {
        val source = readGeneratedFile("tools/app-icon/source/doxa.svg")
        val artwork = readGeneratedFile("modules/shared/src/commonMain/kotlin/shared/ui/AppIconArtwork.kt")
        val monochrome = readText("drawable/ic_launcher_monochrome.xml")
        val paths = Regex(""" d="([^"]+)"""").findAll(source).map { it.groupValues[1] }.toList()
        assertEquals(3, paths.size)
        for (path in paths) {
            assertTrue(artwork.contains(path))
            assertTrue(monochrome.contains(path))
        }
    }

    @Test
    fun adaptiveBackgroundIsOneSolidFillOverTheWholeViewport() {
        val xml = readText("drawable/ic_launcher_background.xml")
        assertTrue("background must stay a vector", xml.contains("<vector"))
        assertEquals("expected exactly one filled path", 1, Regex("<path").findAll(xml).count())
        assertFalse("background must not bake in a gradient", xml.contains("gradient"))
        assertTrue(
            "background must cover the full 108dp viewport",
            Regex("""android:pathData="M0,0 H108 V108 H0 Z"""").containsMatchIn(xml),
        )
    }

    @Test
    fun adaptiveForegroundIsArtworkOnTransparencyInsideTheSafeZone() {
        DENSITIES.forEach { density ->
            listOf("ic_launcher_foreground.png", "ic_launcher.png", "ic_launcher_round.png")
                .forEach { assertTrue("missing mipmap-$density/$it", file("mipmap-$density/$it").isFile) }
        }

        val size = 432                                   // 108dp at xxxhdpi
        val img = ImageIO.read(file("mipmap-xxxhdpi/ic_launcher_foreground.png").inputStream())
        assertEquals("foreground layer must be square", size, img.width)
        assertEquals("foreground layer must be square", size, img.height)

        val box = alphaBox(img)
        assertTrue("adaptive foreground rendered empty", box != null)
        val (x0, y0, x1, y1) = box!!
        val dp = { px: Int -> px.toDouble() * ADAPTIVE_DP / size }
        val reach = hypot(dp(x1) - dp(x0), dp(y1) - dp(y0)) / 2
        assertTrue(
            "foreground reaches ${"%.1f".format(reach)}dp from centre, past the 33dp safe " +
                "radius — a launcher mask would crop the artwork",
            reach <= SAFE_RADIUS_DP,
        )
        // and it has to be roughly centred, or it reads as off-centre in the plate
        val cx = (dp(x0) + dp(x1)) / 2
        val cy = (dp(y0) + dp(y1)) / 2
        assertEquals("foreground must be centred horizontally", ADAPTIVE_DP / 2.0, cx, 1.0)
        assertEquals("foreground must be centred vertically", ADAPTIVE_DP / 2.0, cy, 1.0)
    }

    @Test
    fun monochromeLayerIsATintedVectorNotAColouredBitmap() {
        val xml = readText("drawable/ic_launcher_monochrome.xml")
        assertTrue(
            "must stay a vector: the TTS notification uses it as its small icon",
            xml.contains("<vector"),
        )
        assertEquals(
            "a themed icon is recoloured by the launcher, so the glyph must be one path",
            1,
            Regex("<path").findAll(xml).count(),
        )
        assertFalse(
            "monochrome layer must not bake in a gradient or need a clip",
            xml.contains("gradient") || xml.contains("aapt:attr") || xml.contains("clip-path"),
        )
        val colours = Regex("""android:fillColor="([^"]+)"""")
            .findAll(xml)
            .map { it.groupValues[1] }
            .toList()
        assertEquals("monochrome layer must be a single flat colour", listOf("#FFFFFFFF"), colours)
    }

    @Test
    fun monochromeGlyphNeverPresentsAnEdgeInsideTheMask() {
        // The launcher mask supplies a themed icon's outline. That gives exactly two
        // acceptable designs, and this rules out the broken middle one:
        //
        //  * a *field* that bleeds past the mask, so the mask alone decides the shape; or
        //  * no field at all, so the themed background shows through around a free mark.
        //
        // What must never happen is a field that stops short of the mask: its own straight
        // edges then appear inside the mask and the themed background shows as a band on
        // every side. That is the gap this replaces.
        val xml = readText("drawable/ic_launcher_monochrome.xml")
        val d = requireNotNull(
            Regex("""pathData="([^"]+)"""").find(xml)?.groupValues?.get(1)
        ) { "the monochrome vector has no path data" }
        val scale = requireNotNull(
            Regex("""android:scaleX="([\d.]+)"""").find(xml)?.groupValues?.get(1)?.toDouble()
        ) { "group scale is missing from the monochrome vector" }
        val tx = requireNotNull(
            Regex("""android:translateX="([-\d.]+)"""").find(xml)?.groupValues?.get(1)?.toDouble()
        ) { "group translate is missing from the monochrome vector" }

        // an axis-aligned M/H/V/H/Z rectangle as the first subpath means "has a field"
        val field = Regex("""^\s*(M[-\d.]+ [-\d.]+ H[-\d.]+ V[-\d.]+ H[-\d.]+ Z)""").find(d)
        if (field == null) return   // fieldless by design: the free-mark case

        // M x y  H x  V y  H x  Z  ->  five coordinates: three x, two y
        val n = Regex("""[-\d.]+""").findAll(field.groupValues[1]).map { it.value.toDouble() }.toList()
        val width = (listOf(n[0], n[2], n[4]).max() - listOf(n[0], n[2], n[4]).min()) * scale
        val height = (listOf(n[1], n[3]).max() - listOf(n[1], n[3]).min()) * scale
        assertTrue(
            "field spans ${width}dp wide; it must reach the full ${ADAPTIVE_DP}dp viewport " +
                "or the mask exposes themed background around it",
            width >= ADAPTIVE_DP - 0.5,
        )
        assertTrue(
            "field spans ${height}dp tall; it must reach the full ${ADAPTIVE_DP}dp viewport",
            height >= ADAPTIVE_DP - 0.5,
        )
    }

    @Test
    fun legacyIconsAreTransparentOutsideTheirOwnOutline() {
        // Nothing masks an API < 26 launcher icon, so the baked-in outline *is* the edge and
        // everything outside it must stay transparent. A flattened icon shows the mask
        // backdrop as opaque grey corners on the user's wallpaper.
        listOf("ic_launcher.png", "ic_launcher_round.png").forEach { name ->
            val img = ImageIO.read(file("mipmap-xxxhdpi/$name").inputStream())
            assertEquals("$name corner must be fully transparent", 0, img.getRGB(1, 1) ushr 24)
            assertEquals("$name centre must be opaque", 255,
                img.getRGB(img.width / 2, img.height / 2) ushr 24)
        }
    }

    @Test
    fun publicSurfacesServeTheGeneratedIcon() {
        // Both of these used to hold a private copy of the icon, outside the generator's
        // deploy table, so nothing refreshed them: the README header and the Play listing
        // kept serving the old mark while the app itself had moved on. The README now
        // points at the generated branding ladder by reference, and the listing is
        // deployed from the generated store asset.
        val referenced = Regex("""<img src="(tools/app-icon/png/branding/icon-\d+\.png)"""")
            .find(readGeneratedFile("README.md"))?.groupValues?.get(1)
            ?: error("the README header icon must be referenced from tools/app-icon/png/branding/")
        assertTrue("the README references $referenced, which is not in the repo", projectFile(referenced).isFile)

        val listing = projectFile("fastlane/metadata/android/en-US/images/icon.png")
        assertTrue("the Play listing icon is missing", listing.isFile)
        assertTrue(
            "the Play listing icon is not the generated store asset — re-run " +
                "tools/scripts/generate_app_icons.py --deploy",
            listing.readBytes().contentEquals(
                projectFile("tools/app-icon/png/store/play-store-512.png").readBytes(),
            ),
        )
    }

    // ------------------------------------------------------------------ helpers
    private fun parse(relativePath: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        return factory.newDocumentBuilder().parse(file(relativePath)).documentElement
    }

    private fun readText(relativePath: String) = file(relativePath).readText()

    /**
     * A generated file that lives outside `res/`: the artwork in shared, the SVGs in
     * branding, the README. The unit test's working directory is either the module or the
     * project root, so both are tried.
     */
    private fun readGeneratedFile(relativePath: String): String = projectFile(relativePath).readText()

    private fun projectFile(relativePath: String): File =
        sequenceOf(File(relativePath), File("../$relativePath"))
            .firstOrNull(File::isFile) ?: File(relativePath)   // fail with the expected path

    private fun file(relativePath: String): File {
        return sequenceOf(
            File("src/main/res/$relativePath"),
            File("app/src/main/res/$relativePath"),
        ).firstOrNull(File::isFile) ?: File("app/src/main/res/$relativePath")
    }

    private fun Element.child(name: String): Element = elements(name).single()

    private fun Element.elements(name: String): List<Element> {
        val nodes = getElementsByTagName(name)
        return buildList(nodes.length) {
            for (index in 0 until nodes.length) add(nodes.item(index) as Element)
        }
    }

    /** Bounding box of the pixels with meaningful alpha, as left/top/right/bottom. */
    private fun alphaBox(img: java.awt.image.BufferedImage): IntArray? {
        var x0 = Int.MAX_VALUE
        var y0 = Int.MAX_VALUE
        var x1 = -1
        var y1 = -1
        for (y in 0 until img.height) {
            for (x in 0 until img.width) {
                if (img.getRGB(x, y) ushr 24 > 16) {
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    if (y > y1) y1 = y
                }
            }
        }
        return if (x1 < 0) null else intArrayOf(x0, y0, x1, y1)
    }

    private companion object {
        const val ADAPTIVE_DP = 108
        const val SAFE_RADIUS_DP = 33.0            // half of the 66dp safe zone
        val DENSITIES = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
    }
}
