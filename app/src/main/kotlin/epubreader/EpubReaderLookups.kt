/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.epubreader

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.areReaderAiFeaturesEnabled
import io.github.fpqc.doxa.fetchAiDefinition
import io.github.fpqc.doxa.shared.AiDefinitionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/** A dismissed definition may still receive network callbacks. Only its own
 * collector can see those chunks, even when looking up the same word twice. */
internal class EpubDefinition {
    var word by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var result by mutableStateOf<AiDefinitionResult?>(null)
        private set
    private var pending: Job? = null

    fun dismiss() {
        pending?.cancel()
        pending = null
        word = null
        result = null
        loading = false
    }

    fun start(scope: CoroutineScope, text: String, fetch: suspend ((AiDefinitionResult) -> Unit) -> Unit) {
        dismiss()
        word = text
        loading = true
        pending = scope.launch {
            val answer = StringBuilder()
            channelFlow<AiDefinitionResult> { fetch { trySend(it) } }
                .buffer(Channel.UNLIMITED).collect { part ->
                    currentCoroutineContext().ensureActive()
                    if (result?.error != null) return@collect
                    result = if (part.error != null) part else {
                        answer.append(part.definition.orEmpty())
                        AiDefinitionResult(definition = answer.toString())
                    }
                }
            currentCoroutineContext().ensureActive()
            loading = false
        }
    }
}

internal class EpubReaderLookups(
    private val context: Context,
    private val tools: EpubReaderDictionaryToolsState,
    private val scope: CoroutineScope,
) {
    val definition = EpubDefinition()

    private inline fun external(
        pkg: String?, text: String, missing: () -> String, launch: (Context, String, String) -> Unit,
    ) {
        if (!pkg.isNullOrEmpty()) return launch(context, pkg, text)
        Toast.makeText(context, missing(), Toast.LENGTH_SHORT).show()
        tools.showDictionarySettingsSheet = true
    }

    fun dictionary(word: String) {
        if (!areReaderAiFeaturesEnabled(context) || !tools.useOnlineDictionary) {
            offline(word)
            return
        }
        definition.start(scope, word) { emit ->
            fetchAiDefinition(
                text = word,
                context = context,
                onUpdate = { emit(AiDefinitionResult(definition = it)) },
                onError = { emit(AiDefinitionResult(error = it)) },
                onFinish = {},
            )
        }
    }

    fun offline(word: String, fromPopup: Boolean = false) = external(
        tools.selectedDictPackage, word,
        { if (fromPopup) "Select an offline dictionary first." else context.getString(R.string.toast_select_dictionary_first) },
        ExternalDictionaryHelper::launchDictionary,
    )

    fun translate(text: String) = external(
        tools.selectedTranslatePackage, text,
        { context.getString(R.string.toast_select_translate_first) },
        ExternalDictionaryHelper::launchTranslate,
    )

    fun search(text: String) = external(
        tools.selectedSearchPackage, text,
        { context.getString(R.string.toast_select_search_first) },
        ExternalDictionaryHelper::launchSearch,
    )
}
