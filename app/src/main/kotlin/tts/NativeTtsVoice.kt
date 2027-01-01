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
package io.github.fpqc.doxa.tts

import android.speech.tts.Voice
import java.util.Locale

internal fun resolveNativeTtsVoiceForBuild(
    preferredVoiceName: String?,
    defaultVoice: Voice?,
    availableVoices: Collection<Voice>?,
    defaultLocale: Locale,
    isOfflineBuild: Boolean
): Voice? {
    val voices = availableVoices.orEmpty()
    val preferredVoice = preferredVoiceName
        ?.takeIf { it.isNotBlank() }
        ?.let { name -> voices.firstOrNull { it.name == name } }

    if (preferredVoice != null && (!isOfflineBuild || !preferredVoice.isNetworkConnectionRequired)) {
        return preferredVoice
    }

    val localeOfflineVoice = voices.firstOrNull { voice ->
        voice.locale == defaultLocale && !voice.isNetworkConnectionRequired
    }
    val anyOfflineVoice = voices.firstOrNull { voice -> !voice.isNetworkConnectionRequired }

    return if (isOfflineBuild) {
        localeOfflineVoice
            ?: anyOfflineVoice
            ?: defaultVoice?.takeUnless { it.isNetworkConnectionRequired }
    } else {
        defaultVoice
            ?: localeOfflineVoice
            ?: voices.firstOrNull { voice -> voice.locale == defaultLocale }
    }
}

internal fun shouldResolveNativeTtsVoice(
    preferredVoiceName: String?,
    isOfflineBuild: Boolean
): Boolean {
    return isOfflineBuild || !preferredVoiceName.isNullOrBlank()
}
