package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.data.*
import kotlinx.coroutines.*
import org.junit.*
import java.io.File
import java.security.MessageDigest

/** Keep instrumentation data out of the installed reader's files, settings and database. */
private class FixtureContext(base:Context) : android.content.ContextWrapper(base), java.io.Closeable {
    private val dir=java.nio.file.Files.createTempDirectory(base.cacheDir.toPath(),"stage4-").toFile()
    private val names=mutableSetOf<String>()
    @Volatile var networkChecksLeft=Int.MAX_VALUE
    override fun getSystemService(name:String):Any? {
        // Fail the second connectivity lookup, inside automatic read-back. Never touch the radio.
        if(name==Context.CONNECTIVITY_SERVICE && networkChecksLeft!=Int.MAX_VALUE && networkChecksLeft-- <= 0)
            return null
        return super.getSystemService(name)
    }
    private fun child(name:String)=File(dir,name).apply { check(isDirectory || mkdir() || isDirectory) }
    override fun getFilesDir()=child("files")
    override fun getNoBackupFilesDir()=child("no-backup")
    override fun getCacheDir()=child("cache")
    override fun getApplicationContext():Context=this
    @Synchronized override fun getSharedPreferences(name:String,mode:Int):android.content.SharedPreferences {
        check(name.matches(Regex("[A-Za-z0-9_.-]+")))
        val scoped=dir.name+"-"+name
        names.add(scoped)
        return baseContext.getSharedPreferences(scoped,mode)
    }
    @Synchronized override fun close() {
        names.forEach { baseContext.deleteSharedPreferences(it) }
        check(dir.deleteRecursively())
    }
}

/** Opt-in via the shared queue's transient reverse port. Never use the reader's actual library. */
class CloudStageFourTest {
    @get:Rule val compose = createComposeRule()

