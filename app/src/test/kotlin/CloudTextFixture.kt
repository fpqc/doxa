package io.github.fpqc.doxa

import kotlinx.coroutines.*

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// JVM tests have no merged Android resources. Load the actual English labels,
// including the diagnostic table, without starting the full Android application.
abstract class CloudTextFixture {
    init {
        CloudStrings.current = english
    }

    private companion object {
        val english by lazy {
            val values = File("src/main/res/values")
            val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            fun id(name: String) = R.string::class.java.getField(name).getInt(null)
            fun decode(text: String) = text.removeSurrounding("\"")
                .replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"").replace("\\\\", "\\")
            val labels = buildMap {
                for (file in values.listFiles().orEmpty().filter { it.name.startsWith("cloud_") && it.extension == "xml" }) {
                    val items = parser.parse(file).getElementsByTagName("string")
                    for (i in 0 until items.length) {
                        val item = items.item(i)
                        put(id(item.attributes.getNamedItem("name").nodeValue), decode(item.textContent))
                    }
                }
                put(R.string.settings_hub_section_storage, "Storage")
            }
            CloudStrings({ key, args ->
                val value = labels.getValue(key)
                if (args.isEmpty()) value else String.format(Locale.US, value, *args)
            }) {
                val items = parser.parse(File(values, "cloud_transport.xml")).getElementsByTagName("item")
                val entries = (0 until items.length).map { decode(items.item(it).textContent) }
                val half = entries.size / 2
                check(entries.size % 2 == 0)
                entries.take(half).zip(entries.drop(half).map { id(it.removePrefix("@string/")) }).toMap()
            }
        }
    }
}

class CloudStringsTest : CloudTextFixture() {
    @Test fun onlyKnownDiagnosticsAreTranslated() {
        val processor = cloudDiagnostic("Unsupported helper architecture: sparc")
        assertTrue(processor.contains("sparc") && processor.contains("personal SFTP"))
        assertTrue(cloudDiagnostic("Choose an RSA or P-256 setup key.").contains("setup credential"))
        assertEquals("Other result", cloudDiagnostic("Other result"))
    }
}

// Profile connections collect shelf changes for their entire lifetime. Await the
// startup loads, then wait only for work started by the operation under test.
internal suspend fun CoroutineScope.afterLibraryStartup(): suspend () -> Unit {
    val parent = coroutineContext.job
    val initial = parent.children.toList()
    withTimeout(10000) { initial.filterIsInstance<Deferred<*>>().awaitAll() }
    return {
        withTimeout(15000) {
            while (true) {
                val work = parent.children.filterNot { it in initial }.toList()
                if (work.isEmpty()) break
                work.joinAll()
            }
        }
    }
}
