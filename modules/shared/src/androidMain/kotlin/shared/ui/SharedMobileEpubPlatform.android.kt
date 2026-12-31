package io.github.fpqc.doxa.shared.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.AndroidShareArtifactManager
import io.github.fpqc.doxa.shared.ReaderExternalLookupAction
import io.github.fpqc.doxa.shared.externalLookupUrl
import android.os.Build
import android.view.RoundedCorner
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import io.github.fpqc.doxa.shared.readerPageInfoCornerClearance
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import io.github.fpqc.doxa.shared.ReaderPageInfoCornerClearance

internal actual fun openSharedMobileEpubExternalLink(url: String): Boolean = openAndroidUrl(url)

/**
 * Real rounded-corner inset for the PageInfo bar, per side.
 *
 * `WindowInsets.safeDrawing` covers the system bars, cutouts and waterfall only —
 * it says nothing about the corner curve, which is exactly what clips the bar's
 * edge-pinned clock and percentage on a device with generous radii and no bar
 * inset. So read the actual radii (API 31+) and report the inset the platform
 * guideline prescribes; the arithmetic is shared in [readerPageInfoCornerClearance]
 * so Android and iOS resolve the radius identically.
 *
 * Returns a zero clearance when there is nothing to clear — pre-API 31, a window
 * with no rounded corners, or insets not attached yet — so square screens keep
 * their exact benchmark spacing.
 */
@Composable
actual fun sharedMobileEpubPageInfoCornerClearance(): ReaderPageInfoCornerClearance {
    val zero = ReaderPageInfoCornerClearance(0.dp, 0.dp)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return zero
    val view = LocalView.current
    val windowInsets = view.rootWindowInsets ?: return zero
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    fun radiusAt(position: Int): Dp = with(density) {
        (windowInsets.getRoundedCorner(position)?.radius ?: 0).toDp()
    }
    // The horizontal system insets the bar is already padded by. They count toward
    // the clearance the corner needs, so they subtract rather than being ignored --
    // a gesture pill on one edge already holds the label clear there.
    val safeInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    // Directional, matching the padding this clearance is added to.
    val safePadding = safeInsets.asPaddingValues()
    val startInset = safePadding.calculateStartPadding(layoutDirection)
    val endInset = safePadding.calculateEndPadding(layoutDirection)
    // RoundedCorner positions are physical, but the bar's padding is directional.
    // In RTL the start padding is on the physical right, so it has to be cleared
    // against the right-hand corners or the clock lands in the curve.
    val rtl = layoutDirection == LayoutDirection.Rtl
    return readerPageInfoCornerClearance(
        startTopRadius = radiusAt(
            if (rtl) RoundedCorner.POSITION_TOP_RIGHT else RoundedCorner.POSITION_TOP_LEFT
        ),
        startBottomRadius = radiusAt(
            if (rtl) RoundedCorner.POSITION_BOTTOM_RIGHT else RoundedCorner.POSITION_BOTTOM_LEFT
        ),
        endTopRadius = radiusAt(
            if (rtl) RoundedCorner.POSITION_TOP_LEFT else RoundedCorner.POSITION_TOP_RIGHT
        ),
        endBottomRadius = radiusAt(
            if (rtl) RoundedCorner.POSITION_BOTTOM_LEFT else RoundedCorner.POSITION_BOTTOM_RIGHT
        ),
        startInset = startInset,
        endInset = endInset,
        barSidePadding = SharedReaderPageInfoBarSidePadding
    )
}

// Android benchmark: the bar sits flush at the bottom edge when chrome hides.
internal actual val sharedMobileEpubPageInfoAlwaysApplyBottomSafeInset: Boolean = false

// Android benchmark: tinted/translucent info-bar color.
internal actual val sharedMobileEpubPageInfoMatchesReaderBackground: Boolean = false

internal actual fun openSharedMobileEpubLookup(action: ReaderExternalLookupAction, text: String): Boolean =
    openAndroidUrl(externalLookupUrl(action, text))

internal actual fun shareSharedMobileEpubImage(bytes: ByteArray, fileName: String): Boolean {
    if (bytes.isEmpty()) return false
    val context = AndroidSharedMobileContext.applicationContext ?: return false
    return runCatching {
        val artifact = AndroidShareArtifactManager.create(context, fileName, write = { output ->
            output.write(bytes)
        })
        val mimeType = when (artifact.fileName.substringAfterLast('.', "").lowercase()) {
            "svg" -> "image/svg+xml"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> "image/png"
        }
        context.startActivity(
            Intent.createChooser(
                AndroidShareArtifactManager.buildShareIntent(artifact, mimeType),
                null,
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)
}
