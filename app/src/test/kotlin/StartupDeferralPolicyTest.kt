package io.github.fpqc.doxa

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards Track 1 (cold start off Main): heavy startup work must be deferred
 * behind IO dispatchers / post-library delays, never synchronous in init.
 */
class StartupDeferralPolicyTest {

    @Test
    fun `workmanager init stays off init critical path`() {
        val source = readMainViewModelSource()
        val initBody = source.substringAfter("init {").substringBefore("\n    }")
        assertTrue(initBody.contains("viewModelScope.launch(Dispatchers.IO)"))
        assertTrue(initBody.contains("SafeWorkManager.cancelUniqueWork"))
        assertTrue(initBody.contains("SafeWorkManager.pruneWork"))
        // Deferred: the calls must be nested inside a launch block (12-space
        // indent), never directly in init (8-space indent).
        assertFalse(initBody.contains("\n        SafeWorkManager.cancelUniqueWork"))
        assertFalse(initBody.contains("\n        SafeWorkManager.pruneWork"))
    }

    @Test
    fun `retired account services are absent from startup`() {
        val source = readMainViewModelSource()
        for (service in listOf("remoteConfigRepository", "billingClientWrapper", "firestoreRepository", "authRepository")) {
            assertFalse(service, source.contains(service))
        }
    }

    @Test
    fun `folder sync sweep and session restore wait for first paint`() {
        val source = readMainViewModelSource()
        val initBody = source.substringAfter("init {").substringBefore("\n    }")
        assertTrue(initBody.contains("launchPostLibraryReady"))
        assertTrue(initBody.contains("folders.scanOnStartup()"))
        assertTrue(initBody.contains("launchPostLibraryReady { sweepOrphanedCache(appContext, appGraph) }"))
        assertTrue(initBody.contains("restoreReaderSessionIfNeeded()"))
    }

    @Test
    fun `startup gate is exposed for splash`() {
        val source = readMainViewModelSource()
        assertTrue(source.contains("val startupGatePassed"))
        assertTrue(source.contains("libraryStartup.awaitFirstInventory(libraryFlow)"))
    }

    @Test
    fun `activity gates the splash screen on startup readiness`() {
        val source = File("src/main/kotlin/MainActivity.kt")
            .takeIf { it.isFile }
            ?.readText()
            ?: File("app/src/main/kotlin/MainActivity.kt").readText()
        assertTrue(source.contains("setKeepOnScreenCondition { !viewModel.startupGatePassed.value }"))
    }

    @Test
    fun splashTimeoutDoesNotReleaseTheLongerLibraryGate() {
        val source = readMainViewModelSource()
        val deferred = source.substringAfter("private fun launchPostLibraryReady(")
            .substringBefore("\n    }")
        assertFalse(deferred.contains("startupGatePassed"))
        assertFalse(deferred.contains("libraryFlow"))
        assertTrue(deferred.contains("libraryStartup.awaitDelay(delayMillis)"))
        assertTrue(deferred.contains("delayMillis: Long = 2000"))
        assertTrue(source.contains("launchPostLibraryReady(delayMillis = 500) { restoreReaderSessionIfNeeded() }"))
        val splashTimeout = source.substringAfter("delay(3000)").substringBefore("}")
        assertTrue(splashTimeout.contains("_startupGatePassed.value = true"))
        assertFalse(splashTimeout.contains("_libraryReady.value = true"))
    }

    private fun readMainViewModelSource(): String {
        return listOf(
            File("src/main/kotlin/MainViewModel.kt"),
            File("app/src/main/kotlin/MainViewModel.kt")
        ).first { it.isFile }.readText()
    }
}
