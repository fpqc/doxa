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
#include <jni.h>
#include <string>
#include <woff2/decode.h>

extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_fpqc_doxa_paginatedreader_Woff2Converter_convertWoff2ToTtf(
        JNIEnv *env, jobject, jbyteArray data) {
    if (!data) return nullptr;
    const jsize length = env->GetArrayLength(data);
    if (length == 0) return nullptr;
    jbyte *input = env->GetByteArrayElements(data, nullptr);
    if (!input) return nullptr;

    // totalSfntSize comes from the book. Grow only as the decoder writes,
    // up to the upstream output limit, and return the bytes actually written.
    std::string font;
    bool decoded = false;
    try {
        woff2::WOFF2StringOut out(&font);
        decoded = woff2::ConvertWOFF2ToTTF(
                reinterpret_cast<const uint8_t *>(input), length, &out);
    } catch (...) {
        // C++ exceptions must never cross JNI. FontLoader skips a failed face.
    }
    env->ReleaseByteArrayElements(data, input, JNI_ABORT);
    if (!decoded || font.empty()) return nullptr;

    static_assert(woff2::kDefaultMaxSize <= INT32_MAX, "WOFF2 output must fit in a Java array");
    const auto size = static_cast<jsize>(font.size());
    jbyteArray result = env->NewByteArray(size);
    if (result) {
        env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte *>(font.data()));
    }
    return result;
}
