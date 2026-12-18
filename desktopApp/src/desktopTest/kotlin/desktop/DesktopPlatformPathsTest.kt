package io.github.fpqc.doxa.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopPlatformPathsTest {
    @Test
    fun firstRunCopiesManagedBooksOnceAndPreservesOriginals() {
        val parent = java.nio.file.Files.createTempDirectory("doxa-import-test").toFile()
        try {
            val legacy = parent.resolve("Episteme")
            val target = parent.resolve("Doxa")
            val book = legacy.resolve("books/test.epub")
            book.parentFile.mkdirs()
            book.writeText("book contents")
            val path = kotlinx.serialization.json.JsonPrimitive(book.absolutePath)
            val db = """{"books":[{"path":$path,"description":$path}]}"""
            legacy.resolve("library.json").writeText(db)
            legacy.resolve("auth.properties").writeText("old session")

            importEpistemeDesktopData(target, target, target)
            val copied = target.resolve("books/test.epub")
            assertEquals("book contents", copied.readText())
            val newPath = kotlinx.serialization.json.JsonPrimitive(copied.absolutePath)
            assertEquals("""{"books":[{"path":$newPath,"description":$path}]}""", target.resolve("library.json").readText())
            assertEquals(false, target.resolve("auth.properties").exists())
            copied.writeText("Doxa edit")
            importEpistemeDesktopData(target, target, target)
            assertEquals("Doxa edit", copied.readText())
            assertEquals("book contents", book.readText())
            assertEquals(db, legacy.resolve("library.json").readText())
        } finally {
            parent.deleteRecursively()
        }
    }

    @Test
    fun `linux file dialogs use swing fallback`() {
        val linux = DesktopPlatform(DesktopOperatingSystem.LINUX, DesktopArchitecture.X64)
        val windows = DesktopPlatform(DesktopOperatingSystem.WINDOWS, DesktopArchitecture.X64)

        assertEquals(true, linux.shouldUseSwingFileChooser())
        assertEquals(false, windows.shouldUseSwingFileChooser())
    }

    @Test
    fun `desktop platform detects linux x64 resource names`() {
        val platform = currentDesktopPlatform(osName = "Linux", osArch = "amd64")

        assertEquals(DesktopOperatingSystem.LINUX, platform.os)
        assertEquals(DesktopArchitecture.X64, platform.architecture)
        assertEquals("linux-x64-v8", platform.pdfiumDirectoryName)
        assertEquals("lib", platform.pdfiumLibraryDirectoryName)
        assertEquals("libpdfium.so", platform.pdfiumLibraryFileName)
    }

    @Test
    fun `desktop platform keeps existing windows resource names`() {
        val platform = currentDesktopPlatform(osName = "Windows 11", osArch = "amd64")

        assertEquals(DesktopOperatingSystem.WINDOWS, platform.os)
        assertEquals(DesktopArchitecture.X64, platform.architecture)
        assertEquals("win-x64-v8", platform.pdfiumDirectoryName)
        assertEquals("bin", platform.pdfiumLibraryDirectoryName)
        assertEquals("pdfium.dll", platform.pdfiumLibraryFileName)
    }

    @Test
    fun `desktop platform detects both mac pdfium resource layouts`() {
        val appleSilicon = currentDesktopPlatform(osName = "Mac OS X", osArch = "aarch64")
        val intel = currentDesktopPlatform(osName = "Darwin", osArch = "x86_64")

        assertEquals("mac-arm64-v8", appleSilicon.pdfiumDirectoryName)
        assertEquals("mac-x64-v8", intel.pdfiumDirectoryName)
        assertEquals("lib", appleSilicon.pdfiumLibraryDirectoryName)
        assertEquals("libpdfium.dylib", appleSilicon.pdfiumLibraryFileName)
        assertEquals("libpdfium.dylib", intel.pdfiumLibraryFileName)
    }

    @Test
    fun `linux user directories follow xdg environment variables`() {
        val platform = DesktopPlatform(DesktopOperatingSystem.LINUX, DesktopArchitecture.X64)
        val env = mapOf(
            "XDG_DATA_HOME" to "/tmp/xdg-data",
            "XDG_CONFIG_HOME" to "/tmp/xdg-config",
            "XDG_CACHE_HOME" to "/tmp/xdg-cache"
        )

        assertEquals("/tmp/xdg-data/doxa", desktopUserDataRoot(platform, env::get, "/home/reader").portablePath())
        assertEquals("/tmp/xdg-config/doxa", desktopUserConfigRoot(platform, env::get, "/home/reader").portablePath())
        assertEquals("/tmp/xdg-cache/doxa", desktopUserCacheRoot(platform, env::get, "/home/reader").portablePath())
    }

    @Test
    fun `linux user directories ignore relative xdg environment values`() {
        val platform = DesktopPlatform(DesktopOperatingSystem.LINUX, DesktopArchitecture.X64)
        val env = mapOf(
            "XDG_DATA_HOME" to "relative-data",
            "XDG_CONFIG_HOME" to "relative-config",
            "XDG_CACHE_HOME" to "relative-cache"
        )

        assertEquals("/home/reader/.local/share/doxa", desktopUserDataRoot(platform, env::get, "/home/reader").portablePath())
        assertEquals("/home/reader/.config/doxa", desktopUserConfigRoot(platform, env::get, "/home/reader").portablePath())
        assertEquals("/home/reader/.cache/doxa", desktopUserCacheRoot(platform, env::get, "/home/reader").portablePath())
    }

    @Test
    fun `windows user directories keep appdata compatible root`() {
        val platform = DesktopPlatform(DesktopOperatingSystem.WINDOWS, DesktopArchitecture.X64)
        val env = mapOf("APPDATA" to "C:/Users/reader/AppData/Roaming")

        assertEquals("C:/Users/reader/AppData/Roaming/Doxa", desktopUserDataRoot(platform, env::get, "C:/Users/reader").portablePath())
        assertEquals("C:/Users/reader/AppData/Roaming/Doxa", desktopUserConfigRoot(platform, env::get, "C:/Users/reader").portablePath())
        assertEquals("C:/Users/reader/AppData/Roaming/Doxa", desktopUserCacheRoot(platform, env::get, "C:/Users/reader").portablePath())
    }
}

private fun java.io.File.portablePath(): String {
    return path.replace('\\', '/')
}
