package io.github.fpqc.doxa.shared.pdf

const val PDF_LINK_LOG_TAG = "PdfLinkDiagnostic"

internal fun pdfLinkLog(message: () -> String) {
    println("[$PDF_LINK_LOG_TAG] ${message()}")
}
