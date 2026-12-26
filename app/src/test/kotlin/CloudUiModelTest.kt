package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.BookMetadataEdit
import io.github.fpqc.doxa.shared.opds.OpdsCatalog
import io.github.fpqc.doxa.cloudlibrary.RemoteBook
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class CloudUiModelTest {
    private val source=OpdsCatalog("one","Test","https://one.invalid/",username="reader",password="test")
    @Test fun basicNeverFollowsACrossOriginRedirectOrAcquisition() {
        val calls=mutableListOf<Request>()
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            val request=chain.request()
            calls.add(request)
            Response.Builder().protocol(Protocol.HTTP_1_1).request(request)
                .code(if(calls.size==1) 302 else 200).message("Test")
                .header("Location","https://two.invalid/file").body("bytes".toResponseBody()).build()
        }.build()
        val client=AdditionalSource(source,http)
        assertEquals("bytes",client.get(source.url) { requireNotNull(it.body).string() })
        assertEquals(Credentials.basic("reader","test"),calls.first().header("Authorization"))
        assertNull(calls.last().header("Authorization"))
        assertNull(client.request("https://one.invalid:444/file".toHttpUrl()).header("Authorization"))
        assertNull(AdditionalSource(source.copy(username=null)).request(source.url.toHttpUrl()).header("Authorization"))
        assertTrue(runCatching { client.request("http://one.invalid/file".toHttpUrl()) }.isFailure)
    }
    @Test fun authFailureIsIsolated() {
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request()).code(401)
                .message("Test").body("".toResponseBody()).build()
        }.build()
        assertTrue(runCatching { AdditionalSource(source,http).get(source.url) { } }.exceptionOrNull() is SecurityException)
    }
    @Test fun metadataAndCachedRows() {
        val edit=BookMetadataEdit("Test","Author","Series",2.0,"Description")
        assertEquals(edit,edit.fields().editable())
        val item=RemoteBook("a".repeat(64),"file.epub","Test",null,"EPUB",1)
        val cache=SftpCatalog(books=mapOf("id" to item),covers=mapOf("id" to "thumbnail"))
        val row=cache.merge(emptyList()).single()
        assertEquals("thumbnail",row.coverImagePath)
        assertTrue(cache.copy(hidden=setOf("id")).merge(listOf(row)).isEmpty())
        assertTrue(cache.copy(hidden=setOf("id")).merge(emptyList()).isEmpty())
    }
}
