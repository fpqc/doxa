package io.github.fpqc.doxa.epubreader

import android.app.Application
import io.github.fpqc.doxa.loadBookReplacementPreferences
import io.github.fpqc.doxa.loadTtsReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderWordReplacementRule
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class EpubReplacementRulesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val rule = ReaderWordReplacementRule("1", "oak", "birch")

    @Test fun textSavesPersistButSearchAndLayoutAdvanceTogetherOnClose() {
        val rules = EpubReplacementRules(context, "a")
        val initial = rules.text.value
        val first = initial.withFileRules("a", listOf(rule))
        rules.saveText(first)
        assertEquals(first, loadBookReplacementPreferences(context))
        val last = first.copy(globalRules = listOf(rule.copy(id = "2", from = "elm")))
        rules.saveText(last)
        assertSame(initial, rules.text.value)
        assertEquals(initial.signatureForFile("a"), rules.signature)
        rules.publish()
        assertSame(last, rules.text.value)
        assertEquals(last.signatureForFile("a"), rules.signature)
        rules.publish()
        assertSame(last, rules.text.value)
        val other = EpubReplacementRules(context, "b")
        assertEquals(last.signatureForFile("b"), other.signature)
        assertNotEquals(rules.signature, other.signature)
    }

    @Test fun speechRulesApplyWithoutPublishingAnOpenTextEdit() {
        val rules = EpubReplacementRules(context, "a")
        val initial = rules.text.value
        rules.saveText(initial.withFileRules("a", listOf(rule)))
        val speech = rules.speech.copy(isEnabled = !rules.speech.isEnabled)
        rules.updateSpeech(speech)
        assertEquals(speech, rules.speech)
        assertEquals(speech, loadTtsReplacementPreferences(context))
        assertSame(initial, rules.text.value)
    }
}
