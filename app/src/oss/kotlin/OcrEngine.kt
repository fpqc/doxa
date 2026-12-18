package io.github.fpqc.doxa

import android.graphics.Bitmap
import io.github.fpqc.doxa.pdf.OcrLanguage
import io.github.fpqc.doxa.pdf.ocr.OcrResult
import timber.log.Timber

object OcrEngine {
    fun init(language: OcrLanguage) { Timber.d("OCR Init called in OSS flavor (No-op)")
    }

    suspend fun extractTextFromBitmap(
        bitmap: Bitmap,
        onModelDownloading: () -> Unit
    ): OcrResult? {
        Timber.d("OCR Extract called in OSS flavor (No-op)")
        return null
    }
}