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
package io.github.fpqc.doxa

import android.app.Application
import android.content.Context
import android.content.ComponentCallbacks2
import android.util.Log
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.cachecontrol.CacheControlCacheStrategy
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.addLastModifiedToFileCacheKey
import coil3.serviceLoaderEnabled
import coil3.svg.SvgDecoder
import io.github.fpqc.doxa.paginatedreader.SvgStringFetcher
import io.github.fpqc.doxa.pdf.PdfBitmapPool
import io.github.fpqc.doxa.pdf.PdfThumbnailCache
import io.github.fpqc.doxa.shared.ui.SharedAndroidMobileEpubTtsFactory
import io.github.fpqc.doxa.shared.ui.installSharedAndroidMobileEpubTtsFactory
import io.github.fpqc.doxa.shared.ui.installSharedAndroidPdfOcrAdapter
import io.github.fpqc.doxa.shared.ui.registerSharedAndroidMobileApplicationContext
import io.github.fpqc.doxa.tts.SharedMobileEpubTtsAdapter
import io.github.fpqc.doxa.pdf.SharedMobilePdfOcrAdapter
import io.github.fpqc.doxa.data.AndroidBackupRestoreCoordinator
import kotlinx.coroutines.launch
import timber.log.Timber // Add this

// Install exactly one network fetcher. Coil 3 otherwise auto-registers a default client
// that ignores HTTP freshness and no-store directives.
@OptIn(ExperimentalCoilApi::class)
internal fun ImageLoader.Builder.doxaImages(
    client: () -> okhttp3.OkHttpClient = { okhttp3.OkHttpClient() }
): ImageLoader.Builder = serviceLoaderEnabled(false).components {
    add(SvgStringFetcher.Factory())
    add(SvgDecoder.Factory())
    add(OkHttpNetworkFetcherFactory(callFactory = client, cacheStrategy = { CacheControlCacheStrategy() }))
}

class MyApplication : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    /**
     * The loader Coil built from [newImageLoader], kept so [onTrimMemory] can drop decoded
     * covers without constructing a second, unused loader just to clear its cache.
     */
    @Volatile
    private var imageLoader: ImageLoader? = null

    // WorkManager auto-init is disabled in the manifest so initialization
    // happens on first use through SafeWorkManager. This only supplies the
    // configuration; it never touches JobScheduler itself.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(UpgradeWorkerFactory())
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.DEBUG else Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()
        CloudStrings.install(this)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                io.github.fpqc.doxa.opds.OpdsRepository(this@MyApplication).catalogStore.migrateIfPresent()
            } catch (_: io.github.fpqc.doxa.opds.CatalogStorageFailure) {
                // Retry and show the failure in OPDS without blocking startup.
                Timber.w("Saved OPDS catalogs could not be protected. Will retry on access.")
            }
        }
        // Keep installation identity out of Android backup and account migration.
        val installation = java.io.File(noBackupFilesDir, "annotation-device-id")
        if (!installation.exists()) {
            val tmp = java.io.File.createTempFile("annotation-", ".tmp", noBackupFilesDir)
            tmp.writeText(java.util.UUID.randomUUID().toString())
            if (!tmp.renameTo(installation)) tmp.delete()
        }
        io.github.fpqc.doxa.shared.AnnotationIds.install(installation.readText())
        registerSharedAndroidMobileApplicationContext(this)
        // Pro installs Play Integrity (debug: debug provider); OSS is a no-op.
        installAppCheck()
        installSharedAndroidMobileEpubTtsFactory(
            SharedAndroidMobileEpubTtsFactory(::SharedMobileEpubTtsAdapter)
        )
        installSharedAndroidPdfOcrAdapter(SharedMobilePdfOcrAdapter)
        AndroidBackupRestoreCoordinator.start(this)
        // The coordinator uses application lifecycle callbacks only; it never
        // retains an Activity.  MainViewModel supplies the signed-in Pro and
        // sync-enabled eligibility once Firebase entitlement is known.
        CloudFolderHeadListenerCoordinator.install(this)
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }

    override fun newImageLoader(context: Context): ImageLoader {
        Timber.d("MyApplication: Creating custom ImageLoader with SvgStringFetcher.")
        return ImageLoader.Builder(context)
            .addLastModifiedToFileCacheKey(true)
            .doxaImages()
            .build()
            .also { imageLoader = it }
    }

    /**
     * Returns the process's largest reclaimable caches before it runs out of room.
     *
     * Android raises memory pressure here while the process is still alive. The library Flow maps
     * every recent_files row inside a Room transaction, and #224 shows that projection failing on a
     * cursor String at 0.037 % free, so the Java-heap part of the fix is dropping the cached
     * `RecentFileItem`/`SharedBookItem` mappings (one full library generation can be pinned there).
     * Coil's cover cache (a quarter of the heap by default), the PDF thumbnail cache and the PDF
     * bitmap pool hold decoded pixels, which are native on API 26+, but still add process pressure
     * and are Java-heap allocations on older devices.
     *
     * On API 34+ the OS only delivers the background levels, so this is headroom for the next
     * projection rather than a rescue for a heap that is already exhausted; see
     * docs/crashlytics-triage.md #224 for the remaining heap-dump work.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when (level) {
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW,
            ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL,
            ComponentCallbacks2.TRIM_MEMORY_BACKGROUND,
            ComponentCallbacks2.TRIM_MEMORY_MODERATE,
            ComponentCallbacks2.TRIM_MEMORY_COMPLETE,
            -> releaseCaches()
        }
    }

    /** Pre-API 14 callback and the belt to [onTrimMemory]'s braces. */
    override fun onLowMemory() {
        super.onLowMemory()
        releaseCaches()
    }

    private fun releaseCaches() {
        AndroidLibraryProjectionAdapter.clearCaches()
        imageLoader?.memoryCache?.clear()
        PdfThumbnailCache.clear()
        PdfBitmapPool.clear()
    }
}
