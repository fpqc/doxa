package io.github.fpqc.doxa

import android.content.Context
import io.github.fpqc.doxa.shared.ui.SharedStringResolver

/**
 * Android's side of the shared string boundary.
 *
 * Shared UI resolves its copy through `readerString("tts_settings", "Text-to-Speech Settings")`, where
 * where the key names an Android string resource. The resolver uses the active locale.
 *
 * This is the key-based sibling of the literal lookup `SettingsScreen` installs for
 * `SharedSettingsHub`'s model-owned English labels, and it reuses the same
 * `resources.getIdentifier` lookup as `SharedText.resolveAndroidText`.
 */
fun androidSharedStringResolver(context: Context): SharedStringResolver {
    val resources = context.resources
    val packageName = context.packageName
    return SharedStringResolver(
        resolve = { name ->
            val id = resources.getIdentifier(name, "string", packageName)
            if (id == 0) null else runCatching { resources.getString(id) }.getOrNull()
        },
        resolveQuantity = { name, quantity ->
            val id = resources.getIdentifier(name, "plurals", packageName)
            // The raw template for this quantity, not a formatted string: the resolver applies
            // the call site's own arguments afterwards, exactly like the iOS catalog does.
            if (id == 0) null
            else runCatching { resources.getQuantityText(id, quantity).toString() }.getOrNull()
        },
    )
}
