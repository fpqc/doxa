package io.github.fpqc.doxa.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.pdf.SharedPdfEmbeddedAnnotation
import io.github.fpqc.doxa.shared.pdf.loadIosPdfEmbeddedAnnotations

@Composable
internal actual fun rememberSharedMobilePdfEmbeddedAnnotations(
    book: BookItem,
    pageIndex: Int,
    password: String?,
): List<SharedPdfEmbeddedAnnotation> {
    var annotations by remember(book.path, pageIndex, password) {
        mutableStateOf(emptyList<SharedPdfEmbeddedAnnotation>())
    }
    LaunchedEffect(book.path, pageIndex, password) {
        annotations = loadIosPdfEmbeddedAnnotations(book.path, pageIndex, password)
    }
    return annotations
}
