package io.github.fpqc.doxa

import android.content.Context
import io.github.fpqc.doxa.data.AndroidBookArtifactStore
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.AndroidFolderMirrorStore
import io.github.fpqc.doxa.data.AndroidLegacyMigrationStore
import io.github.fpqc.doxa.data.CloudflareRepository
import io.github.fpqc.doxa.data.FeedbackRepository
import io.github.fpqc.doxa.data.FirestoreRepository
import io.github.fpqc.doxa.data.FontsRepository
import io.github.fpqc.doxa.data.LegacyCloudRepository
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.data.RemoteConfigRepository
import io.github.fpqc.doxa.epub.EpubParser
import io.github.fpqc.doxa.epub.Fb2Parser
import io.github.fpqc.doxa.epub.MobiParser
import io.github.fpqc.doxa.epub.OdtParser
import io.github.fpqc.doxa.epub.SingleFileImporter
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase
import io.github.fpqc.doxa.pdf.PdfRichTextRepository
import io.github.fpqc.doxa.pdf.data.PageLayoutRepository
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import io.github.fpqc.doxa.pdf.data.PdfHighlightRepository
import io.github.fpqc.doxa.pdf.data.PdfTextBoxRepository
import io.github.fpqc.doxa.pdf.data.PdfTextRepository
import io.github.fpqc.doxa.shared.LibraryMutationController
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.UUID

/** Android composition root. Feature bindings move here as their shared controllers become production-owned. */
internal class AndroidAppGraph(context: Context) {
    val authRepository = AuthRepository(context)
    private val recentFilesRepository = RecentFilesRepository(context)
    val bookStore: AndroidBookStore = recentFilesRepository
    val folderMirrorStore: AndroidFolderMirrorStore = recentFilesRepository
    val bookArtifactStore: AndroidBookArtifactStore = recentFilesRepository
    val legacyMigrationStore: AndroidLegacyMigrationStore = recentFilesRepository
    val cloudCatalog = MutableStateFlow(SftpCatalog())
    val libraryStore = AndroidLibraryMutationStore(context, cloudCatalog)
    val pdfTextRepository by lazy { PdfTextRepository(context) }
    val bookCacheDao by lazy { BookCacheDatabase.getDatabase(context).bookCacheDao() }
    val epubParser by lazy { EpubParser(context) }
    val mobiParser by lazy { MobiParser(context) }
    val fb2Parser by lazy { Fb2Parser(context) }
    val odtParser by lazy { OdtParser(context) }
    val singleFileImporter by lazy { SingleFileImporter(context) }
    val bookImporter by lazy { BookImporter(context) }
    val pageLayoutRepository by lazy { PageLayoutRepository(context) }
    val pdfRichTextRepository by lazy { PdfRichTextRepository(context) }
    val pdfTextBoxRepository by lazy { PdfTextBoxRepository(context) }
    val pdfHighlightRepository by lazy { PdfHighlightRepository(context) }
    val pdfAnnotationRepository by lazy { PdfAnnotationRepository(context) }
    val firestoreRepository = FirestoreRepository()
    val googleDriveRepository = LegacyCloudRepository()
    val cloudflareRepository = CloudflareRepository()
    val remoteConfigRepository = RemoteConfigRepository()
    val feedbackRepository = FeedbackRepository(context)
    val fontsRepository = FontsRepository(context)

    fun libraryMutationController(
        onShelfChanged: suspend (String) -> Unit,
    ): LibraryMutationController = LibraryMutationController(
        store = libraryStore,
        newId = { UUID.randomUUID().toString() },
        nowMillis = System::currentTimeMillis,
        onShelfChanged = onShelfChanged,
    )
}
