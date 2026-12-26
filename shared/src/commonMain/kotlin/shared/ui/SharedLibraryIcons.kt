package io.github.fpqc.doxa.shared.ui

import androidx.compose.material.icons.filled.materialIcon
import androidx.compose.ui.graphics.vector.ImageVector

// Material Symbols Outlined, optical size 24 and weight 400.
object SharedLibraryIcons {
    val ListBulleted: ImageVector by lazy {
        libraryIcon("ListBulleted", "M360 760V680H840V760ZM360 520V440H840V520ZM360 280V200H840V280ZM200 800Q167 800 143.5 776.5Q120 753 120 720Q120 687 143.5 663.5Q167 640 200 640Q233 640 256.5 663.5Q280 687 280 720Q280 753 256.5 776.5Q233 800 200 800ZM200 560Q167 560 143.5 536.5Q120 513 120.0 480.0Q120 447 143.5 423.5Q167 400 200 400Q233 400 256.5 423.5Q280 447 280.0 480.0Q280 513 256.5 536.5Q233 560 200 560ZM200.0 320.0Q167 320 143.5 296.5Q120 273 120.0 240.0Q120 207 143.5 183.5Q167 160 200.0 160.0Q233 160 256.5 183.5Q280 207 280.0 240.0Q280 273 256.5 296.5Q233 320 200.0 320.0Z")
    }

    val GridView: ImageVector by lazy {
        libraryIcon("GridView", "M120 440V120H440V440ZM120 840V520H440V840ZM520 440V120H840V440ZM520 840V520H840V840ZM200 360H360V200H200ZM600 360H760V200H600ZM600 760H760V600H600ZM200 760H360V600H200ZM600 360ZM600 600ZM360 600ZM360 360Z")
    }

    private fun libraryIcon(name: String, path: String) = materialIcon(
        name = name,
        defaultWidth = 24f,
        defaultHeight = 24f,
        viewportWidth = 960f,
        viewportHeight = 960f,
        autoMirror = false,
        paths = listOf(path),
    )
}
