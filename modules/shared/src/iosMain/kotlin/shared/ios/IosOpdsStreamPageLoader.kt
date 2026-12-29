package io.github.fpqc.doxa.shared.ios

import io.github.fpqc.doxa.shared.opds.SharedOpdsStreamRequest
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubStreamPageLoader
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubStreamPageResponse
import kotlin.coroutines.cancellation.CancellationException

/**
 * Resolves credential-free WebView resource URLs through the authenticated OPDS
 * repository. Credentials stay in the catalog store and never enter generated HTML.
 */
internal class IosOpdsStreamPageLoader(
    private val repository: IosOpdsRepository,
) : SharedMobileEpubStreamPageLoader {
    override suspend fun loadPage(resourceUrl: String): SharedMobileEpubStreamPageResponse? {
        val request = SharedOpdsStreamRequest.parseResourceUri(resourceUrl) ?: return null
        val page = try {
            repository.fetchStreamPageData(
                reference = request.reference,
                pageIndex = request.pageIndex,
                maxWidth = request.maxWidth,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // The WebKit scheme handler renders the localized dark placeholder
            // when a page cannot be fetched.
            return null
        } ?: return null
        return SharedMobileEpubStreamPageResponse(
            bytes = page.bytes,
            mimeType = page.mimeType,
        )
    }
}
