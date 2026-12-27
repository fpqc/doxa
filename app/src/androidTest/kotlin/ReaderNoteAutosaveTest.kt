package io.github.fpqc.doxa

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.shared.ui.SharedReaderNoteAutosave
import io.github.fpqc.doxa.shared.ui.rememberReaderNoteAutosave
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReaderNoteAutosaveTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun switchingTargetsAndLeavingTheEditorFlushEachDraftToItsOwnLatestCallback() {
        val target = mutableStateOf<String?>("A")
        val revision = mutableStateOf(1)
        val commits = mutableListOf<String>()
        lateinit var writer: SharedReaderNoteAutosave
        compose.setContent {
            val id = target.value
            val version = revision.value
            if (id != null) {
                val current = rememberReaderNoteAutosave(id, "") { commits += "$id-$version:$it" }
                SideEffect { writer = current }
            }
        }
        compose.runOnIdle {
            writer.onTextChanged("first")
            revision.value = 2
        }
        compose.runOnIdle { target.value = "B" }
        compose.runOnIdle {
            assertEquals(listOf("A-2:first"), commits)
            writer.onTextChanged("second")
            target.value = null
        }
        compose.runOnIdle {
            assertEquals(listOf("A-2:first", "B-2:second"), commits)
            target.value = "C"
        }
        compose.runOnIdle {
            writer.onTextChanged("deleted")
            writer.discard()
            target.value = null
        }
        compose.runOnIdle { assertEquals(listOf("A-2:first", "B-2:second"), commits) }
    }
}
