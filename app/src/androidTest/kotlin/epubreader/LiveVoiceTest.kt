package io.github.fpqc.doxa.epubreader

import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.*
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.pdf.shareableCacheUri
import io.github.fpqc.doxa.tts.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LiveVoiceTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private fun report(line: String) = instrumentation.sendStatus(2, Bundle().apply { putString("stream", line + "\n") })

    private val server = InstrumentationRegistry.getArguments().getString("liveVoice") == "server"
    private var serverLabel = ""

    private fun voices(): List<String?> {
        val ready = CountDownLatch(1)
        val engine = TextToSpeech(context) { if (it == TextToSpeech.SUCCESS) ready.countDown() }
        try {
            check(ready.await(15, TimeUnit.SECONDS))
            val catalog = engine.voices
            report("engine=${engine.defaultEngine} total=${catalog.size} English=${catalog.count { it.locale.language == "en" }} network=${catalog.count { it.isNetworkConnectionRequired }}")
            if (server) {
                check(engine.defaultEngine == "com.github.jing332.tts_server_android")
                check(engine.defaultVoice?.name == SERVER_DEFAULT_ALIAS)
                val profile = catalog.first { it.name != SERVER_DEFAULT_ALIAS && it.locale == Locale.US && it.isNetworkConnectionRequired }
                serverLabel = deviceVoiceLabel(profile.locale.displayName, deviceVoiceVariant(profile.name, profile.features.orEmpty()),
                    context.getString(R.string.voice_requires_network))
                report("default=${engine.defaultVoice?.name} profile=$serverLabel")
                return listOf(profile.name, null)
            }
            check(engine.defaultEngine == "com.google.android.tts")
            val ids = engine.voices.filter { it.locale == Locale.US && !it.isNetworkConnectionRequired &&
                it.name.endsWith("-local") && "notInstalled" !in it.features.orEmpty()
            }.map { it.name }.sorted()
            report("installed US voices $ids")
            check(ids.size >= 2)
            return ids
        } finally { engine.shutdown() }
    }

    private fun fixture(): File {
        val dir = File(context.cacheDir, "shared_files").apply { mkdirs() }
        val file = File.createTempFile("SpeechSwitch", ".epub", dir)
        ZipInputStream(instrumentation.context.assets.open("epub/reader_test_book.epub")).use { input ->
            ZipOutputStream(file.outputStream()).use { out ->
                out.setComment(file.name)
                while (true) {
                    val entry = input.nextEntry ?: break
                    out.putNextEntry(ZipEntry(entry.name))
                    if (entry.name.endsWith("chapter-01.xhtml")) {
                        val xml = input.readBytes().decodeToString()
                        val passage = "The river follows the old road " +
                            "through the quiet valley past the little stone bridge and the green fields ".repeat(6) +
                            "before reaching the sea."
                        out.write(xml.replace(Regex("<p id=\"opening-paragraph\">.*?</p>"),
                            "<p id=\"opening-paragraph\">$passage</p>").encodeToByteArray())
                    } else input.copyTo(out)
                    out.closeEntry()
                }
            }
        }
        return file
    }

    @Test fun switchDuringSpeechAndPause() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("liveVoice") in listOf("yes", "server"))
        val sync = InstrumentationRegistry.getArguments().getString("pageSync") != "off"
        report("Sync=$sync")
        val names = voices()
        val saved = mapOf(
            "epub_reader_settings" to listOf("read_aloud_sync", "tts_speech_rate"),
            "reader_prefs" to listOf("tts_mode", PREF_NATIVE_TTS_VOICE, "reader_tts_overlay_size", "tts_read_by_paragraph"),
        ).map { (store, keys) ->
            val prefs = context.getSharedPreferences(store, 0)
            prefs to keys.associateWith { prefs.all[it] }
        }
        val file = fixture()
        val id = runBlocking { requireNotNull(FileHasher.calculateSha256 { file.inputStream() }) }
        var scenario: ActivityScenario<MainActivity>? = null
        var controller: TtsController? = null
        try {
            saveReadAloudSync(context, sync)
            saveTtsSpeechRate(context, .8f)
            saveReaderTtsOverlaySize(context, ReaderTtsOverlaySize.LARGE)
            saveNativeVoice(context, names[0])
            context.getSharedPreferences("reader_prefs", 0).edit().putString("tts_mode", "BASE")
                .putBoolean("tts_read_by_paragraph", false).commit()
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                setDataAndType(shareableCacheUri(context, file), "application/epub+zip")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            scenario = ActivityScenario.launch(intent)
            scenario.onActivity { controller = ViewModelProvider(it)[MainViewModel::class.java].ttsController }
            val tts = requireNotNull(controller)
            fun state() = tts.ttsState.value
            fun sample(label: String) = state().also {
                report("$label playing=${it.isPlaying} loading=${it.isLoading} index=${it.currentChunkIndex} cfi=${it.sourceCfi} start=${it.startOffsetInSource} word=${it.currentWordStartOffset} text=${it.currentText?.take(30)} error=${it.errorMessage}")
            }
            fun waitFor(label: String, condition: () -> Boolean) {
                val deadline = android.os.SystemClock.elapsedRealtime() + 30000
                while (!condition() && android.os.SystemClock.elapsedRealtime() < deadline) {
                    ui.waitForIdle()
                    Thread.sleep(50)
                }
                sample(label)
                check(condition()) { label }
            }
            fun button(res: Int) = ui.onAllNodesWithContentDescription(context.getString(res))
            ui.waitUntil(30000) { ui.onAllNodesWithTag("ReaderContainer").fetchSemanticsNodes().isNotEmpty() }
            Thread.sleep(1400)
            if (button(R.string.action_read_aloud).fetchSemanticsNodes().isEmpty())
                ui.onNodeWithTag("ReaderContainer").performTouchInput { click(center) }
            ui.waitUntil(6000) { button(R.string.action_read_aloud).fetchSemanticsNodes().isNotEmpty() }
            button(R.string.action_read_aloud)[0].performClick()
            ui.waitForIdle()
            waitFor("running") { state().isPlaying && state().currentText?.contains("river") == true &&
                (server || state().currentWordStartOffset > state().startOffsetInSource + 8) }
            if (server) Thread.sleep(2200)
            check(loadReadAloudSync(context) == sync)
            val first = sample("before switch")
            fun pick(name: String?) {
                ui.waitUntil(6000) { button(R.string.menu_tts_settings).fetchSemanticsNodes().isNotEmpty() }
                button(R.string.menu_tts_settings)[0].performClick()
                val label = if (name == null) context.getString(R.string.tts_system_default_voice)
                    else if (server) serverLabel
                    else deviceVoiceLabel(Locale.US.displayName, deviceVoiceVariant(name, emptySet()),
                    context.getString(R.string.voice_on_device))
                val list = hasScrollToIndexAction() and hasAnyDescendant(hasContentDescription(context.getString(R.string.tts_play_sample)))
                ui.waitUntil(12000) { ui.onAllNodes(list).fetchSemanticsNodes().isNotEmpty() }
                if (name != null) ui.onAllNodes(list)[0].performScrollToNode(hasText(label))
                ui.onNodeWithText(label).performClick()
                check(loadNativeVoice(context) == name)
                androidx.test.espresso.Espresso.pressBack()
                ui.waitUntil(5000) { ui.onAllNodes(list).fetchSemanticsNodes().isEmpty() }
                ui.waitForIdle()
            }
            fun select(name: String?) {
                ui.runOnIdle {
                    saveNativeVoice(context, name)
                    tts.changeDeviceVoice()
                }
                check(loadNativeVoice(context) == name)
            }
            // Sync holds playback while the controls are open. Exercise the same live
            // controller command with the bars hidden, and the real sheet with Sync off.
            if (sync) select(names[1]) else {
                if (button(R.string.menu_tts_settings).fetchSemanticsNodes().isEmpty())
                    ui.onNodeWithTag("ReaderContainer").performTouchInput { click(center) }
                pick(names[1])
            }
            Thread.sleep(1000)
            waitFor("new voice") { state().isPlaying && (server || state().currentWordStartOffset > first.currentWordStartOffset) }
            val second = sample("before pause")
            check(second.sourceCfi == first.sourceCfi && second.currentChunkIndex == first.currentChunkIndex)
            ui.runOnIdle { tts.pause() }
            waitFor("paused") { !state().isPlaying && !state().isLoading }
            Thread.sleep(600)
            val held = sample("held")
            check(held.currentWordStartOffset >= second.currentWordStartOffset)
            if (button(R.string.menu_tts_settings).fetchSemanticsNodes().isEmpty())
                ui.onNodeWithTag("ReaderContainer").performTouchInput { click(center) }
            pick(names[0])
            if (sync) {
                ui.onNodeWithTag("ReaderContainer").performTouchInput { click(center.copy(y = height * .28f)) }
                ui.waitUntil(5000) { button(R.string.content_desc_play_pause).fetchSemanticsNodes().isEmpty() }
            }
            repeat(40) {
                Thread.sleep(100)
                val now = state()
                check(!now.isPlaying && !now.isLoading && now.currentWordStartOffset == held.currentWordStartOffset &&
                    now.sourceCfi == held.sourceCfi && now.currentChunkIndex == held.currentChunkIndex) { sample("drift"); "pause lost" }
            }
            sample("still paused")
            if (sync) {
                ui.onNodeWithTag("ReaderContainer").performTouchInput { click(center) }
                ui.waitUntil(6000) { button(R.string.content_desc_play_pause).fetchSemanticsNodes().isNotEmpty() }
            }
            button(R.string.content_desc_play_pause)[0].performClick()
            waitFor("resumed") { state().isPlaying && (server || state().currentWordStartOffset > held.currentWordStartOffset) }
            check(state().currentChunkIndex == held.currentChunkIndex && state().sourceCfi == held.sourceCfi)
            check(loadReadAloudSync(context) == sync)
        } finally {
            instrumentation.runOnMainSync { controller?.stop() }
            Thread.sleep(600)
            scenario?.close()
            for ((prefs, values) in saved) {
                val editor = prefs.edit()
                for ((key, value) in values) when (value) {
                    null -> editor.remove(key)
                    is Float -> editor.putFloat(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                }
                check(editor.commit())
                check(values.all { (key, value) -> prefs.all[key] == value })
            }
            runBlocking { AppDatabase.getDatabase(context).recentFileDao().deleteFilePermanently(listOf(id)) }
            file.delete()
        }
    }
}
