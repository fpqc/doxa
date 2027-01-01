/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.SharedGoogleFontsDownloadOutcome
import io.github.fpqc.doxa.shared.googleFontCatalogEntry
import io.github.fpqc.doxa.shared.googleFontDownloadExtension
import io.github.fpqc.doxa.shared.googleFontDownloadUrlFromCss
import org.json.JSONArray
import timber.log.Timber
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.file.Files

/** One catalog per picker host. The picker and its IO jobs can request the first load concurrently. */
internal class GoogleFontDownloads(
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private var families = emptyList<String>()

    @Synchronized
    fun catalog(readAsset: () -> String): List<String> {
        if (families.isEmpty()) {
            try {
                val entries = JSONArray(readAsset())
                families = List(entries.length()) { entries.getString(it) }
                Timber.d("Loaded ${families.size} Google Fonts from assets.")
            } catch (e: Exception) {
                Timber.e(e, "Failed to load google_fonts.json from assets")
            }
        }
        return families
    }

    /** The importer consumes the original family filename and returns an error message on failure. */
    suspend fun download(
        fontName: String,
        catalog: List<String>,
        cacheDir: File,
        importFace: suspend (File) -> String?,
    ): SharedGoogleFontsDownloadOutcome {
        return try {
            val family = URLEncoder.encode(googleFontCatalogEntry(fontName, catalog), "UTF-8")
            val css = request("https://fonts.googleapis.com/css?family=$family", 15_000) { connection ->
                // This older Safari user agent requests a raw TrueType face instead of WOFF2.
                connection.setRequestProperty("User-Agent", SAFARI)
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return SharedGoogleFontsDownloadOutcome("'$fontName' is not available on Google Fonts.")
                }
                connection.inputStream.bufferedReader().use { it.readText() }
            }
            val url = googleFontDownloadUrlFromCss(css)
                ?: return SharedGoogleFontsDownloadOutcome("Could not find a download link for '$fontName'.")
            val extension = googleFontDownloadExtension(url)
            if (extension != "ttf" && extension != "otf") {
                return SharedGoogleFontsDownloadOutcome(
                    "Google Fonts returned an unsupported format ($extension) for '$fontName'."
                )
            }

            // FontsRepository derives the display name from the filename. Isolate concurrent
            // downloads in separate directories so each importer sees the original name.
            require('/' !in fontName)
            val dir = Files.createTempDirectory(cacheDir.toPath(), "temp_font-").toFile()
            val file = File(dir, "$fontName.$extension")
            try {
                request(url, 30_000) { connection ->
                    connection.inputStream.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                SharedGoogleFontsDownloadOutcome(importFace(file))
            } finally {
                file.delete()
                dir.delete()
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to download Google Font: $fontName")
            SharedGoogleFontsDownloadOutcome("Failed to download '$fontName': ${e.localizedMessage}")
        }
    }

    private inline fun <T> request(url: String, timeout: Int, read: (HttpURLConnection) -> T): T {
        val connection = connect(URL(url))
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = timeout
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val SAFARI = "Mozilla/5.0 (Macintosh; U; Intel Mac OS X 10_6_8; en-us) AppleWebKit/533.21.1 (KHTML, like Gecko) Version/5.0.5 Safari/533.21.1"
    }
}
