package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.opds.OpdsRepository
import io.github.fpqc.doxa.shared.opds.*
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.MessageDigest
import java.util.UUID

private class OpdsAccessDenied(val code: Int, val url: HttpUrl) : SecurityException()

/** Each request starts from scratch. Redirects never inherit an Authorization header. */
internal class AdditionalSource(val catalog:OpdsCatalog,private val http:OkHttpClient=transport) {
    companion object {
        private val transport=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    }
    private val root=catalog.url.toHttpUrl()
    init { require(root.isHttps) }
    fun request(url:HttpUrl):Request {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        val request=Request.Builder().url(url)
        val user=catalog.username
        if(!user.isNullOrEmpty() && url.host==root.host && url.port==root.port)
            request.header("Authorization",Credentials.basic(user,catalog.password.orEmpty()))
        return request.build()
    }
    fun <T> get(link:String,consume:(Response)->T):T {
        var url=link.toHttpUrl()
        repeat(5) {
            http.newCall(request(url)).execute().use { response ->
                if(response.isRedirect) url=requireNotNull(url.resolve(requireNotNull(response.header("Location"))))
                else {
                    if (response.code in setOf(401, 403)) throw OpdsAccessDenied(response.code, url)
                    require(response.code==200)
                    return consume(response)
                }
            }
        }
        error("Redirect limit")
    }
    private fun document(link:String)=get(link) {
        val source=requireNotNull(it.body).source()
        require(!source.request(4L*1024*1024+1))
        source.readUtf8() to it.request.url.toString()
    }
    suspend fun search(query:String):List<OpdsEntry> {
        val parser=SharedOpdsParser()
        fun feed(link:String)=document(link).let { (text,url)->parser.parse(text,url) }
        val rootFeed=feed(catalog.url)
        val search=rootFeed.searchUrl ?: return rootFeed.entries.filter { entry->
            entry.title.contains(query,true) || entry.authors.any { it.name.contains(query,true) }
        }
        val link=SharedOpdsSearch.buildSearchUrl(search, query, catalog.url) {
            document(it).let { (text,url)->parser.extractOpenSearchTemplate(text,url) }
        }
        return feed(link).entries
    }
}

internal suspend fun PrimaryLibrary.acquire(source:AdditionalSource,book:OpdsEntry,link:OpdsAcquisition) {
    val type=ANDROID_READABLE_FILE_TYPES.first { it.name==link.formatName }
    val file=BookImporter(context).createBookFile(UUID.randomUUID().toString()+"."+type.name.lowercase())
    var keep=false
    val job=currentCoroutineContext().job
    try {
        val md=MessageDigest.getInstance("SHA-256")
        source.get(link.url) { response ->
            val body=requireNotNull(response.body)
            require(body.contentType()?.let { it.subtype!="html" || type.name=="HTML" }!=false)
            val downloading = cloudText(R.string.cl_lib_downloading)
            val input=body.byteStream()
            file.outputStream().use { out ->
                val block=ByteArray(65536)
                var length=0L
                while(true) {
                    job.ensureActive()
                    val n=input.read(block)
                    if(n<0) break
                    length+=n
                    require(length<=2L*1024*1024*1024)
                    md.update(block,0,n)
                    out.write(block,0,n)
                    status=TransferStatus(book.title,downloading,length,body.contentLength())
                }
                require(length>0)
                out.fd.sync()
            }
        }
        val hash=md.digest().joinToString("") { "%02x".format(it) }
        val id=index?.books?.get(hash)?.let(::localId) ?: hash
        val row=RecentFileItem(id,file.toUri().toString(),type,SharedOpdsDownloadNamer.cleanFileName(book.title,type.name.lowercase()),
            System.currentTimeMillis(),title=book.title,author=book.authors.joinToString { it.name },isAvailable=true,
            fileSize=file.length(),fileContentModifiedTimestamp=file.lastModified())
        withContext(NonCancellable) {
            keep=id in store.insertDownloads(listOf(row))
            if(keep && hash !in index?.books.orEmpty()) added(listOf(id),true)
            else ui.message=if(hash in index?.books.orEmpty()) cloudText(R.string.cl_lib_already_in_cloud_library) else cloudText(R.string.library_already_local)
        }
    } finally { if(!keep) file.delete() }
}

@Composable
internal fun AdditionalSearch(client:PrimaryLibrary,query:String) {
    var sources by remember(query) { mutableStateOf<List<OpdsCatalog>?>(null) }
    var request by remember(query) { mutableIntStateOf(0) }
    var error by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query, request) {
        if (request == 0) return@LaunchedEffect
        sources = null
        error = false
        try {
            sources = withContext(Dispatchers.IO) { OpdsRepository(client.context).getCatalogs() }
        } catch (_: io.github.fpqc.doxa.opds.CatalogStorageFailure) {
            error = true
        }
    }
    Column {
        TextButton({ request++ }) { Text(stringResource(R.string.library_search_sources)) }
        if (error) Text(stringResource(R.string.opds_catalog_locked))
        if(sources?.isEmpty()==true) Text(stringResource(R.string.library_no_sources))
        for(catalog in sources.orEmpty()) key(catalog.id,query) {
            var status by remember { mutableIntStateOf(R.string.library_searching) }
            var matches by remember { mutableStateOf<List<OpdsEntry>>(emptyList()) }
            var failed by remember { mutableStateOf(false) }
            var attempt by remember { mutableIntStateOf(0) }
            LaunchedEffect(attempt) {
                status=R.string.library_searching
                failed = false
                try {
                    matches=withContext(Dispatchers.IO) { AdditionalSource(catalog).search(query).take(50) }
                    status=if(matches.isEmpty()) R.string.desktop_no_matches else 0
                } catch(e:CancellationException) { throw e }
                catch (e: OpdsAccessDenied) {
                    failed = true
                    status = OpdsRepository.accessError(e.code, e.url)
                } catch (_: Exception) {
                    failed = true
                    status = R.string.cl_lib_unavailable
                }
            }
            Text(if (status == 0) catalog.title else catalog.title + " · " + stringResource(status))
            if (failed) TextButton({ attempt++ }) { Text(stringResource(R.string.cl_lib_retry)) }
            for(entry in matches) for(link in entry.acquisitions.filter { a->ANDROID_READABLE_FILE_TYPES.any { it.name==a.formatName } })
                TextButton({ client.downloadSource(catalog,entry,link) }) { Text(catalog.title+" · "+entry.title+" · "+link.formatName) }
        }
    }
}
