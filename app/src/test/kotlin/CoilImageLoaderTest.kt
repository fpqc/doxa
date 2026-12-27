package io.github.fpqc.doxa

import android.Manifest
import android.content.ComponentCallbacks2
import android.graphics.Color
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.imageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.sun.net.httpserver.HttpServer
import io.github.fpqc.doxa.paginatedreader.SvgData
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(application = MyApplication::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoilImageLoaderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 8"><rect width="16" height="8" fill="#ff0000"/></svg>"""

    private suspend fun decode(model: Any, loader: ImageLoader = context.imageLoader): SuccessResult {
        val request = ImageRequest.Builder(context).data(model).size(16, 8).allowHardware(false).build()
        return when (val result = loader.execute(request)) {
            is SuccessResult -> result
            is ErrorResult -> throw AssertionError("Image decode failed", result.throwable)
        }
    }

    @Test fun singletonDecodesRawMathAndSharedReaderSvgModels() = runBlocking {
        for (model in listOf(SvgData(svg), svg.encodeToByteArray())) {
            val bitmap = decode(model).image.toBitmap()
            assertEquals(16, bitmap.width)
            assertEquals(8, bitmap.height)
            assertEquals(Color.RED, bitmap.getPixel(8, 4))
        }
    }

    @Test fun fileReplacementInvalidatesCachedImageAndTrimReleasesIt() = runBlocking {
        val file = File.createTempFile("cover", ".svg", context.cacheDir)
        try {
            file.writeText(svg)
            val first = decode(file)
            assertNotNull(first.memoryCacheKey)
            assertEquals(DataSource.MEMORY_CACHE, decode(file).dataSource)
            file.writeText(svg.replace("#ff0000", "#0000ff"))
            check(file.setLastModified(file.lastModified() + 10_000))
            val second = decode(file)
            assertNotEquals(first.memoryCacheKey, second.memoryCacheKey)
            assertEquals(Color.BLUE, second.image.toBitmap().getPixel(8, 4))
            val cache = requireNotNull(context.imageLoader.memoryCache)
            val key = requireNotNull(second.memoryCacheKey)
            assertNotNull(cache[key])
            context.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            assertNull(cache[key])
        } finally {
            file.delete()
        }
    }

    @Test fun authenticatedCatalogUsesItsOwnCredentialsAndNeverSharesPrivateCovers() = runBlocking {
        // Force the connectivity checker's no-permission fallback on the isolated test device.
        shadowOf(context).denyPermissions(Manifest.permission.ACCESS_NETWORK_STATE)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/cover.svg") { exchange ->
            val body = when (exchange.requestHeaders.getFirst("Authorization")) {
                Credentials.basic("one", "demo") -> svg
                Credentials.basic("two", "demo") -> svg.replace("#ff0000", "#0000ff")
                else -> null
            }
            if (body == null) {
                exchange.responseHeaders.add("WWW-Authenticate", "Basic realm=\"fixture\"")
                exchange.sendResponseHeaders(401, -1)
                exchange.close()
            } else {
                val bytes = body.encodeToByteArray()
                exchange.responseHeaders.add("Content-Type", "image/svg+xml")
                exchange.responseHeaders.add("Cache-Control", "max-age=3600")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:" + server.address.port + "/cover.svg"
            for ((user, expected) in listOf("one" to Color.RED, "two" to Color.BLUE)) {
                val loader = opdsCoverImageLoader(context, user, "demo")
                try {
                    assertNull(loader.diskCache)
                    assertEquals(expected, decode(url, loader).image.toBitmap().getPixel(8, 4))
                } finally {
                    loader.shutdown()
                }
            }
        } finally {
            server.stop(0)
        }
    }
}
