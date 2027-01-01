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
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderDefinition
import io.github.fpqc.doxa.areReaderAiFeaturesEnabled
import kotlinx.coroutines.CoroutineScope

internal class EpubReaderLookups(
    private val context: Context,
    private val tools: EpubReaderDictionaryToolsState,
    private val scope: CoroutineScope,
) {
    val definition = ReaderDefinition()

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
        definition.lookup(scope, context, word)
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
