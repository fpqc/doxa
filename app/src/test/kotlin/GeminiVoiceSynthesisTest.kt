package io.github.fpqc.doxa

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.tts.TtsService.GeminiRestTtsClient
import io.github.fpqc.doxa.tts.patchWavHeader
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@OptIn(UnstableApi::class)
class GeminiVoiceSynthesisTest {
    @get:Rule val temp = TemporaryFolder()
    private val passage = "She said, \"Read on.\"\n第二章"

    private fun synthesize(reply: String, inspect: (Request) -> Unit = {}): GeminiRestTtsClient.Synthesis {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            inspect(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(reply.toResponseBody()).build()
        }.build()
        return GeminiRestTtsClient(http) { error("Unexpected HTTP error $it") }
            .synthesize("fixture-key", "fixture-model", "Aoede", passage)
    }

    private fun parts(items: String) = """{"candidates":[{"content":{"parts":[$items]}}]}"""

    @Test fun selectedVoiceAndTextReachGeminiAndPcmSurvivesWavFinalization() {
        val result = synthesize(parts("""
            {"text":"ignored"},
            {"inlineData":{"mimeType":"audio/L16;codec=pcm;rate=16000","data":"AAABAP//"}}
        """)) { request ->
            assertEquals("POST", request.method)
            assertEquals("/v1beta/models/fixture-model:generateContent", request.url.encodedPath)
            assertEquals("fixture-key", request.url.queryParameter("key"))
            val buffer = Buffer()
            requireNotNull(request.body).writeTo(buffer)
            val json = JSONObject(buffer.readUtf8())
            val part = json.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0)
            assertEquals(passage, part.getString("text"))
            val config = json.getJSONObject("generationConfig")
            assertEquals("AUDIO", config.getJSONArray("responseModalities").getString(0))
            val voice = config.getJSONObject("speechConfig").getJSONObject("voiceConfig")
            assertEquals("Aoede", voice.getJSONObject("prebuiltVoiceConfig").getString("voiceName"))
        }
        assertNull(result.error)
        val wav = requireNotNull(result.wavBytes)
        val file = temp.newFile("speech.wav")
        file.writeBytes(wav)
        patchWavHeader(file, wav.size - 44)
        val bytes = file.readBytes()
        val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(bytes.size - 8, header.getInt(4))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals(1, header.getShort(20).toInt()) // PCM
        assertEquals(1, header.getShort(22).toInt()) // mono
        assertEquals(16000, header.getInt(24))
        assertEquals(32000, header.getInt(28))
        assertEquals(16, header.getShort(34).toInt())
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(6, header.getInt(40))
        assertArrayEquals(byteArrayOf(0, 0, 1, 0, -1, -1), bytes.copyOfRange(44, bytes.size))
    }

    @Test fun missingRateUsesTheDefault24Khz() {
        val result = synthesize(parts("""{"inlineData":{"mimeType":"audio/L16","data":"AAA="}}"""))
        val wav = ByteBuffer.wrap(requireNotNull(result.wavBytes)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(24000, wav.getInt(24))
    }

    @Test fun truncatedJsonDoesNotProduceAudio() {
        val result = synthesize("""{"candidates":[""")
        assertNull(result.wavBytes)
        assertEquals("Bad Gemini TTS response", result.error)
    }

    @Test fun missingOrInvalidAudioDoesNotProduceAWav() {
        for (reply in listOf(
            """{"candidates":[]}""",
            parts("""{"text":"No voice available"}"""),
            parts("""{"inlineData":{"data":""}}"""),
            parts("""{"inlineData":{"data":"A"}}"""),
            parts("""{"inlineData":{"mimeType":"audio/L16","data":"!!!"}}"""), // no decoded bytes
            parts("""{"inlineData":{"mimeType":"audio/L16","data":"AQ=="}}"""), // half a sample
            parts("""{"inlineData":{"mimeType":"image/png","data":"AAA="}}"""),
        )) {
            val result = synthesize(reply)
            assertNull(result.wavBytes)
            assertEquals("No audio generated", result.error)
        }
    }
}
