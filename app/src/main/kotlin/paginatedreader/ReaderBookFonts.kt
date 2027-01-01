package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Constraints
import io.github.fpqc.doxa.epub.EpubBook

internal class ReaderBookFonts(
    val faces: List<FontFaceInfo>,
    val families: Map<String, FontFamily>,
)

// Both hosts need the font map before reading the page cache. Only PaginationStylesheets
// compiles selectors and declarations, on demand. Media queries still depend on the page slot.
@Composable
internal fun rememberReaderBookFonts(
    book: EpubBook,
    bookId: String?,
    constraints: Constraints,
): ReaderBookFonts = remember(book, bookId, constraints) {
    val faces = readerFontFaces(UserAgentStylesheet.default, book.css, constraints)
    ReaderBookFonts(faces, loadFontFamilies(faces, book.extractionBasePath))
}

internal fun readerFontFaces(
    userAgent: String,
    publication: Map<String, String>,
    constraints: Constraints,
): List<FontFaceInfo> = buildList {
    fun appendSheet(path: String?, css: String) {
        addAll(CssParser.parseFontFaces(css, path, constraints, isDarkTheme = false, adaptThemeColors = false))
    }
    appendSheet(null, userAgent)
    for ((path, css) in publication) appendSheet(path, css)
}
