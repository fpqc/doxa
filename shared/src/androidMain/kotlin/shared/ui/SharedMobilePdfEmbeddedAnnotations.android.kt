package io.github.fpqc.doxa.shared.ui

import androidx.compose.runtime.Composable
import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.pdf.SharedPdfEmbeddedAnnotation

/** Android's production PDF host performs its own embedded-annotation extraction. */
@Composable
internal actual fun rememberSharedMobilePdfEmbeddedAnnotations(
    book: BookItem,
    pageIndex: Int,
    password: String?,
): List<SharedPdfEmbeddedAnnotation> = emptyList()
