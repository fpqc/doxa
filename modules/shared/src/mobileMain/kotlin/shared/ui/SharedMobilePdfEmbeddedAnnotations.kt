package io.github.fpqc.doxa.shared.ui

import androidx.compose.runtime.Composable
import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.pdf.SharedPdfEmbeddedAnnotation

@Composable
internal expect fun rememberSharedMobilePdfEmbeddedAnnotations(
    book: BookItem,
    pageIndex: Int,
    password: String? = null,
): List<SharedPdfEmbeddedAnnotation>
