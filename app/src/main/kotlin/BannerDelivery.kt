package io.github.fpqc.doxa

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** One publication, including a fresh timeout when the message is identical. */
class BannerDelivery internal constructor(
    message: String,
    isError: Boolean = false,
    isPersistent: Boolean = false,
) {
    internal val content = BannerMessage(message, isError, isPersistent)
}

internal fun ReaderScreenState.expireBanner(delivery: BannerDelivery): ReaderScreenState =
    if (bannerDelivery === delivery) copy(bannerDelivery = null) else this

/** One observer for direct notices and notices published with import, save or scan state. */
internal suspend fun MutableStateFlow<ReaderScreenState>.expireBanners() {
    map { it.bannerDelivery }.distinctUntilChanged().collectLatest { delivery ->
        if (delivery == null || delivery.content.isPersistent) return@collectLatest
        delay(3_000L)
        // A worker can publish a replacement before the collector sees it.
        update { it.expireBanner(delivery) }
    }
}
