package io.github.fpqc.doxa.epubreader

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.RequiresApi
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import kotlinx.serialization.json.Json

class EpubTestActivity : ComponentActivity() {
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bookJson = intent.getStringExtra("epubBookJson")
        val book = Json.decodeFromString<EpubBook>(bookJson!!)

        setContent {
            EpubReaderScreen(
                quoteMigration = androidx.compose.runtime.remember(book) { EpubQuoteMigration(book, this, null) },
                epubBook = book,
                renderMode = RenderMode.VERTICAL_SCROLL,
                initialLocator = null,
                initialCfi = null,
                initialBookmarksJson = null,
                isProUser = false,
                onNavigateBack = {},
                onOpenAppSettings = {},
                onSavePosition = { _, _, _, _ -> },
                onBookmarksChanged = {},
                coverImagePath = null,
                onRenderModeChange = {},
                customFonts = TODO(),
                onImportFonts = TODO(), viewModel = TODO()
            )
        }
    }
}
