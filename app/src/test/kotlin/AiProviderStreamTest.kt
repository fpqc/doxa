package io.github.fpqc.doxa

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.tts.TtsService
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class AiProviderStreamTest {
    private fun response(text: String) = object : HttpURLConnection(URL("https://example.invalid")) {
        override fun getInputStream() = text.byteInputStream()
        override fun connect() = error("No network in a stream fixture")
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    @Test fun groqAcceptsBothDataPrefixesAndIgnoresNullDeltas() {
        val data = """
            : keepalive
            data:{"choices":[{"delta":{"content":null}}]}
            data: {"choices":[{"delta":{"content":"<th"}}]}
            data:{"choices":[{"delta":{"content":"ink>internal</thi"}}]}
            data: {"choices":[{"delta":{"content":"nk>Answer."}}]}
            data:[DONE]
            data:{"error":{"code":429}}
        """.trimIndent()
        val visible = StringBuilder()
        assertEquals(AiStreamResult.SUCCESS, streamGroqAiResponse(response(data)) { visible.append(it) })
        assertEquals("Answer.", visible.toString())
    }

    @Test fun groqDoesNotTreatAnErrorAfterPartialTextAsSuccess() {
        val data = """
            data: {"choices":[{"delta":{"content":"A partial result"}}]}
            data: {"error":{"code":"rate_limit_exceeded","message":"private"}}
        """.trimIndent()
        val visible = StringBuilder()
        assertEquals(AiStreamResult.LIMITED, streamGroqAiResponse(response(data)) { visible.append(it) })
        assertEquals("A partial ", visible.toString())
    }

    @Test fun geminiBracesQuotesAndBackslashesInTextDoNotCorruptFollowingParts() {
        val content = "A \"quoted\" } and a backslash \\"
        val data = """
            [{"candidates":[{"content":{"parts":[
                {"thought":true,"text":"internal"},
                {"text":${JSONObject.quote(content)}},{"text":" end"}
            ]}}]},
            {"candidates":[{"content":{"parts":[{"text":"!"}]}}]}]
        """.trimIndent()
        val visible = StringBuilder()
        assertEquals(AiStreamResult.SUCCESS, streamGeminiAiResponse(response(data)) { visible.append(it) })
        assertEquals("$content end!", visible.toString())
    }

    @Test fun geminiDistinguishesTruncationSafetyAndQuotaFromEmptyResults() {
        fun parse(data: String) = streamGeminiAiResponse(response(data)) { error("unexpected output") }
        assertEquals(AiStreamResult.INTERRUPTED, parse("""[{"candidates":["""))
        assertEquals(AiStreamResult.SAFETY, parse("""[{"candidates":[{"finishReason":"SAFETY"}]}]"""))
        assertEquals(AiStreamResult.LIMITED, parse("""[{"error":{"code":429}}]"""))
        assertEquals(AiStreamResult.EMPTY, parse("[]"))
    }

    @OptIn(UnstableApi::class)
    @Test fun geminiSpeechReportsAnActionableQuotaErrorWithoutEchoingProviderText() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(429).message("rate limit").body("private".toResponseBody()).build()
        }.build()
        val result = TtsService.GeminiRestTtsClient(client) { code ->
            assertEquals(429, code)
            "Check quota or retry later"
        }
            .synthesize("fixture", "fixture", "fixture", "fixture")
        assertNull(result.wavBytes)
        assertEquals("Check quota or retry later", result.error)
    }
}
