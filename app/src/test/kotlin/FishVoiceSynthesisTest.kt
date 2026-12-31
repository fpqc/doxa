package io.github.fpqc.doxa

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.shared.FISH_TTS_MODEL_FREE_ID
import io.github.fpqc.doxa.tts.fishPreviewFileName
import io.github.fpqc.doxa.tts.TtsService
import io.github.fpqc.doxa.tts.fishModelHeaderForTtsModel
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(UnstableApi::class)
class FishVoiceSynthesisTest {
    private val text = "She said, \"Read it again.\"\nΔ"

    private fun synthesize(code: Int, body: ByteArray, inspect: (Request) -> Unit = {}) =
        TtsService.FishRestTtsClient(
            OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                inspect(request)
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(code).message("Fixture").body(body.toResponseBody()).build()
            }.build()
        ).synthesizeViaByok("fixture-key", text, "voice-id", fishModelHeaderForTtsModel(FISH_TTS_MODEL_FREE_ID))

    @Test fun freeModelAndVoiceReachFishAndBinaryAudioIsPreserved() {
        val audio = byteArrayOf(-1, -5, -112, 0, 24)
        val result = synthesize(200, audio) { request ->
            assertEquals("POST", request.method)
            assertEquals("https://api.fish.audio/v1/tts", request.url.toString())
            assertEquals("Bearer fixture-key", request.header("Authorization"))
            assertEquals("s2.1-pro-free", request.header("model"))
            val buffer = Buffer()
            requireNotNull(request.body).writeTo(buffer)
            val payload = JSONObject(buffer.readUtf8())
            assertEquals(text, payload.getString("text"))
            assertEquals("voice-id", payload.getString("reference_id"))
            assertEquals("mp3", payload.getString("format"))
        }
        assertNull(result.error)
        assertArrayEquals(audio, result.audioBytes)
    }

    @Test fun synthesizedPreviewCacheSeparatesModelsVoicesAndText() {
        val free = fishModelHeaderForTtsModel(FISH_TTS_MODEL_FREE_ID)
        val file = fishPreviewFileName(free, "voice-id", text)
        assertEquals(file, fishPreviewFileName(free, "voice-id", text))
        assertNotEquals(file, fishPreviewFileName("s2.1-pro", "voice-id", text))
        assertNotEquals(file, fishPreviewFileName(free, "other", text))
        assertNotEquals(file, fishPreviewFileName(free, "voice-id", "Other sample"))
    }

    @Test fun emptySuccessCannotBecomeACachedClip() {
        val result = synthesize(200, byteArrayOf())
        assertNull(result.audioBytes)
        assertEquals("Empty audio response", result.error)
    }

    @Test fun rejectedKeyReturnsStatusWithoutEchoingProviderDetails() {
        val result = synthesize(401, "private provider details".toByteArray())
        assertNull(result.audioBytes)
        assertEquals("Fish TTS error 401", result.error)
    }

    @Test fun rateLimitPreservesRetryDelayAndProvidesFallbackForEmptyReply() {
        val limited = synthesize(429, """{"error":"RATE_LIMITED","retry_after_seconds":17}""".toByteArray())
        assertNull(limited.audioBytes)
        assertEquals("RATE_LIMITED:17", limited.error)
        assertEquals(17, limited.retryAfterSeconds)
        val empty = synthesize(429, byteArrayOf())
        assertNull(empty.audioBytes)
        assertEquals("RATE_LIMITED:30", empty.error)
        assertEquals(30, empty.retryAfterSeconds)
    }
}
