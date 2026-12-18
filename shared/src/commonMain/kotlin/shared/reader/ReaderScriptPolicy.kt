package io.github.fpqc.doxa.shared.reader

import kotlin.uuid.Uuid

// Insert before any publication markup, including styles. The Android chapter
// view installs its own helpers via evaluateJavascript and needs no script tags.
private const val POLICY_START = """<meta http-equiv="Content-Security-Policy" content="script-src """
private const val POLICY_END = """; script-src-attr 'none'; object-src 'none'; frame-src 'none'; worker-src 'none'; base-uri 'none'; form-action 'none'">"""
const val READER_NO_SCRIPT_META = POLICY_START + "'none'" + POLICY_END

/** Only the shared renderer embeds its own script tags. Authorize those at
 * construction time, never by scanning a document that already contains a book. */
@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
internal class ReaderScriptPolicy {
    private val nonce = Uuid.random().toHexString()
    val meta = POLICY_START + "'nonce-$nonce'" + POLICY_END

    fun trustedReaderCode(script: String): String =
        script.replace("<script>", """<script nonce="$nonce">""")
}
