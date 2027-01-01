package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.SourceResume
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import io.github.fpqc.doxa.paginatedreader.semanticBlockModule
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf

/** The layout and writer must start at the same restored locator. An authored source tag
 * belongs to the landing resolver and must never survive as a fallback block CFI. */
internal class EpubReadingSession(
    val opening: QuoteOpening,
    seed: SourcePoint?,
    initialCfi: String?,
    pdfPage: Int?,
    chapters: List<EpubChapter>,
    save: (Locator, String?, Float, CapturedPosition?) -> Unit,
) {
    val layout = EpubLayoutSession(SourceLanding(seed, pdfPage), opening.position)
    val position = EpubBookPosition(
        opening.position, initialCfi.takeIf { seed == null }, EpubBookProgress(chapters), save,
    )
}

@Composable
internal fun rememberEpubReadingSession(
    bookId: String,
    chapters: List<EpubChapter>,
    migration: EpubQuoteMigration,
    stored: Locator?,
    cfi: String?,
    pdfPage: Int?,
    highlights: String?,
    bookmarks: String?,
    save: (Locator, String?, Float, CapturedPosition?) -> Unit,
): EpubReadingSession? = key(bookId, migration) {
    // Keep the initial source and records together. Later annotation snapshots attach
    // to the running reader in rememberBookAnnotations without restarting pagination.
    val persist by rememberUpdatedState(save)
    val session by produceState<EpubReadingSession?>(null) {
        val seed = SourceResume.seed(stored, cfi)
        val opening = migration.opening(stored, seed, highlights, bookmarks)
        value = EpubReadingSession(opening, seed, cfi, pdfPage, chapters) { point, tag, percent, capture ->
            persist(point, tag, percent, capture)
        }
    }
    session
}

@Composable
@OptIn(ExperimentalSerializationApi::class)
internal fun rememberEpubLocatorConverter(bookId: String): LocatorConverter {
    val context = LocalContext.current
    return remember(context, bookId) {
        LocatorConverter(
            bookCacheDao = BookCacheDatabase.getDatabase(context).bookCacheDao(),
            proto = ProtoBuf { serializersModule = semanticBlockModule },
            context = context,
            stableBookId = bookId,
        )
    }
}
