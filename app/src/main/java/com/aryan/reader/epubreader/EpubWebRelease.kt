package com.aryan.reader.epubreader

import android.webkit.WebView
import android.webkit.WebViewClient
import timber.log.Timber

private val READER_WEB_VIEW_JS_INTERFACES = arrayOf(
    "PageInfoReporter",
    "ProgressReporter",
    "ContentBridge",
    "HighlightBridge",
    "AutoScrollBridge",
    "CfiBridge",
    "SnippetBridge",
    "TtsBridge",
    "AiBridge",
    "FootnoteBridge",
    "LinkNavBridge",
    "ReaderSelectionBridge"
)

private inline fun releaseStep(action: () -> Unit) {
    try {
        action()
    } catch (e: Exception) {
        Timber.w(e, "EPUB WebView cleanup step failed")
    }
}

internal fun WebView.releaseReaderResources(finishMenu: () -> Unit, detach: () -> Unit) {
    releaseStep(finishMenu)
    releaseStep(detach)
    releaseStep { stopLoading() }
    READER_WEB_VIEW_JS_INTERFACES.forEach { name -> releaseStep { removeJavascriptInterface(name) } }
    releaseStep { webChromeClient = null }
    releaseStep { webViewClient = WebViewClient() }
    // The document is being destroyed. Navigating to a blank document starts another load.
    releaseStep { removeAllViews() }
    releaseStep { destroy() }
}
