package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.testTag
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
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.importSshIdentity
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderEnrollment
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

    @Test fun batchDeletionReviewsAllTitlesAndResetsWhenSelectionChanges() {
        val titles = mutableStateOf(listOf("One", "Two"))
        var confirmations = 0
        var dismissed = false
        compose.setContent {
            MaterialTheme {
                BatchDeletionDialog("library.example", titles.value, { dismissed = true }, { confirmations++ })
            }
        }
        val delete = compose.onNodeWithText(cloudText(R.string.cl_lib_permanently_delete_2eea1))
        delete.assertIsNotEnabled()
        compose.onNodeWithText("1. One").assertExists()
        compose.onNodeWithText("2. Two").assertExists()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        delete.assertIsEnabled()
        compose.runOnIdle { titles.value = listOf("Three", "Four") }
        delete.assertIsNotEnabled()
        compose.onNodeWithText("2. Four").assertExists()
        compose.onNode(isToggleable()).performScrollTo().performClick()
        delete.performClick()
        compose.runOnIdle { check(confirmations == 1 && !dismissed) }
    }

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
                        SftpDialogs(ui)
                        Column {
                            CloudLibraryButton()
                            Row {
                                Box(Modifier.weight(1f).testTag("titleWidth")) { androidx.compose.material3.Text("Novel") }
                                LibraryTransferControl(item, false)
                            }
                            Row {
                                Box(Modifier.weight(1f).testTag("cachedWidth")) { androidx.compose.material3.Text("Cached") }
                                LibraryTransferControl(item.copy(bookId = "cached"), false, transfer = LibraryTransfer.DOWNLOADED)
                            }
                            LibraryTransferControl(item.copy(bookId = "remote", isAvailable = false), false)
                        }
                    }
                }
            }
            compose.onNodeWithTag("Transfer_upload").assertDoesNotExist()
            compose.onNodeWithContentDescription("Downloaded").assertDoesNotExist()
            compose.onNodeWithTag("Transfer_remote").assertExists()
            fun back() = compose.onNodeWithContentDescription(app.getString(R.string.action_back)).performClick()
            compose.onNodeWithContentDescription(app.getString(R.string.cloud_library_disconnected)).performClick()
            compose.onNodeWithText("Scan invitation").assertExists()
            compose.onNodeWithText("Disconnect").assertDoesNotExist()
            compose.onNodeWithText(cloudText(R.string.cl_setup_remove_connection)).assertDoesNotExist()
            compose.onNodeWithText("Set up with SSH").performScrollTo().performClick()
            compose.onNodeWithText("Host").assertExists()
            compose.onNodeWithText("Check server").assertIsNotEnabled()
            compose.onNodeWithText(cloudText(R.string.cl_setup_key_file)).assertDoesNotExist()
            compose.onNodeWithText(cloudText(R.string.cl_setup_choose_key_file)).assertDoesNotExist()
            back()
            compose.onNodeWithText("Scan invitation").assertExists()

            // A saved host pin opens the credential step without contacting a server.
            compose.runOnIdle {
                ui.catalog.value = SftpCatalog(destination = SftpDestination(
                    "books.example", 22, "reader", "/books", "SHA256:" + "A".repeat(43)
                ))
            }
            compose.onNodeWithText("Set up with SSH").performScrollTo().performClick()
            compose.onNodeWithText(cloudText(R.string.cl_setup_key_file)).performScrollTo().performClick()
            compose.onNodeWithText("Passphrase (optional)").assertExists()
            compose.onNodeWithText(cloudText(R.string.cl_setup_choose_key_file)).assertExists()
            compose.onNodeWithText(cloudText(R.string.cl_setup_set_up_owner)).assertIsNotEnabled()
            compose.onNodeWithText(cloudText(R.string.cl_login_once)).assertExists()
            back()
            compose.onNodeWithText("Scan invitation").assertExists()
            back()
            // A hidden control must reserve exactly the space of a real transfer.
            fun width(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().size.width
            val hidden = width("titleWidth")
            check(width("cachedWidth") == hidden)
            compose.onNodeWithTag("Transfer_upload").assertDoesNotExist()
            compose.onNodeWithContentDescription("Downloaded").assertDoesNotExist()
            compose.runOnIdle {
                check(!ui.setup && !ui.accessPanel)
                transfers.start("upload", "Novel", Work.UPLOAD)
                transfers.report(TransferStatus("Novel", cloudText(R.string.cl_lib_uploading), 51, 100, payload = true))
                transfers.rows["queued"] = TransferView("queued", "Waiting book", false)
            }
            compose.onNodeWithTag("TransferRing_upload", useUnmergedTree = true).assertExists()
            check(width("titleWidth") == hidden)
            compose.runOnIdle { ui.catalog.value = SftpCatalog() }
            compose.onNodeWithTag("Transfer_upload").performClick()
            compose.onNodeWithText("Transfer details").assertExists()
            compose.onNodeWithText("Cancel upload").assertExists()
            compose.runOnIdle { check(transfers.focus == "upload") }
            compose.runOnIdle { transfers.complete("upload") }
            compose.onNodeWithText("Upload complete").assertExists()
            compose.onNodeWithText("Cancel upload").assertDoesNotExist()
            back()
            compose.runOnIdle { check(transfers.focus == null && ui.accessPanel) }
            back()
            compose.runOnIdle { check(!ui.accessPanel) }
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
        try {
            val pin = requireNotNull(args.getString("pin"))
            val target = SftpDestination("127.0.0.1", args.getString("fixturePort")!!.toInt(),
                args.getString("account")!!, args.getString("root")!!, pin)
            val binding = Binding(target.host, target.port, target.user, pin, target.folder, args.getString("library")!!)
            val profile = args.getString("profileId")!!
            val manager = ui.remote
            runBlocking(Dispatchers.IO) {
                if (sftp) {
                    manager.prepare(target.client("", credentials), offerHelper = false)
                    val plan = requireNotNull(manager.proposal)
                    check(plan.binding == binding && !plan.createsLibrary && plan.warning)
                    manager.approvePersonal(plan, acknowledged = true, setupOnly = false, recovery = emptyMap())
                    manager.cancelProposal()
                } else {
                    // This disposable signer exercises a real reader grant without storing a test key.
                    val identity = requireNotNull(importSshIdentity(credentials, ""))
                    val reader = ReaderDevice(binding, profile, args.getString("rootId")!!,
                        args.getString("grantId")!!, args.getString("role")!!,
                        java.util.Base64.getEncoder().encodeToString(identity.blob))
                    manager.connectReader(ReaderEnrollment(reader, SshSigner(identity.key, identity.blob)))
                }
                check(manager.state?.binding == binding && manager.state?.profileId == profile)
                check(manager.provider?.profileReader?.profileId == profile)
                val vault = CloudVault(context)
                check(!vault.hasAdmin && !vault.saved)
                check(runCatching { vault.read(binding) }.isFailure)
            }
            val client = ui.client
            check(client.remote.readOnly != writable && manager.proposal == null)
            if (args.getString("roundTrip") == "true") {
                runBlocking(Dispatchers.IO) {
                    val inventory = client.remote.discover().inventory
                    val record = inventory.books.values.single()
                    check(record.name == "fixture.epub")
                    val copy = java.io.ByteArrayOutputStream()
                    client.remote.verify(record, copy)
                    check(copy.toByteArray().contentEquals("synthetic".repeat(103).encodeToByteArray()))
                    check(client.remote.cleanRevision() == inventory.revision)
                    manager.forget()
                }
                return
            }
            val selection=mutableStateOf<RecentFileItem?>(null)
            val removing=mutableStateOf<RecentFileItem?>(null)
            val closed=mutableListOf<String>()
            val health=mutableStateOf(CloudPage.HEALTH)
            compose.setContent {
                MaterialTheme {
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.BottomCenter) {
                        val row=selection.value
                        if(row==null) Column(Modifier.verticalScroll(rememberScrollState())) {
                            CloudHealthContent(client, health.value) { health.value = it }
                        }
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
            fun rebuilt() {
                compose.waitUntil(60_000) { ui.message != null && !client.working }
                val data = requireNotNull(client.index)
                completed(cloudText(R.string.cl_lib_catalog_rebuilt_on_this_phone_books_issues,
                    data.books.size, data.problems.size, "").trimEnd())
            }
            if(args.getString("cancel")=="true") {
                val revision=client.remote.cleanRevision()
                click("Verify library")
                compose.onNodeWithText("Data charges may apply",substring=true).assertExists()
                click("Start verification")
                compose.waitUntil(45_000) { client.status?.phase==cloudText(R.string.cl_lib_verifying) }
                compose.onNodeWithText("Cancel").performClick()
                completed(cloudText(R.string.cl_lib_verification_cancelled_checked_of_books_issues_so_far, 0, 1, 0, "").trimEnd())
                check(client.remote.cleanRevision()==revision)
                runBlocking { manager.forget() }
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
                completed(cloudText(R.string.cl_lib_catalog_rebuild_incomplete_previous_catalog_kept_open_library))
                if(sftp) {
                    compose.onNodeWithText("Check books").performClick()
                    completed(cloudText(R.string.cl_lib_catalog_rebuild_incomplete_previous_catalog_kept_open_library))
                }
                check(client.index==null)
                check(requireNotNull(client.diagnostics).problems.isNotEmpty())
                click(cloudText(R.string.cl_lib_library_issues))
                compose.onNodeWithText("Recover as a new book").assertDoesNotExist()
                check(src.readText()=="synthetic".repeat(103))
                runBlocking { manager.forget() }
                return
            }
            repeat(2) {
                if (writable) {
                    click("Rebuild catalog")
                    rebuilt()
                } else {
                    compose.onNodeWithText("Rebuild catalog").assertDoesNotExist()
                    compose.onNodeWithText("Verify library").assertDoesNotExist()
                    compose.runOnIdle { client.refresh() }
                    compose.waitUntil(60_000) { !client.working && client.liveCatalog }
                }
                val book = requireNotNull(client.index).books.values.single()
                check(book.name == "fixture.epub")
                val temp = File.createTempFile("test", ".part", context.cacheDir)
                try {
                    temp.outputStream().use { client.remote.verify(book, it) }
                    val digest = MessageDigest.getInstance("SHA-256").digest(temp.readBytes())
                    check(digest.joinToString("") { "%02x".format(it) } == book.scope.bookHash)
                } finally { temp.delete() }
            }
            if (writable) {
                click("Verify library")
                if(sftp) compose.onNodeWithText("Data charges may apply",substring=true).assertExists()
                click("Start verification")
                completed(cloudText(R.string.cl_lib_books_verified_issues, 1, 0, "").trimEnd())
            }
            fun awaitAction(done: () -> Boolean) {
                compose.waitUntil(45_000) { !client.working && (ui.message != null || done()) }
                check(ui.message == null) { ui.message.orEmpty() }
            }
            val localBookId = ui.catalog.value.books.keys.single()
            val hash = requireNotNull(client.record(localBookId)).scope.bookHash
            fun download(): RecentFileItem {
                check(localBookId !in ui.catalog.value.downloadedIds())
                val row = requireNotNull(ui.catalog.value.books.getValue(localBookId).row(localBookId))
                client.request(listOf(row))
                awaitAction { localBookId in ui.catalog.value.downloadedIds() }
                return requireNotNull(runBlocking { store.getFileByBookId(localBookId) }).also { check(it.isAvailable) }
            }
            val first = download()
            check(client.liveCatalog)
            compose.runOnIdle { removing.value = first }
            compose.onNodeWithText("Cancel").performClick()
            compose.runOnIdle {
                check(closed.isEmpty() && localBookId in ui.catalog.value.downloadedIds())
                removing.value = first
            }
            compose.onNodeWithText("Close and remove").performClick()
            awaitAction { localBookId !in ui.catalog.value.downloadedIds() }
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
                    completed(cloudText(R.string.cl_lib_uploaded_verification_pending))
                    check(id !in ui.catalog.value.downloadedIds())
                    if(lostWifi) {
                        check(context.networkChecksLeft<0 && manager.queue.snapshot().single().localId==id)
                        context.networkChecksLeft=Int.MAX_VALUE
                    }
                    client.request(listOf(local),manual=!lostWifi)
                    compose.waitUntil(45_000) { !client.working && id in ui.catalog.value.downloadedIds() }
                    check(manager.queue.snapshot().isEmpty())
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
                if (sftp) {
                    // Personal SFTP must refuse a remote deletion plan before any write.
                    val original = requireNotNull(client.record(localBookId))
                    val rejected = runCatching {
                        client.remote.prepareRemoval(original, java.util.UUID.randomUUID().toString(), null, 1L)
                    }.exceptionOrNull()
                    check(rejected is SetupFailure && rejected.message.orEmpty().contains("Cloud Librarian"))
                    check(hash in requireNotNull(client.index).books)
                } else repeat(2) { attempt ->
                    swipeToAction("Permanently delete")
                    awaitAction { client.removal != null }
                    compose.onNodeWithText("Permanently delete").assertIsNotEnabled()
                    if (attempt == 0) {
                        compose.onNodeWithText("Cancel").performClick()
                        compose.waitUntil { client.removal == null }
                        client.remote.verify(requireNotNull(client.record(localBookId)))
                    } else {
                        compose.onNode(isToggleable() and hasAnySibling(hasText("I understand this cannot be undone")))
                            .performScrollTo().performClick()
                        compose.onNodeWithText("Permanently delete").assertIsEnabled().performClick()
                        completed(cloudText(R.string.cl_lib_permanently_deleted))
                        check(hash in client.index!!.retired && hash !in client.index!!.books)
                        check(localBookId !in ui.catalog.value.books && ui.catalog.value.books.values.none { it.id == hash })
                    }
                }
            } else {
                compose.runOnIdle { client.hidePrompt = listOf(second) }
                compose.onNodeWithText(cloudText(R.string.cl_lib_remove_download_and_hide_9cf13)).performClick()
                awaitAction { localBookId in client.hidden }
                check(localBookId !in ui.catalog.value.downloadedIds())
            }
            val previous = client.pref("index").removeSuffix("/index")
            check(client.prefs.contains("$previous/index"))
            runBlocking { client.forget() }
            check(manager.provider == null && manager.state == null)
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
