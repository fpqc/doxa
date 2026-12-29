package io.github.fpqc.doxa

import android.app.Application
import androidx.annotation.StringRes

// Non-Compose callbacks (including worker threads) have no Activity. Keep only
// the Application and resolve against its current configuration on each lookup.
internal class CloudStrings(
    val text: (Int, Array<out Any?>) -> String,
    diagnostics: () -> Map<String, Int>,
) {
    companion object {
        lateinit var current: CloudStrings

        fun install(app: Application) {
            current = CloudStrings(
                text = { id, args -> if (args.isEmpty()) app.getString(id) else app.safeGetString(id, *args) },
                diagnostics = { transportMessages(app) },
            )
        }

        private fun transportMessages(app: Application): Map<String, Int> {
            val source = app.resources.getStringArray(R.array.cloud_transport_messages)
            val labels = app.resources.obtainTypedArray(R.array.cloud_transport_labels)
            return try {
                check(source.size == labels.length())
                source.indices.associate { source[it] to labels.getResourceId(it, 0) }
            } finally {
                labels.recycle()
            }
        }
    }

    // The JVM transport has no Android resources. Preserve its diagnostics for
    // control flow and translate known messages only at the presentation boundary.
    private val messages by lazy(diagnostics)

    private val templates by lazy {
        val variable = Regex("""%[12][$]s""")
        messages.filterKeys { variable.containsMatchIn(it) }.map { (text, id) ->
            Regex(text.split(variable).joinToString("(.+?)") { Regex.escape(it) }) to id
        }
    }

    fun diagnostic(value: String): String {
        messages[value]?.let { return text(it, emptyArray()) }
        for ((pattern, id) in templates) {
            val match = pattern.matchEntire(value) ?: continue
            return text(id, match.groupValues.drop(1).toTypedArray())
        }
        return value
    }
}

internal fun cloudDiagnostic(value: String): String = CloudStrings.current.diagnostic(value)

internal fun cloudText(@StringRes id: Int, vararg args: Any?): String =
    CloudStrings.current.text(id, args)