    @Test fun instantDownloadStillSweepsBeforeTheCheck() {
        val complete = TransferView("fast","Fast",false,TransferStep.COMPLETE,"Verified",1f)
        var reduced = false
        compose.mainClock.autoAdvance = false
        try {
            compose.setContent {
                reduced = io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy().reduceMotion
                MaterialTheme { TransferBadge(complete, Modifier) {} }
            }
            val ring = compose.onNodeWithTag("TransferRing_fast", useUnmergedTree = true)
            compose.mainClock.advanceTimeBy(1100)
            if (!reduced) {
                val progress = ring.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
                check(progress.current in 0.40f..0.55f) { progress.current }
            }
            compose.mainClock.advanceTimeBy(1450)
            ring.assertDoesNotExist()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun transferSheet() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val context = FixtureContext(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val ui = LibrarySftp(context, RecentFilesRepository(context, db), scope) {}
            val item = RecentFileItem("upload", null, FileType.TXT, "Novel", 1)
            val transfers = ui.transfers
            compose.setContent {
                MaterialTheme {
                    CompositionLocalProvider(LocalSftp provides ui) {
                        if (ui.setup) SftpDialogs(ui)
                        Column {
                            CloudLibraryButton()
                            LibraryTransferControl(item, false)
                            LibraryTransferControl(item.copy(bookId = "cached"), false, transfer = LibraryTransfer.DOWNLOADED)
                            LibraryTransferControl(item.copy(bookId = "remote", isAvailable = false), false)
                        }
                    }
                }
            }
            compose.onNodeWithTag("Transfer_upload").assertDoesNotExist()
            compose.onNodeWithContentDescription("Downloaded").assertDoesNotExist()
            compose.onNodeWithTag("Transfer_remote").assertExists()
            compose.runOnIdle {
                ui.setup = true
            }
            compose.onNodeWithText("SSH key").performScrollTo().performClick()
            compose.onNodeWithText("Host").assertExists()
            compose.onNodeWithText("Passphrase (optional)").assertExists()
            compose.onNodeWithText("Choose private key").assertExists()
            compose.onNodeWithText("Check server").assertExists()
            compose.onNodeWithText("Cancel").performClick()
            compose.runOnIdle {
                transfers.start("upload", "Novel", Work.UPLOAD)
                transfers.report(TransferStatus("Novel", "Uploading", 51, 100))
                transfers.rows["queued"] = TransferView("queued", "Waiting book", false)
            }
            compose.onNodeWithTag("TransferRing_upload", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("Transfer_upload").performClick()
            compose.onNodeWithText("Transfers").assertIsDisplayed()
            compose.onNodeWithText("Waiting to download").assertIsDisplayed()
            compose.onNodeWithContentDescription("Cancel transfer").assertExists()
            compose.onNodeWithText("Cloud Library settings").performClick()
            compose.onNodeWithText("SSH").assertExists()
        } finally {
            scope.cancel()
            db.close()
            context.close()
        }
    }

    @Test fun libraryDetails() {
        val args = InstrumentationRegistry.getArguments()
        Assume.assumeTrue(args.containsKey("fixturePort"))
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName == "io.github.fpqc.doxa.libre.debug")
        val token=requireNotNull(args.getString("token"))
        check(token.matches(Regex("[a-f0-9]{32}")))
        val key = File(app.cacheDir, "stage4-$token.key")
        val credentials = key.readBytes()
        check(key.delete())
        val context=FixtureContext(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val sftp = args.getString("sftp") == "true"
        val auto = args.getString("auto") == "true"
        val lostWifi = args.getString("lostWifi") == "true"
        val writable = args.getString("writable") == "true"
        val store = RecentFilesRepository(context, db)
        val ui = LibrarySftp(context, store, scope) {}
        val client = ui.client
        try {
            val target = SftpDestination("127.0.0.1", args.getString("fixturePort")!!.toInt(),
                args.getString("account")!!, "/fixture", args.getString("pin")!!)
            runBlocking {
                val mode = if (sftp) Mode.SFTP else Mode.RESTRICTED
                val id = args.getString("library")!!
                ui.remote.prepare(target.client("", credentials), mode, id, null)
                val proposal = requireNotNull(ui.remote.proposal)
                check(proposal.warning == sftp)
                ui.remote.approve(proposal, sftp)
                val binding = proposal.binding
                val vault = CloudVault(context)
                try {
                    val keyPair = com.jcraft.jsch.KeyPair.load(com.jcraft.jsch.JSch(), credentials, null)
                    val locked = java.io.ByteArrayOutputStream().also {
                        keyPair.writePrivateKey(it, "test-import".encodeToByteArray())
                    }.toByteArray()
                    keyPair.dispose()
                    credentials.fill(0)
                    val imported = requireNotNull(io.github.fpqc.doxa.cloudlibrary.importSshIdentity(locked, "test-import"))
                    vault.save(binding, imported)
                    check(runCatching { CloudVault(context).save(binding, imported) }.isFailure)
                    locked.fill(0)
                    ui.remote.disconnect()
                    val fresh = CloudVault(context)
                    check(fresh.saved)
                    check(runCatching { fresh.read(binding.copy(port = 1234)) }.isFailure)
                    if (writable && !sftp && args.getString("damage") != "true" && args.getString("cancel") != "true") {
                        val restarted = LibrarySftp(context, store, scope) {}
                        restarted.onLibraryShown()
                        withTimeout(30_000) { while (restarted.busy) delay(20) }
                        check(restarted.connected && restarted.message == null) { restarted.reconnectError.orEmpty() }
                        withTimeout(30_000) { while (restarted.client.working) delay(20) }
                        // Simulate a cached provider whose underlying connection died during idle.
                        val stale = restarted.client.remote
                        stale.close()
                        restarted.client.pullInventory()
                        withTimeout(30_000) {
                            while (restarted.remote.provider == null || restarted.remote.provider === stale ||
                                restarted.busy || restarted.client.working || !restarted.client.liveCatalog) delay(20)
                        }
                        check(restarted.message == null && restarted.connected)
                        restarted.disconnect()
                        withTimeout(30_000) { while (restarted.busy) delay(20) }
                        check(!restarted.connected && restarted.remote.state?.binding == binding && CloudVault(context).saved)
                        restarted.configureWithSavedKey(mode, null)
                        withTimeout(30_000) { while (restarted.busy) delay(20) }
                        check(restarted.remote.proposal == null && restarted.remote.state?.binding == binding)
                        withTimeout(30_000) { while (restarted.busy || restarted.client.working) delay(20) }
                        check(restarted.connected && CloudVault(context).saved)
                        restarted.remote.disconnect()
                    }
                    ui.remote.prepare(fresh.read(binding), mode, binding.libraryId, null)
                    ui.remote.approve(requireNotNull(ui.remote.proposal), false)
                } finally {
                    vault.clear()
                }
                check(!CloudVault(context).saved)
                check(runCatching { vault.read(binding) }.isFailure)
            }
            check(client.remote.readOnly != writable && ui.remote.proposal == null)
            val selection=mutableStateOf<RecentFileItem?>(null)
            val removing=mutableStateOf<RecentFileItem?>(null)
            val closed=mutableListOf<String>()
            compose.setContent {
                MaterialTheme {
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomCenter) {
                        val row=selection.value
                        if(row==null) Column(Modifier.verticalScroll(rememberScrollState())) { CloudOptions(client) }
                        else CompositionLocalProvider(LocalSftp provides ui) {
                            LibrarySelectionSheet(
                                selected=listOf(row), shelves=emptyList(), marks=emptyMap(),
                                onFinish={ _,_ -> }, onShelf={}, onSelectAll={}, onPin={}, onAddToShelf={}, onTag={},
                                onInfo=null,onSave=null,onShare=null,onExportAnnotations=null,inShelf=false,
                                onDelete={ selection.value=null;client.remove(listOf(row),true) }
                            )
                        }
                    }
                    removing.value?.let { book ->
                        CloseDownloadsDialog(listOf(book), setOf(book.bookId, "unrelated"),
                            { removing.value = null }, { closed.add(it) }) {
                            check(closed == listOf(book.bookId))
                            client.remove(it, false)
                        }
                    }
                    CloudDialogs(client)
                }
            }
            fun click(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
            fun completed(prefix: String) {
                compose.waitUntil(60_000) { ui.message != null && !client.working }
                compose.runOnIdle {
                    val message = requireNotNull(ui.message)
                    check(message.startsWith(prefix)) { message }
                    ui.message = null
                }
            }
            if(args.getString("cancel")=="true") {
                val revision=client.remote.cleanRevision()
                click("Verify library")
                compose.onNodeWithText("Data charges may apply",substring=true).assertExists()
                compose.onNodeWithText("Verify").performClick()
                compose.waitUntil(45_000) { client.status?.phase=="Verifying" }
                compose.onNodeWithText("Cancel").performClick()
                completed("Verification cancelled. Checked 0 of 1")
                check(client.remote.cleanRevision()==revision)
                runBlocking { ui.remote.forget() }
                return
            }
            if (args.getString("damage")=="true") {
                check(writable)
                val src=File(context.cacheDir,"verified.txt").apply { writeText("synthetic".repeat(103)) }
                val h=MessageDigest.getInstance("SHA-256").digest(src.readBytes()).joinToString("") { "%02x".format(it) }
                val row=RecentFileItem(h,android.net.Uri.fromFile(src).toString(),FileType.TXT,
                    src.name,1,title="Verified copy",fileSize=src.length())
                runBlocking { check(h in store.insertDownloads(listOf(row))) }
                click("Rebuild catalog")
                completed("Catalog rebuild incomplete")
                if(sftp) {
                    compose.onNodeWithText("Check books").performClick()
                    completed("Catalog rebuild incomplete")
                }
                check(client.index==null)
                val damaged=requireNotNull(client.diagnostics).recoverable.getValue(h)
                val before=client.remote.cleanRevision()
                repeat(2) { attempt ->
                    click("Recover as a new book")
                    compose.waitUntil(45_000) { client.recovery!=null && !client.working }
                    if(attempt==0) {
                        compose.onNodeWithText("Cancel").performClick()
                        check(client.remote.cleanRevision()==before)
                    } else {
                        compose.onNode(hasText("Recover as a new book") and hasAnyAncestor(isDialog()) and hasClickAction()).performClick()
                        completed("Recovered as a new book")
                    }
                }
                click("Rebuild catalog")
                completed("Catalog rebuilt on this device")
                val after=requireNotNull(client.index)
                val fresh=after.books.getValue(h)
                check(h in after.retired && fresh.scope!=damaged.key && client.localId(fresh)!=h)
                check("Leftover files" in after.problems.values && client.remote.pull(fresh.scope).segments.isEmpty())
                check(client.remote.positions(fresh.scope).isEmpty() && src.readText()=="synthetic".repeat(103))
                check(ui.catalog.value.downloadedIds().isEmpty())
                runBlocking { ui.remote.forget() }
                return
            }
            repeat(2) {
                click("Rebuild catalog")
                completed("Catalog rebuilt on this device")
                val book = requireNotNull(client.index).books.values.single()
                check(book.name == "fixture.epub")
                val temp = File.createTempFile("test", ".part", context.cacheDir)
                try {
                    temp.outputStream().use { client.remote.verify(book, it) }
                    val digest = MessageDigest.getInstance("SHA-256").digest(temp.readBytes())
                    check(digest.joinToString("") { "%02x".format(it) } == book.scope.bookHash)
                } finally { temp.delete() }
            }
            click("Verify library")
            if(sftp) compose.onNodeWithText("Data charges may apply",substring=true).assertExists()
            compose.onNodeWithText("Verify").performClick()
            completed("Verified 1 book. 0 issues.")
            fun awaitAction(done: () -> Boolean) {
                compose.waitUntil(45_000) { !client.working && (ui.message != null || done()) }
                check(ui.message == null) { ui.message.orEmpty() }
            }
            val digest = ui.catalog.value.books.keys.single()
            fun download(): RecentFileItem {
                check(digest !in ui.catalog.value.downloadedIds())
                val row = requireNotNull(ui.catalog.value.books.getValue(digest).row(digest))
                client.request(listOf(row))
                awaitAction { digest in ui.catalog.value.downloadedIds() }
                return requireNotNull(runBlocking { store.getFileByBookId(digest) }).also { check(it.isAvailable) }
            }
            val first = download()
            check(client.liveCatalog)
            compose.runOnIdle { removing.value = first }
            compose.onNodeWithText("Cancel").performClick()
            compose.runOnIdle {
                check(closed.isEmpty() && digest in ui.catalog.value.downloadedIds())
                removing.value = first
            }
            compose.onNodeWithText("Close and remove").performClick()
            awaitAction { digest !in ui.catalog.value.downloadedIds() }
            val second = download()
            fun swipeToAction(label:String) {
                compose.runOnIdle { selection.value=second }
                compose.onNodeWithTag("LibraryShortcuts").performScrollToNode(hasText("More"))
                compose.onNodeWithText("Tags").assertDoesNotExist()
                compose.onNodeWithText("More").performClick()
                compose.onNodeWithText("Tags").assertIsDisplayed()
                compose.onNodeWithText(label).assertDoesNotExist()
                compose.onNodeWithText("Done").performClick()
                compose.onNodeWithText(label).assertDoesNotExist()
                compose.onNodeWithTag("LibrarySelectionSheet").performTouchInput {
                    swipe(Offset(center.x,20f),Offset(center.x,-height*.75f),durationMillis=280)
                }
                compose.waitForIdle()
                compose.onNodeWithText(label).assertIsEnabled().performClick()
            }
            if (writable) {
                if (auto) {
                    check(sftp && client.enabled("wifi") && client.enabled("verify") && client.wifi()) {
                        "Automatic SFTP verification requires Wi-Fi and fresh defaults"
                    }
                } else client.remember("wifi",false)
                val source = File(context.cacheDir,"original.txt").apply { writeText("Stage four original") }
                val id = "stage4-local"
                val local = RecentFileItem(id,android.net.Uri.fromFile(source).toString(),FileType.TXT,
                    source.name,1,title="Uploaded",fileSize=source.length())
                runBlocking { check(id in store.insertDownloads(listOf(local))) }
                if(lostWifi) {
                    check(sftp && !auto && client.enabled("verify") && client.wifi())
                    context.networkChecksLeft=1
                } else if(sftp && !auto) client.remember("verify",false)
                client.request(listOf(local))
                if(sftp && !auto) {
                    completed("Uploaded · verification pending")
                    check(id !in ui.catalog.value.downloadedIds())
                    if(lostWifi) {
                        check(context.networkChecksLeft<0 && ui.remote.queue.snapshot().single().localId==id)
                        context.networkChecksLeft=Int.MAX_VALUE
                    }
                    client.request(listOf(local),manual=!lostWifi)
                    compose.waitUntil(45_000) { !client.working && id in ui.catalog.value.downloadedIds() }
                    check(ui.remote.queue.snapshot().isEmpty())
                    ui.message=null
                }
                awaitAction { id in ui.catalog.value.downloadedIds() }
                check(client.index!!.books.size == 2)
                client.remove(listOf(local),false)
                awaitAction { id !in ui.catalog.value.downloadedIds() }
                val detached = requireNotNull(runBlocking { store.getFileByBookId(id) })
                check(!detached.isAvailable && detached.uriString == null)
                check(source.readText() == "Stage four original")
                client.request(listOf(detached))
                awaitAction { id in ui.catalog.value.downloadedIds() }
                val restored = requireNotNull(runBlocking { store.getFileByBookId(id) })
                val managed = File(requireNotNull(android.net.Uri.parse(restored.uriString!!).path))
                check(managed.parentFile == File(context.filesDir,"books"))
                check(managed.readBytes().contentEquals(source.readBytes()))
                client.remove(listOf(restored), false)
                awaitAction { id !in ui.catalog.value.downloadedIds() }
                check(!managed.exists() && source.readText() == "Stage four original")
                repeat(2) { attempt ->
                    swipeToAction("Permanently delete")
                    awaitAction { client.removal != null }
                    compose.onNodeWithText("Permanently delete").assertIsNotEnabled()
                    if (attempt == 0) {
                        compose.onNodeWithText("Cancel").performClick()
                        compose.waitUntil { client.removal == null }
                        client.remote.verify(requireNotNull(client.record(digest)))
                    } else {
                        compose.onNode(isToggleable() and hasAnySibling(hasText("I understand this cannot be undone")))
                            .performScrollTo().performClick()
                        compose.onNodeWithText("Permanently delete").assertIsEnabled().performClick()
                        completed("Permanently deleted.")
                        check(digest in client.index!!.retired && digest !in ui.catalog.value.books)
                    }
                }
            } else {
                swipeToAction("Delete on this device and hide")
                compose.runOnIdle { selection.value=null }
                compose.onNodeWithText("Delete on this device and hide").performClick()
                awaitAction { digest in client.hidden }
                check(digest !in ui.catalog.value.downloadedIds())
            }
            val previous = requireNotNull(client.library)
            check(client.prefs.contains("$previous/index"))
            runBlocking { client.forget() }
            check(ui.remote.provider == null && ui.remote.state == null)
            check(!client.liveCatalog && client.index == null && ui.catalog.value.books.isEmpty())
            check(client.prefs.all.keys.none { it == "$previous/index" || it.startsWith("$previous/verified/") || it.startsWith("$previous/cover/") })
        } finally {
            credentials.fill(0)
            scope.cancel()
            db.close()
            context.close()
        }
    }
}
