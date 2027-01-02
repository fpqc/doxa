package io.github.fpqc.doxa.paginatedreader

internal data class PageShiftAnchor(val locator: Locator?, val source: String)

/** A shift can arrive between setting the reflow anchor and recomposing the restore guard.
 * External navigation takes precedence over a link, even while its target is still pending.
 */
internal fun pageShiftAnchor(
    reflow: Locator?,
    external: Locator?,
    externalActive: Boolean,
    externalAgeMs: Long,
    link: Locator?,
    linkActive: Boolean,
    linkAgeMs: Long,
    lastKnown: Locator?,
    current: Locator?,
): PageShiftAnchor {
    if (reflow != null) return PageShiftAnchor(reflow, "reconfiguration")
    if (externalActive) {
        if (external != null) return PageShiftAnchor(external, "explicit_external_active")
    } else if (linkActive && link != null) {
        return PageShiftAnchor(link, "explicit_link")
    }
    if (lastKnown != null) return PageShiftAnchor(lastKnown, "last_known")
    val recent = 0L..EXPLICIT_NAVIGATION_SHIFT_ANCHOR_WINDOW_MS
    if (externalAgeMs in recent) {
        if (external != null) return PageShiftAnchor(external, "explicit_external_recent")
    } else if (linkAgeMs in recent && link != null) {
        return PageShiftAnchor(link, "explicit_link_recent")
    }
    return PageShiftAnchor(current, if (current == null) "none" else "current_page")
}
