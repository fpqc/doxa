package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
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
        val writable = args.getString("writable") == "true"
        val store = RecentFilesRepository(context, db)
        val ui = LibrarySftp(context, store, scope) {}
        val client = ui.client
        try {
            val login = SftpLibrary("127.0.0.1", args.getString("fixturePort")!!.toInt(),
                args.getString("account")!!, "/fixture", args.getString("pin")!!, "", credentials)
            runBlocking {
                ui.remote.prepare(login, if(sftp) Mode.SFTP else Mode.RESTRICTED, args.getString("library")!!, null)
                val proposal = requireNotNull(ui.remote.proposal)
                check(proposal.warning == sftp)
                ui.remote.approve(proposal, sftp)
            }
            check(client.remote.readOnly != writable && ui.remote.proposal == null)
            compose.setContent {
                MaterialTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) { CloudOptions(client) }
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
            client.remove(listOf(first), false)
            awaitAction { digest !in ui.catalog.value.downloadedIds() }
            val second = download()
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
                if(sftp && !auto) client.remember("verify",false)
                client.request(listOf(local))
                if(sftp && !auto) {
                    completed("Uploaded · verification pending")
                    check(id !in ui.catalog.value.downloadedIds())
                    client.request(listOf(local),manual=true)
                    compose.waitUntil(45_000) { !client.working && id in ui.catalog.value.downloadedIds() }
                    check(ui.remote.queue.snapshot().isEmpty())
                    ui.message=null
                }
                awaitAction { id in ui.catalog.value.downloadedIds() }
                check(client.index!!.books.size == 2)
                client.remove(listOf(local),false)
                completed("Original kept")
                check(source.readText()=="Stage four original")
                repeat(2) { attempt ->
                    client.remove(listOf(second),true)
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
                client.hideLocal(listOf(second))
                awaitAction { digest in client.hidden }
                check(digest !in ui.catalog.value.downloadedIds())
            }
            runBlocking { ui.remote.forget() }
            check(ui.remote.provider == null && ui.remote.state == null)
        } finally {
            credentials.fill(0)
            scope.cancel()
            db.close()
            context.close()
        }
    }
}
