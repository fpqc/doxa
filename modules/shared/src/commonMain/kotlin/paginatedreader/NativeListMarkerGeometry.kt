package io.github.fpqc.doxa.paginatedreader

/** Width reserved during pagination and painted by PageListMarker, in dp. */
const val NATIVE_LIST_MARKER_AREA_WIDTH_DP = 32

/** Trailing padding inside the marker slot, in dp. */
const val NATIVE_LIST_MARKER_END_PADDING_DP = 8

/** Marker image size as a fraction of the ambient font size. */
const val NATIVE_LIST_MARKER_IMAGE_SCALE = 0.8f

fun nativeListMarkerImageSizeSp(fontSizeSp: Float): Float =
    fontSizeSp * NATIVE_LIST_MARKER_IMAGE_SCALE
