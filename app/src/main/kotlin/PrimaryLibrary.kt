package io.github.fpqc.doxa

import android.content.Context
import io.github.fpqc.doxa.pdf.PdfiumCoreProvider
import io.github.fpqc.doxa.pdf.PdfiumEngineProvider
import io.github.fpqc.doxa.shared.opds.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.*
import androidx.core.net.toUri
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderEnrollment
import io.github.fpqc.doxa.cloudlibrary.v4.UserAccessChanged
import io.github.fpqc.doxa.cloudlibrary.v4.checkUserAccess
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.BookMetadataEdit
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.shared.AnnotationIds
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.*
import java.security.MessageDigest
import java.util.UUID

internal fun InputStream.readBytesLimitedCover():ByteArray {
    val out=ByteArrayOutputStream()
    val buf=ByteArray(32768)
    while(true) {
        val count=read(buf)
        if(count<0) break
        require(out.size()+count<=16*1024*1024)
        out.write(buf,0,count)
    }
    return out.toByteArray()
}

internal fun cloudThumbnail(bytes:ByteArray):ByteArray {
    val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
    require(bounds.outMimeType in setOf("image/jpeg","image/png","image/webp") &&
        bounds.outWidth in 1..8192 && bounds.outHeight in 1..8192 &&
        bounds.outWidth.toLong()*bounds.outHeight<=32_000_000)
    bounds.inJustDecodeBounds=false
    while(maxOf(bounds.outWidth,bounds.outHeight)/bounds.inSampleSize.coerceAtLeast(1)>640)
        bounds.inSampleSize=bounds.inSampleSize.coerceAtLeast(1)*2
    val bitmap=requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds))
    return try {
        val out=ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG,85,out) && out.size()<=524288)
        out.toByteArray()
    } finally { bitmap.recycle() }
}

internal fun RecentFileItem.editable()=BookMetadataEdit(title,author,seriesName,seriesIndex,description)
internal fun BookMetadataEdit.fields()=buildJsonObject {
    put("title",title);put("authors",author?.let { JsonArray(listOf(JsonPrimitive(it))) } ?: JsonNull)
    put("series",seriesName);put("seriesIndex",seriesIndex?.toString());put("description",description)
}
internal fun JsonObject.editable()=BookMetadataEdit(
    this["title"]?.jsonPrimitive?.contentOrNull,
    (this["authors"] as? JsonArray)?.joinToString { it.jsonPrimitive.content },
    this["series"]?.jsonPrimitive?.contentOrNull,
    this["seriesIndex"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.takeIf { it.isFinite() },
    this["description"]?.jsonPrimitive?.contentOrNull
)

internal data class ReviewedRemoval(val row: RecentFileItem, val record: EntryRecord, val plan: Removal)
internal class RemovalPrompt(val provider: RemoteProvider, val items: List<ReviewedRemoval>)
internal data class TransferStatus(val title:String,val phase:String,val done:Long=0,val total:Long=0, val payload: Boolean = false)

internal fun libraryFailure(operation: String, error: Exception): String = when (error) {
    is CloudConnectionLost -> if (operation == cloudText(R.string.cl_lib_remove_download))
        cloudText(R.string.cl_lib_ssh_disconnected_before_the_cloud_copy_could_be)
        else cloudText(R.string.cl_lib_ssh_disconnected_during_check_the_network_and_reconnect, operation)
    is SetupFailure -> when (error.reason) {
        "Library conflict" -> cloudText(R.string.cl_lib_conflicting_versions_of_this_book_were_found_open)
        "BUSY" -> cloudText(R.string.cl_lib_another_device_is_writing_to_this_library_wait)
        "READ_ONLY", "ACCESS_DENIED" -> cloudText(R.string.cl_lib_the_server_denied_this_operation_check_write_permission)
        "Remote command did not complete" -> cloudText(R.string.cl_lib_the_helper_didn_t_finish_reconnect_and_refresh)
        else -> if (error.reason.matches(Regex("[A-Z_]{1,32}")))
            cloudText(R.string.cl_lib_failed_on_the_server_reconnect_and_verify_the, operation, cloudDiagnostic(error.reason))
            else cloudDiagnostic(error.reason)
    }
    is IntegrityFailure -> cloudText(R.string.cl_lib_open_cloud_library_and_choose_verify_library_before, cloudDiagnostic(error.reason))
    is SecurityException -> cloudText(R.string.cl_lib_access_denied_during_check_file_access_and_your, operation)
    is FileNotFoundException -> cloudText(R.string.cl_lib_file_unavailable_during_check_that_the_file_still, operation)
    is IOException -> cloudText(R.string.cl_lib_stopped_while_reading_or_writing_data_check_the, operation)
    else -> cloudText(R.string.cl_lib_couldn_t_finish_pull_down_to_refresh_if, operation)
}

// Friend has a read-only library but a writable reading profile. Keep those decisions
// independent, and apply the saved grant's limits even while disconnected.
internal data class LibraryPermissions(val manage: Boolean, val syncReading: Boolean)
internal fun libraryPermissions(role: String?, provider: RemoteProvider?): LibraryPermissions {
    val manages = role == null || role == "manager"
    val personal = manages || role == "friend"
    if (provider == null) return LibraryPermissions(manages, personal)
    val reader = provider.profileReader
    val legacyWriter = reader == null && role == null && !provider.readOnly
    return LibraryPermissions(
        manages && !provider.readOnly && (reader?.managesLibrary ?: legacyWriter),
        personal && (reader?.canWriteReading ?: legacyWriter)
    )
}

/** Capture the grant before reading Room or hashing. Never retarget an outstanding request on reconnect. */
internal class TransferRequestScope(private val manager: RemoteLibrarySetup) {
    val binding = manager.state
    private val original = manager.queue
    fun current() = binding == manager.state && manager.queue === original
    fun queue(): TransferQueue {
        if (!current()) throw SetupFailure(cloudText(R.string.cl_lib_library_access_changed_review_the_current_permission_and))
        return original
    }
}

internal class PrimaryLibrary(
    val context:Context, val store:AndroidBookStore, val scope:CoroutineScope,
    val ui:LibrarySftp, val manager:RemoteLibrarySetup, val open:(RecentFileItem)->Unit
) {
    val prefs=context.getSharedPreferences("primary_v4",Context.MODE_PRIVATE)
    private val lock=Mutex()

    private val requestedOpen=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val transfers get() = ui.transfers
    private var task:Job?=null
    var status by mutableStateOf<TransferStatus?>(null)
    var removal by mutableStateOf<RemovalPrompt?>(null)
    var uploadWarning by mutableStateOf<SftpUploadWarning?>(null)
        private set
    val additions = mutableStateListOf<AddAgain>()
    private val approvedAdditions = mutableMapOf<Pending, AddAgain>()
    var batch by mutableStateOf<List<String>>(emptyList())
    var extractionPrompt by mutableStateOf<RecentFileItem?>(null)
    var verifyPrompt by mutableStateOf<RecentFileItem?>(null)
    var details by mutableStateOf(false)
    var hidden by mutableStateOf<Set<String>>(emptySet())
    var index by mutableStateOf<Inventory?>(null)
    var working by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
        private set
    val library get()=manager.state?.binding?.libraryId
    val remote get()=manager.provider ?: throw SetupFailure(cloudText(R.string.cl_lib_sign_in_to_resume_a06ac))
    private var confirmedProvider by mutableStateOf<RemoteProvider?>(null)
    val liveCatalog get() = confirmedProvider != null && confirmedProvider === manager.provider && index?.library == library
    private val permissions get() = libraryPermissions(manager.readerRole, manager.provider)
    val canManageLibrary get() = permissions.manage
    val canSyncReading get() = permissions.syncReading
    private fun allowManagement(): Boolean {
        if (canManageLibrary) return true
        ui.message = cloudText(R.string.cl_lib_only_a_manager_or_owner_can_change_or)
        return false
    }
    val reading=CloudReading(this)
    fun wifi():Boolean {
        val cm=context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true
    }
    fun pref(key:String)=manager.state?.profileKey?.let { "$library/$it/$key" } ?: "$library/$key"
    fun enabled(key:String)=prefs.getBoolean(pref(key),true)
    fun remember(key:String,value:Boolean) { prefs.edit().putBoolean(pref(key),value).apply() }
    fun record(id:String)=ui.catalog.value.books[id]?.id?.let { index?.books?.get(it) }
    private fun key(r:EntryRecord)=r.scope.bookHash+"/"+r.scope.generationId
    fun localId(r:EntryRecord)=prefs.getString(pref("id/"+key(r)),null)
        ?: manager.state?.profileKey?.let { "cloud-$it-${r.scope.bookHash}-${r.scope.generationId}" }
        ?: if(r.data["predecessorTombstoneDigest"]!=JsonNull) key(r).replace('/','-') else r.scope.bookHash
    private fun verifiedKey(r:EntryRecord)=pref("verified/"+key(r))
    fun original(row:RecentFileItem):BookMetadataEdit {
        val name="original/"+row.bookId
        val current=prefs.getString(name,null)
        if(current!=null) return Json.parseToJsonElement(current).jsonObject.editable()
        val original=if(row.originalTitle!=null)
            BookMetadataEdit(row.originalTitle,row.originalAuthor,row.originalSeriesName,row.originalSeriesIndex,row.originalDescription)
            else row.editable()
        check(prefs.edit().putString(name,original.fields().toString()).commit())
        return original
    }
    suspend fun edit(row:RecentFileItem, change:BookMetadataEdit, cover:String?) {
        val expected = manager.state
        withContext(Dispatchers.IO) {
            original(row)
            val prior=row.editable().fields()
            val changes=JsonObject(change.fields().filter { prior[it.key]!=it.value })
            if(changes.isNotEmpty() || cover!=null) {
                reading.saveMetadata(row,changes,cover,expected)
                if (expected == manager.state) leave(row.bookId)
            }
        }
    }

    private val validLocal=java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var rejectedRevision: Pair<String, Long>? = null
    private suspend fun restoreVerified(data: Inventory) {
        for (r in data.books.values) {
            if (!prefs.contains(verifiedKey(r))) continue
            val local = store.getFileByBookId(localId(r)) ?: continue
            if (!local.isAvailable) continue
            try {
                if (hash(local) == (r.scope.bookHash to r.length)) validLocal.add(verifiedKey(r))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // A missing or inaccessible local copy cannot earn the verified badge.
            }
        }
    }
    // display() can run on the IO dispatcher before the constructor returns.
    // All the fields it reads, including the diagnostics delegate, must be ready.
    var diagnostics by mutableStateOf<Inventory?>(null)
        private set
    private val loaded=scope.async(Dispatchers.IO) {
        for (pending in manager.queue.snapshot().filter { it.libraryId == library }) {
            val row = store.getFileByBookId(pending.localId)
            transfers.rows.putIfAbsent(pending.localId, TransferView(pending.localId,
                row?.cardTitle() ?: cloudText(R.string.cl_lib_book), pending.work == Work.UPLOAD, TransferStep.WAITING, cloudText(R.string.cl_lib_sign_in_to_resume)))
        }
        if (library == null) return@async
        try {
            val saved = prefs.getString(pref("index"), null) ?: return@async
            val cached = Json.decodeFromString<Inventory>(saved)
            require(cached.library == library && cached.revision >= 0 && cached.revision % 2 == 0L)
            // A bad projection must not qualify for same-revision reuse or incremental
            // repair, but a known revision still fences a rollback of this library.
            rejectedRevision = cached.library to cached.revision
            require(!cached.incomplete && cached.books.keys.containsAll(cached.views.keys) &&
                cached.books.keys.containsAll(cached.withoutSidecars))
            for ((hash, record) in cached.books) {
                require(record.scope.libraryId == cached.library && record.scope.bookHash == hash)
                require((record.data["predecessorTombstoneDigest"] != JsonNull) == (hash in cached.retired))
                record.damage?.let { require(it.key == record.scope && it.proved) }
                if (cached.projected) require((hash in cached.views) != (hash in cached.withoutSidecars))
            }
            display(cached)
            restoreVerified(cached)
            display(cached)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ui.message=cloudText(R.string.cl_lib_cached_library_unavailable_reconnect_and_refresh_to_reload)
        } finally {
            status=null
        }
    }
    init { reading.watchShelves() }

    fun shelvesChanged() {
        if (canSyncReading && manager.provider?.profileReader != null) launch(cloudText(R.string.cl_lib_bookshelves), LibraryAction.READING) { reading.syncShelves() }
    }

    internal fun display(data:Inventory) {
        check(library==data.library)
        val binding=requireNotNull(manager.state).binding
        val rows=mutableMapOf<String,RemoteBook>()
        val verified=mutableMapOf<String,String>()
        val covers=mutableMapOf<String,String>()
        val invisible=mutableSetOf<String>()
        for((hash,r) in data.books) {
            val id=localId(r)
            val fields=reading.metadata(r,data)
            val metadata=fields.editable()
            if(reading.hidden(r,data)) invisible.add(id)
            rows[id]=RemoteBook(hash,r.name,metadata.title,metadata.author,r.format,r.length)
            prefs.getString(pref("cover/"+key(r)),null)?.takeIf { File(it).isFile }?.let { covers[id]=it }
            if(r.damage==null && diagnostics?.problems?.containsKey(hash)!=true && verifiedKey(r) in validLocal && prefs.contains(verifiedKey(r))) verified[id]=hash
        }
        // Commit only after every title, hidden flag and local binding resolved.
        index=data
        rejectedRevision=null
        hidden=invisible
        ui.catalog.value=SftpCatalog(destination=SftpDestination(binding.host,binding.port,binding.account,binding.root,binding.fingerprint),
            libraryId=data.library,books=rows,verified=verified,covers=covers,hidden=invisible)
    }

    private var toPublish: Inventory? = null
    var catalogMessage by mutableStateOf<String?>(null)
        private set

    internal suspend fun accept(data: Inventory, publish: Boolean) {
        check(data.projected && data.library == library)
        val edit = prefs.edit()
        val restored = restoreReaderBooks(data, edit) { hash(it) }
        check(remote.cleanRevision() == data.revision)
        val retired = index?.books.orEmpty().values.filter { old ->
            data.retires(old.scope)
        }
        if (retired.any { prefs.contains(pref("dirty/" + localId(it))) })
            ui.message = cloudText(R.string.cl_lib_deleted_on_another_device_unsent_edits_remain_here)
        reading.retireShelfBooks(retired.map { localId(it) })
        check(edit.putString(pref("index"),Json.encodeToString(data)).commit())
        restored.forEach { validLocal.add(verifiedKey(it)) }
        retired.forEach { transfers.forget(localId(it)) }
        display(data)
        confirmedProvider = remote
        toPublish = data.takeIf { publish && !remote.readOnly && remote.profileReader == null }
        catalogMessage = null
    }

    var recovery by mutableStateOf<Pair<RecoveryPlan,RecentFileItem>?>(null)
    var checkDamage by mutableStateOf(false)

    private suspend fun matchingLocal(d:DamagedGeneration):RecentFileItem? {
        val k=d.key
        val path=k.bookHash+"/"+k.generationId
        val known=prefs.getString(pref("id/"+path),null) ?: if(d.evidence["predecessorTombstoneDigest"]!=JsonNull)
            path.replace('/','-') else k.bookHash
        val rows=listOfNotNull(store.getFileByBookId(known)) + store.getRecentFilesFlow().first().filter { it.fileSize==d.length }
        for (row in rows.distinctBy { it.bookId }) {
            if(!row.isAvailable || row.isOpdsStream()) continue
            try {
                if(hash(row)==(k.bookHash to d.length)) return row
            } catch (_:IOException) { continue }
              catch (_:SecurityException) { continue }
        }
        return null
    }

    fun reviewRecovery(d:DamagedGeneration)=launch(cloudText(R.string.cl_lib_check_local_copy)) {
        if (!allowManagement()) return@launch
        check(d.key.libraryId==library && !remote.readOnly)
        val row=matchingLocal(d) ?: throw SetupFailure(cloudText(R.string.cl_lib_keep_a_matching_local_copy_on_this_device))
        val source=EntryRecord.create(d.key,d.length,row.displayName,row.type.name,buildJsonObject {},0)
        recovery=remote.prepareRecovery(d,source,AnnotationIds.device,System.currentTimeMillis()) to row
    }

    fun startFresh() {
        if (!allowManagement()) return
        val (plan,row)=recovery ?: return
        recovery=null
        launch(cloudText(R.string.cl_lib_recover_as_a_new_book)) {
            val d=plan.damaged
            check(d.key.libraryId==library && !remote.readOnly)
            if(enabled("wifi") && !wifi()) throw SetupFailure(cloudText(R.string.cl_lib_waiting_for_wi_fi))
            if(hash(row)!=(d.key.bookHash to d.length)) throw IntegrityFailure(cloudText(R.string.cl_lib_local_copy_changed))
            remote.recoverAsNew(plan,plan.fence.digest) { input(row) }
            diagnostics=null
            refreshNow(true,true)
            ui.message=cloudText(R.string.cl_lib_recovered_as_a_new_book_with_empty_history)
        }
    }

    private suspend fun restoreLocalCover(row:RecentFileItem,r:EntryRecord):String? {
        return try {
            val bytes=if(row.type==FileType.PDF) {
                val bmp=io.github.fpqc.doxa.pdf.PdfCoverGenerator(context).generateCover(requireNotNull(row.getUri()),640) ?: return null
                try {
                    ByteArrayOutputStream().also { check(bmp.compress(Bitmap.CompressFormat.JPEG,85,it)) }.toByteArray()
                } finally { bmp.recycle() }
            } else EmbeddedEbookMetadataExtractor.extract(row.type,row.displayName,{ input(row) },true).cover?.bytes ?: return null
            val image=cloudThumbnail(bytes)
            val file=File(context.cacheDir,"cloud-"+r.scope.generationId+".jpg")
            file.writeBytes(image)
            prefs.edit().putString(pref("cover/"+key(r)),file.path).apply()
            file.path
        } catch (e:CancellationException) { throw e }
          catch (_:Exception) { null }
    }

    private suspend fun refreshNow(force:Boolean=false, inspectDamage:Boolean=false) {
        val job = currentCoroutineContext().job
        val inspect=inspectDamage || (force && remote.state.mode!=Mode.SFTP)
        val provider = remote
        val result = try { provider.discover(index,force,inspect) { job.ensureActive() } }
        catch (e: Exception) { confirmedProvider = null; throw e }
        if (result.source==Discovery.LOCAL) {
            confirmedProvider = provider
            return
        }
        confirmedProvider = null
        val data=result.inventory
        rejectedRevision?.let { (id, revision) ->
            if (id == data.library && data.revision < revision)
                throw SetupFailure(cloudText(R.string.cl_lib_library_revision_decreased_review_the_remote_store))
        }
        diagnostics=data.takeIf { it.incomplete }
        if (data.incomplete) {
            index?.let(::display)
            if(force && !inspect && data.problems.values.any { it.startsWith("Unavailable metadata") }) checkDamage=true
            throw SetupFailure(cloudText(R.string.cl_lib_catalog_rebuild_incomplete_previous_catalog_kept_open_library))
        }
        val books=data.books.toMutableMap()
        for((h,r) in data.books) {
            val damage=r.damage ?: continue
            val row=matchingLocal(damage) ?: continue
            if(row.coverImagePath==null) restoreLocalCover(row,r)
            if(r.format=="UNKNOWN") {
                val verified=r.copy(data=JsonObject(r.data+mapOf("format" to JsonPrimitive(row.type.name),
                    "originalFilename" to JsonPrimitive(row.displayName))))
                books[h]=verified
            }
        }
        val restored = data.copy(books=books)
        if (index == null) restoreVerified(restored)
        accept(restored,result.source==Discovery.SCAN || result.source==Discovery.REPAIRED)
    }

    // Coalesce a batch into one publication. A failed write cannot revoke local acceptance.
    private suspend fun publishPending() {
        val snapshot = toPublish ?: return
        toPublish = null
        if (snapshot !== index || manager.provider == null || library != snapshot.library) return
        val job = currentCoroutineContext().job
        val result = remote.publishCatalog(snapshot) { job.ensureActive() }
        catalogMessage = when (result) {
            Publication.PUBLISHED -> cloudText(R.string.cl_lib_shared_catalog_updated)
            Publication.LOCAL_ONLY -> cloudText(R.string.cl_lib_shared_catalog_not_updated_local_catalog_kept)
            Publication.UNCONFIRMED -> cloudText(R.string.cl_lib_shared_catalog_update_unconfirmed_local_catalog_kept)
        }
    }

    // Keep discovery independent of the number of covers. Cancel off-screen work.
    suspend fun loadCover(id: String) = withContext(Dispatchers.IO) {
        val r = record(id) ?: return@withContext
        if (r.damage!=null || "cover" !in r.data || manager.provider == null) return@withContext
        lock.withLock {
            ensureActive()
            if (record(id) != r || library != r.scope.libraryId) return@withLock
            try {
                val key = pref("cover/"+key(r))
                val image = cloudThumbnail(requireNotNull(remote.cover(r)))
                ensureActive()
                val file = File(context.cacheDir,"cloud-"+r.scope.generationId+".jpg")
                file.writeBytes(image)
                prefs.edit().putString(key,file.path).apply()
                val current = ui.catalog.value
                ui.catalog.value = current.copy(covers=current.covers + (id to file.path))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Missing artwork leaves the normal placeholder.
            }
        }
    }

    private fun launch(
        title: String,
        trigger: LibraryAction = LibraryAction.OTHER,
        onComplete: (() -> Unit)? = null,
        action: suspend () -> Unit,
    ) {
        val requestedBinding = manager.state
        val requestedSession = manager.provider
        val job = scope.launch(Dispatchers.IO) {
            loaded.await()
            lock.withLock {
                val session = manager.provider
                // Old queued open/leave requests are covered by the new connection's current
                // book and pending flags. Never carry a book request to another library.
                if (requestedBinding != manager.state || !trigger.acceptsSession(requestedSession, session)) return@withLock
                task=currentCoroutineContext().job
                working=true
                status=TransferStatus(title,cloudText(R.string.cl_lib_checking_library))
                try {
                    if (session?.state?.readerRole != null) session.checkUserAccess()
                    action()
                    publishPending()
                    status=null
                } catch(e:CancellationException) {
                    transfers.stop(cloudText(R.string.cl_lib_cancelled_ready_to_resume))
                    status=TransferStatus(title,cloudText(R.string.cl_lib_cancelled))
                    throw e
                } catch(e:Exception) {
                    if (e is IOException && e !is SetupFailure && e !is IntegrityFailure) confirmedProvider = null
                    val changed = e is UserAccessChanged
                    if (changed || (session?.state?.readerRole != null &&
                            e is SetupFailure && e.reason in setOf("ACCESS_DENIED", "DENIED"))) {
                        confirmedProvider = null
                        val recovery = if (changed && session?.state?.readerRole != null)
                            trigger.onAccessChange() else LibraryAction.OTHER
                        if (ui.lostConnection(session, recovery)) {
                            transfers.stop(cloudText(R.string.cl_lib_access_changed_start_a_new_transfer_after_reconnecting))
                            status = null
                            return@withLock
                        }
                        val explanation = if (changed)
                            cloudText(R.string.cl_lib_your_permission_changed_transfers_and_edits_are_paused)
                        else cloudText(R.string.cl_lib_access_denied_check_this_device_with_the_library)
                        status = TransferStatus(title, explanation)
                        transfers.stop(explanation, failed = true)
                        ui.message = explanation
                        return@withLock
                    }
                    if (e is CloudConnectionLost && ui.lostConnection(session, trigger)) {
                        status = null
                        return@withLock
                    }
                    val reason = if (!canManageLibrary && e is IntegrityFailure)
                        cloudText(R.string.cl_lib_the_downloaded_file_could_not_be_verified_refresh)
                    else libraryFailure(title, e)
                    status=(status ?: TransferStatus(title,"")).copy(phase=reason)
                    if (transfers.active == null) ui.message = reason
                    else if (reason == cloudText(R.string.cl_lib_uploaded_verification_pending)) {
                        transfers.stop(cloudText(R.string.cl_lib_verification_pending))
                        ui.message = reason
                    } else transfers.stop(reason, failed = true)
                } finally {
                    // Never carry a write from a failed or cancelled action into Verify library.
                    toPublish=null
                    working=false
                    task=null
                    transfers.stop(cloudText(R.string.cl_lib_waiting_to_resume))
                }
            }
        }
        if (onComplete != null) job.invokeOnCompletion { onComplete() }
    }
    var hidePrompt by mutableStateOf<List<RecentFileItem>>(emptyList())
    fun hideLocal(rows:List<RecentFileItem>) {
        hidePrompt=emptyList()
        launch(cloudText(R.string.cl_lib_remove_download_and_hide_9cf13)) {
            check(remote.readOnly)
            for(row in rows) {
                refreshNow()
                val r=requireNotNull(record(row.bookId))
                if(row.isAvailable) {
                    val file=requireNotNull(localCopy(row,r))
                    remote.verify(r,readBack=true)
                    refreshNow()
                    check(record(row.bookId)==r && localCopy(row,r)==file)
                    detach(row,file)
                }
                reading.hide(row.bookId,true)
                if (canSyncReading) {
                    dirty(row.bookId)
                    reading.sync(row.bookId, false)
                }
            }
            display(index!!)
        }
    }

    fun refreshBook(row:RecentFileItem)=launch(cloudText(R.string.cl_lib_refresh_reading_data)) {
        if (!canSyncReading) return@launch
        refreshNow()
        reading.sync(row.bookId,true)
        display(index!!)
    }

    private suspend fun extract(row:RecentFileItem):BookMetadataEdit {
        if(row.type==FileType.PDF) {
            val uri=requireNotNull(row.getUri())
            return requireNotNull(context.contentResolver.openFileDescriptor(uri,"r")).use { fd ->
                var fields=BookMetadataEdit(null,null,null,null,null)
                PdfiumEngineProvider.withPdfium {
                    PdfiumCoreProvider.core.newDocument(fd).use { doc ->
                        val meta=doc.getDocumentMeta()
                        fields=fields.copy(title=meta.title,author=meta.author)
                    }
                }
                fields
            }
        }
        val embedded=EmbeddedEbookMetadataExtractor.extract(row.type,row.displayName,{ input(row) },false)
        return BookMetadataEdit(embedded.title,embedded.author,embedded.seriesName,embedded.seriesIndex,embedded.description)
    }

    fun recoverMetadata(row:RecentFileItem)=launch(cloudText(R.string.cl_lib_re_extract_metadata_16486)) {
        if (!allowManagement()) return@launch
        val r=requireNotNull(record(row.bookId))
        require(!remote.readOnly && hash(row)==(r.scope.bookHash to r.length))
        remote.confirmRecord(r)
        restoreLocalCover(row,r)
        val extracted=JsonObject(extract(row).fields().filterValues { it!=JsonNull })
        if(extracted.isEmpty()) throw SetupFailure(cloudText(R.string.cl_lib_no_metadata_found_original_kept))
        check(hash(row)==(r.scope.bookHash to r.length))
        reading.recover(r,extracted)
        reading.sync(row.bookId,false)
        display(index!!)
        ui.message=cloudText(R.string.cl_lib_checked_user_edits_take_priority_the_original_record, extracted.keys.joinToString())
    }

    fun downloadSource(source:OpdsCatalog,entry:OpdsEntry,link:OpdsAcquisition)=launch(entry.title) {
        acquire(AdditionalSource(source),entry,link)
    }

    fun export(row:RecentFileItem,destination:android.net.Uri)=launch(cloudText(R.string.cl_lib_export_original)) {
        val r=requireNotNull(record(row.bookId))
        val file=File.createTempFile("original",".part",context.cacheDir)
        try {
            val job=currentCoroutineContext().job
            file.outputStream().use { out ->
                remote.verify(r,out) { job.ensureActive();progress(row.displayName,cloudText(R.string.cl_lib_reading),it,r.length) }
            }
            job.ensureActive()
            requireNotNull(context.contentResolver.openOutputStream(destination,"wt")).use { output ->
                file.inputStream().use { check(it.copyTo(output)==r.length) }
            }
        } finally { file.delete() }
    }

    fun cancel() { task?.cancel() }

    fun retryTransfer(id: String) {
        if (working) return
        if (manager.provider == null) { ui.requireSignIn(); return }
        val original = TransferRequestScope(manager)
        scope.launch {
            val row = store.getFileByBookId(id) ?: ui.catalog.value.books[id]?.row(id)
            if (!original.current() || manager.provider == null) return@launch
            if (row == null) { transfers.rows.remove(id); return@launch }
            if (row.isAvailable && record(id) != null && original.binding?.mode == Mode.SFTP)
                verifyPrompt = row
            else request(listOf(row), original = original)
        }
    }

    // Match launch() lock order. In particular an offline hash must finish in its original
    // queue before a new permission can take over, even if the role name has not changed.
    suspend fun connectReader(login: ReaderEnrollment) = withContext(Dispatchers.IO) {
        loaded.await()
        lock.withLock {
            val prior = manager.state
            manager.connectReader(login)
            if (prior != null && prior != manager.state) clearProjection()
        }
    }

    suspend fun beforeActivation() = withContext(Dispatchers.IO) {
        loaded.await()
        lock.withLock {
            val data = index ?: throw SetupFailure(cloudText(R.string.cl_lib_reconnect_and_refresh_your_personal_library_before_activating))
            if (manager.queue.snapshot().isNotEmpty() ||
                data.books.values.any { prefs.contains(pref("dirty/" + localId(it))) } ||
                prefs.getBoolean(pref("shelfPending"), false))
                throw SetupFailure(cloudText(R.string.cl_lib_reconnect_and_refresh_personal_sftp_to_finish_pending))
        }
    }

    /** Caller holds the library lock. Never move a pending operation between writer identities. */
    fun requireWriterIdle() {
        if (manager.queue.snapshot().isNotEmpty() || prefs.contains(pref("approvedDeletion")) ||
            prefs.getBoolean(pref("shelfPending"), false) ||
            index?.books?.values?.any { prefs.contains(pref("dirty/" + localId(it))) } == true)
            throw SetupFailure(cloudText(R.string.cl_lib_reconnect_the_previous_writer_and_finish_transfers_reading))
    }

    /** Serialize the change with queued refreshes and capture recovery only under the old binding. */
    suspend fun switchOwnerWriter(block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        loaded.await()
        lock.withLock { block() }
    }

    /** Only an interactive owner transport change calls this, after matching endpoint and profile.
     * Preserve local associations. No server receipts, profiles or pending events cross grants. */
    fun rebindPersonal(next: ConnectionState) {
        val old = requireNotNull(manager.state)
        require(((old.mode == Mode.SFTP && next.mode == Mode.RESTRICTED) ||
            (old.mode == Mode.RESTRICTED && next.isOwnerFallback && next.rootId == old.rootId)) &&
            old.readerRole == null && next.readerRole == null && old.binding == next.binding &&
            old.profileId != null && old.profileId == next.profileId && old.profileKey != null)
        val to = requireNotNull(next.profileKey)
        val lib = old.binding.libraryId
        val edit = prefs.edit()
        for (book in index?.books.orEmpty().values) {
            val local = localId(book)
            val path = key(book)
            if (!reading.owns(local, book)) continue
            edit.putString("$lib/$to/id/$path", local)
            edit.putString("reader-owner/$local", "profiles/$to/$lib/$path/")
            // restoreVerified will hash the actual local copy again under the new identity.
            if (verifiedKey(book) in validLocal) edit.putLong("$lib/$to/verified/$path", 0L)
            edit.putString("$lib/$to/dirty/$local", UUID.randomUUID().toString())
        }
        reading.rebindShelves(requireNotNull(old.profileKey), to)
        check(edit.commit())
    }

    fun clearProjection() {
        confirmedProvider = null
        requestedOpen.clear()
        transfers.clear()
        extractionPrompt = null
        verifyPrompt = null
        hidePrompt = emptyList()
        removal = null
        uploadWarning = null
        additions.clear()
        approvedAdditions.clear()
        diagnostics = null
        recovery = null
        checkDamage = false
        toPublish = null
        catalogMessage = null
        validLocal.clear()
        reading.current = null
        reading.offer = null
        reading.reviewing = null
        reading.conflicts = emptyList()
        index = null
        rejectedRevision = null
        hidden = emptySet()
        ui.catalog.value = SftpCatalog()
        status = null
        batch = emptyList()
    }

    suspend fun forget() = withContext(Dispatchers.IO) {
        loaded.await()
        lock.withLock {
            // Discard the outgoing projection before dropping its binding. Never
            // erase local annotations, pending edits, or original book files.
            val id = library
            if (id != null) {
                val edit = prefs.edit().remove(pref("index"))
                for (key in prefs.all.keys) {
                    if (key.startsWith(pref("verified/")) || key.startsWith(pref("cover/"))) edit.remove(key)
                }
                check(edit.commit())
            }
            manager.forget()
            clearProjection()
        }
    }
    fun refresh(force:Boolean=false,inspectDamage:Boolean=false,afterLogin:Boolean=false) {
        if(manager.provider==null) { ui.requireSignIn();return }
        if ((force || inspectDamage) && !allowManagement()) return
        val trigger = when {
            force -> LibraryAction.OTHER
            afterLogin -> LibraryAction.AFTER_LOGIN
            else -> LibraryAction.REFRESH
        }
        launch(cloudText(R.string.cl_lib_cloud_library), trigger) {
            val approval = pref("approvedDeletion")
            if (canManageLibrary) prefs.getString(approval, null)?.let { saved ->
                val scope = Json.parseToJsonElement(saved).jsonObject
                val outcome = try {
                    remote.reconcileRemoval(scope)
                } catch (failure: SetupFailure) {
                    // An older helper may have left a partial deletion journal.
                    // Keep ambiguous evidence. A clean revision permits browsing only.
                    if (failure.reason != "CONFLICT") throw failure
                    remote.cleanRevision()
                    val operation = scope.getValue("operationId").jsonPrimitive.content
                    check(prefs.edit().putString(pref("unresolvedDeletion/$operation"), saved)
                        .remove(approval).commit())
                    ui.message = cloudText(R.string.cl_lib_deletion_could_not_be_confirmed_local_files_kept)
                    refreshNow()
                    return@launch
                }
                check(prefs.edit().remove(approval).commit())
                ui.message = when (outcome) {
                    "aborted", "absent" -> cloudText(R.string.cl_lib_deletion_did_not_complete_your_local_copy_was)
                    "removalPending" -> cloudText(R.string.cl_lib_book_retired_review_leftover_files_on_the_server)
                    else -> cloudText(R.string.cl_lib_remote_deletion_confirmed_review_any_local_copy_separately)
                }
            }
            if(force) {
                refreshNow(true,inspectDamage)
                publishPending()
                val data=requireNotNull(index)
                ui.message=cloudText(R.string.cl_lib_catalog_rebuilt_on_this_phone_books_issues, data.books.size, data.problems.size, catalogMessage ?: cloudText(R.string.cl_lib_read_only_no_remote_files_changed))

                return@launch
            }
            drain()
            refreshNow()
            reading.refresh()
            if (remote.profileReader == null) refreshNow()
            display(requireNotNull(index))
        }
    }

    fun pullInventory() {
        if (refreshing) return
        // Include time queued behind a transfer. Session changes and cancellation can
        // end the job before its action runs, so clear the indicator on completion.
        refreshing = true
        launch(cloudText(R.string.cl_lib_refresh_library), LibraryAction.REFRESH, onComplete = { refreshing = false }) { refreshNow() }
    }

    fun audit()=launch(cloudText(R.string.cl_lib_verify_library)) {
        if (!allowManagement()) return@launch
        val data=remote.inventory(inspectDamage=true,hints=index)
        diagnostics=data.takeIf { it.problems.isNotEmpty() }
        index?.let(::display)
        val problems=data.problems.values.toMutableList()
        var completed=0
        for((i,r) in data.books.values.withIndex()) {
            val job=currentCoroutineContext().job
            status=TransferStatus(r.name,cloudText(R.string.cl_lib_verifying_of, i+1, data.books.size),0,r.length)
            try {
                job.ensureActive()
                // Membership inspection already hashed the complete object on this revision.
                if(r.damage==null) remote.verify(r) { job.ensureActive();progress(r.name,cloudText(R.string.cl_lib_verifying),it,r.length) }
            } catch (cancel:CancellationException) {
                ui.message=cloudText(R.string.cl_lib_verification_cancelled_checked_of_books_issues_so_far, completed, data.books.size, problems.size, problems.take(12).joinToString("\n", transform = ::cloudDiagnostic))

                throw cancel
            } catch(e:IntegrityFailure) { problems.add(r.name+" · "+cloudDiagnostic(e.reason)) }
            completed++
        }
        check(remote.cleanRevision()==data.revision)
        ui.message=cloudText(R.string.cl_lib_books_verified_issues, data.books.size, problems.size, problems.take(12).joinToString("\n", transform = ::cloudDiagnostic))
    }
    private var last=0L
    private fun progress(title:String,phase:String,count:Long,total:Long, payload: Boolean = false) {
        val now=android.os.SystemClock.elapsedRealtime()
        if(count==total || now-last>=100) {
            status=TransferStatus(title,phase,count,total,payload)
            transfers.report(TransferStatus(title,phase,count,total,payload))
            last=now
        }
    }

    fun added(ids:List<String>,explicit:Boolean=false) {
        val binding = manager.state ?: return
        if(ids.isEmpty() || !canManageLibrary) return
        scope.launch {
            loaded.await()
            if (binding != manager.state || !canManageLibrary) return@launch
            val fresh=ids.distinct().filterNot { it in index?.books.orEmpty() }
            if(fresh.size!=ids.distinct().size) ui.message=cloudText(R.string.cl_lib_already_in_cloud_library)
            if(fresh.isEmpty()) return@launch
            when(if(explicit) null else prefs.getString(pref("import"),null)) {
                "device" -> Unit
                "upload" -> queueImports(fresh)
                else -> batch=(batch+fresh).distinct()
            }
        }
    }
    fun answer(upload:Boolean,save:Boolean) {
        val ids=batch
        batch=emptyList()
        if (!canManageLibrary) return
        if(save) prefs.edit().putString(pref("import"),if(upload) "upload" else "device").apply()
        if(upload) queueImports(ids)
    }
    private fun queueImports(ids:List<String>) {
        val binding = manager.state ?: return
        scope.launch {
            val rows = ids.mapNotNull { store.getFileByBookId(it) }
            if (manager.state == binding && canManageLibrary) request(rows)
        }
    }
    fun request(items:List<RecentFileItem>,read:Boolean=false,manual:Boolean=false,
                original: TransferRequestScope = TransferRequestScope(manager)) {
        if(items.isEmpty()) return
        val connection = original.binding ?: run { ui.requireSignIn(); return }
        val id = connection.binding.libraryId
        if (!original.current() || items.any { it.isAvailable } && !allowManagement()) return
        if(read) requestedOpen.addAll(items.map { it.bookId })
        items.forEach(transfers::queue)
        launch(items.first().displayName) {
            require(library==id)
            for(row in items) {
                transfers.start(row.bookId, row.cardTitle(), if(row.isAvailable) Work.UPLOAD else Work.DOWNLOAD)
                require(!row.isOpdsStream() && row.sourceFolderUri==null)
                if(record(row.bookId)?.format=="UNKNOWN") throw SetupFailure(cloudText(R.string.cl_lib_unavailable_metadata_add_a_matching_local_copy_and))
                val k=record(row.bookId)?.scope
                if(!row.isAvailable) require(k!=null)
                if(!original.queue().snapshot().any { it.libraryId==id && it.localId==row.bookId }) {
                    val hash=k?.bookHash ?: hash(row).first
                    original.queue().enqueue(Pending(id,hash,k?.generationId ?: AnnotationIds.next(),row.bookId,
                        if(row.isAvailable) Work.UPLOAD else Work.DOWNLOAD, profileKey = connection.profileKey))
                }
                if (manager.provider == null) transfers.stop(cloudText(R.string.cl_lib_sign_in_to_resume))
                else transfers.queued(row)
            }
            if(manager.provider==null) { ui.requireSignIn();return@launch }
            drain(if(manual) items.first().bookId else null)
        }
    }
    private fun input(item:RecentFileItem):InputStream {
        val uri=requireNotNull(item.getUri())
        require(uri.scheme in setOf("file","content"))
        return context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
    }
    private suspend fun hash(row:RecentFileItem):Pair<String,Long> {
        val md=MessageDigest.getInstance("SHA-256")
        val job=currentCoroutineContext().job
        var total=0L
        input(row).use { source ->
            val buf=ByteArray(65536)
            while(true) {
                job.ensureActive()
                val n=source.read(buf)
                if(n<0) break
                md.update(buf,0,n);total+=n
                progress(row.displayName,cloudText(R.string.cl_lib_hashing),total,row.fileSize.coerceAtLeast(1))
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) } to total
    }

    fun answerAddAgain(prompt: AddAgain, proceed: Boolean) {
        if (!additions.remove(prompt) || !proceed || !allowManagement()) return
        launch(prompt.title) {
            val queue = prompt.source.queue()
            val work = prompt.upload
            if (queue.snapshot().any { it.localId == work.localId || it.bookHash == work.bookHash } ||
                !canManageLibrary || remote.deletionHead(work.bookHash) != prompt.head)
                throw SetupFailure(cloudText(R.string.cl_lib_readd_changed))
            queue.enqueue(work)
            approvedAdditions[work] = prompt
            drain()
        }
    }

    fun answerSizeWarning(prompt: SftpUploadWarning, proceed: Boolean) {
        launch(cloudText(R.string.cl_lib_cloud_uploads)) {
            if (uploadWarning !== prompt || manager.state?.binding != prompt.binding) return@launch
            if (!proceed) {
                manager.queue.cancelUploads(prompt.binding.libraryId, prompt.uploads.mapTo(hashSetOf()) { it.operationId })
                prompt.uploads.forEach { transfers.rows.remove(it.localId) }
                uploadWarning = null
                return@launch
            }
            uploadWarning = null
            if (manager.provider == null) { ui.requireSignIn(); return@launch }
            drain(approved = prompt)
        }
    }

    // Establish whether an interrupted upload already published before counting additions.
    // Restaging creates a new operation ID, which needs its own approval.
    fun uploadCheckpoints(): Map<String,JsonObject> = manager.queue.snapshot().filter {
        it.work == Work.UPLOAD && it.uncertain && it.libraryId == library
    }.mapNotNull { row ->
        val raw = prefs.getString(pref("receipt/" + row.operationId), null) ?: return@mapNotNull null
        val args = Json.parseToJsonElement(raw).jsonObject
        val scope = args.getValue("scope").jsonObject
        require(scope["sha256"] == JsonPrimitive(row.bookHash) && scope["generationId"] == JsonPrimitive(row.generationId))
        row.operationId to args
    }.toMap()

    private fun reconcileUpload(provider: RemoteProvider, work: Pending): Pending {
        if (!work.uncertain) return work
        val op = work.operationId
        val receipt = pref("receipt/$op")
        var restage = true
        prefs.getString(receipt, null)?.let {
            val args = Json.parseToJsonElement(it).jsonObject
            val scope = args.getValue("scope").jsonObject
            require(scope["sha256"] == JsonPrimitive(work.bookHash) && scope["generationId"] == JsonPrimitive(work.generationId))
            var proof = try {
                provider.request(Command.STATUS, args, op)
            } catch (e: SetupFailure) {
                if (e.reason != "TOMBSTONED" || provider.state.mode != Mode.RESTRICTED) throw e
                val live = provider.discover().inventory
                if (live.incomplete || work.bookHash !in live.retired ||
                    live.books[work.bookHash]?.scope?.generationId == work.generationId) throw e
                // The existing generation check below keeps the local copy and stops this queue row.
                buildJsonObject { put("state", "complete") }
            }
            if (proof["state"] == JsonPrimitive("verified") && provider.state.mode == Mode.RESTRICTED) {
                val revision = provider.cleanRevision()
                val expected = scope.getValue("expectedRevision").jsonPrimitive.long
                if (revision < expected) throw SetupFailure(cloudText(R.string.cl_lib_library_revision_decreased_check_the_server_before_retrying))
                if (revision == expected || remote.discover().inventory.books.containsKey(work.bookHash))
                    proof = provider.request(Command.COMMIT, args, op)
                else proof = buildJsonObject { put("state", "staging") } // Never reuse a stale operation.
            }
            if (proof["state"] == JsonPrimitive("published") ||
                (proof["state"] == JsonPrimitive("indeterminate") && provider.state.mode == Mode.RESTRICTED)) {
                proof = provider.request(Command.COMMIT, JsonObject(args + ("finalizeOnly" to JsonPrimitive(true))), op)
            }
            when (proof["state"]?.jsonPrimitive?.content) {
                "complete" -> restage = false
                "duplicate" -> { provider.confirmDuplicate(args, proof); restage = false }
                "absent", "staging", "aborted" -> Unit
                else -> throw SetupFailure(cloudText(R.string.cl_lib_the_server_could_not_confirm_the_interrupted_upload))
            }
            prefs.edit().remove(receipt).apply()
        }
        if (restage) return manager.queue.restage(op)
        manager.queue.reconcile(op, false)
        return work.copy(uncertain = false)
    }

    private suspend fun drain(manual: String? = null, approved: SftpUploadWarning? = null) {
        val changed = manager.queue.snapshot().isNotEmpty()
        drainTransfers(manual, approved)
        if (changed && manager.provider?.profileReader != null) reading.syncShelves()
    }

    private suspend fun drainTransfers(manual: String?, approved: SftpUploadWarning?) {
        val q = manager.queue
        val id = requireNotNull(library)
        val provider = remote
        check(provider.state == manager.state)
        val pending = q.snapshot().filter { it.libraryId == id }
        if ((provider.state.mode == Mode.RESTRICTED || provider.state.isOwnerFallback) && pending.any { it.profileKey != provider.state.profileKey })
            throw SetupFailure(cloudText(R.string.cl_lib_a_transfer_was_queued_with_different_permissions_reconnect))
        if (!canManageLibrary && pending.any { it.work != Work.DOWNLOAD })
            throw SetupFailure(cloudText(R.string.cl_lib_a_pending_transfer_needs_the_original_library_grant))
        additions.removeAll { !it.source.current() }
        approvedAdditions.keys.retainAll(pending.toSet())
        val checkSize = provider.state.mode == Mode.SFTP && pending.any { it.work == Work.UPLOAD }
        val batch = pending.map {
            currentCoroutineContext().ensureActive()
            reconcileUpload(provider, it)
        }

        // Hand the decision back to the UI without holding a queue item or the library mutex.
        // Downloads and verification of existing books can proceed in the meantime.
        fun review(rejectedByPublisher: Boolean = false): Set<Pending> {
            val data = requireNotNull(index)
            val prompt = sftpUploadWarning(provider.state, data.books.keys, data.retired - approvedAdditions.keys.map { it.bookHash }.toSet(),
                q.snapshot(), approved, rejectedByPublisher)
            uploadWarning = prompt
            val waiting = prompt?.uploads.orEmpty()
            for (item in waiting) {
                val row = transfers.rows[item.localId] ?: continue
                transfers.rows[item.localId] = row.copy(step = TransferStep.WAITING, phase = cloudText(R.string.cl_lib_confirm_sftp_upload))
            }
            return waiting
        }
        var waiting = if (checkSize) {
            refreshNow()
            review()
        } else {
            uploadWarning = null
            emptySet()
        }
        for ((i, item) in batch.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (item in waiting) continue
            val work = item
            val op = work.operationId
            val receipt = pref("receipt/$op")
            val local = store.getFileByBookId(work.localId)
            transfers.start(work.localId, local?.cardTitle() ?: ui.catalog.value.books[work.localId]?.name ?: cloudText(R.string.cl_lib_book), work.work)
            if (!checkSize || i > 0) refreshNow()
            val book=index!!.books[work.bookHash]
            val approval = approvedAdditions[work]
            if (approval != null && (!approval.source.current() || book != null ||
                    work.bookHash !in index!!.retired || work.bookHash in index!!.problems)) {
                q.cancelUploads(id, setOf(op))
                approvedAdditions.remove(work)
                transfers.rows.remove(work.localId)
                ui.message = cloudText(R.string.cl_lib_readd_changed)
                continue
            }
            if(approval == null && work.bookHash in index!!.retired && book?.scope?.generationId!=work.generationId) {
                // Do not silently attach an old retry to another generation.
                q.start(id,op) ?: return
                q.finish(op,true)
                transfers.stop(cloudText(R.string.cl_lib_deleted_remotely))
                transfers.rows.remove(work.localId)
                if (book == null && work.work == Work.UPLOAD && local?.isAvailable == true &&
                    !local.isDeleted && work.bookHash !in index!!.problems && canManageLibrary) {
                    val head = provider.deletionHead(work.bookHash)
                    if (head == null) ui.message = cloudText(R.string.cl_lib_readd_changed)
                    else if (additions.none { it.upload.bookHash == work.bookHash }) {
                        val fresh = Pending(id, work.bookHash, AnnotationIds.next(), work.localId,
                            Work.UPLOAD, profileKey = provider.state.profileKey)
                        additions.add(AddAgain(TransferRequestScope(manager), fresh, local.cardTitle(), head))
                    }
                } else ui.message=cloudText(R.string.cl_lib_deleted_on_another_device_local_copy_and_reading)
                continue
            }
            val title=local?.displayName ?: book?.name ?: cloudText(R.string.cl_lib_book)
            val uploading=work.work==Work.UPLOAD
            if(uploading && book==null && enabled("wifi") && !wifi()) {
                status=TransferStatus(title,cloudText(R.string.cl_lib_waiting_for_wi_fi))
                transfers.stop(cloudText(R.string.cl_lib_waiting_for_wi_fi))
                continue
            }
            val active=q.start(id,op) ?: return
            check(active.operationId==op)
            last=0L
            var done=false
            var needsApproval = false
            try {
                val job=currentCoroutineContext().job
                if(uploading) {
                    val row=requireNotNull(local)
                    val (digest,len)=hash(row)
                    if(digest!=work.bookHash) throw IntegrityFailure(cloudText(R.string.cl_lib_local_file_changed))
                    if (book != null && book.length == len && localId(book) != row.bookId &&
                        store.getFileByBookId(localId(book))?.isAvailable == true) {
                        // A matching upload must never divert an existing download’s history to this row.
                        ui.message = cloudText(R.string.cl_lib_already_downloaded_under_this_profile_your_separate_local)
                        done = true
                        continue
                    }
                    if(book==null) {
                        if(provider.readOnly) throw SecurityException()
                        val cover=runCatching {
                            val path=requireNotNull(row.coverImagePath)
                            File(path).inputStream().use { cloudThumbnail(it.readBytesLimitedCover()) }
                        }.getOrNull()
                        val rec=EntryRecord.create(BookGeneration(id,digest,work.generationId),len,
                            row.displayName.substringAfterLast('/').substringAfterLast('\\'),row.type.name,
                            original(row).fields(),System.currentTimeMillis(),cover,predecessor = approval?.head)
                        val updated=provider.publish(rec,op,cover,{
                            object:FilterInputStream(input(row)) {
                                var sent=0L
                                override fun read(b:ByteArray,off:Int,len:Int):Int {
                                    job.ensureActive()
                                    if(enabled("wifi") && !wifi()) throw SetupFailure(cloudText(R.string.cl_lib_waiting_for_wi_fi))
                                    val n=super.read(b,off,len)
                                    if(n>0) { sent+=n;progress(title,cloudText(R.string.cl_lib_uploading),sent,rec.length, payload = true) }
                                    return n
                                }
                            }
                        }, previous = index, allowLargeSftp = approved?.covers(provider.state, work) == true) { args->check(prefs.edit().putString(receipt,args.toString()).commit()) }
                        accept(updated,true)
                    } else if(!pending[i].uncertain) ui.message=cloudText(R.string.cl_lib_already_in_cloud_library)
                    val actual=index!!.books.getValue(digest)
                    if(actual.length!=len) throw IntegrityFailure(cloudText(R.string.cl_lib_length_mismatch))
                    if (actual.data["predecessorTombstoneDigest"] != JsonNull && localId(actual) != row.bookId) {
                        // Also applies after a lost commit response. Never transfer the previous
                        // generation’s local notes, shelf membership or reading position.
                        check(actual.scope.generationId == work.generationId)
                        val latest = store.getFileByBookId(row.bookId)
                        if (latest?.canBindFreshGeneration() != true ||
                            prefs.contains("reader-owner/"+row.bookId) || prefs.contains(pref("dirty/"+row.bookId)) ||
                            AppDatabase.getDatabase(context).shelfDao().getAllBookShelfCrossRefs().first()
                                .any { it.bookId == row.bookId }) {
                            check(prefs.edit().remove(receipt).commit())
                            ui.message = cloudText(R.string.cl_lib_readd_separate)
                            done = true
                            continue
                        }
                    }
                    check(prefs.edit().putString(pref("id/"+key(actual)),row.bookId).remove(receipt).commit())
                    display(index!!)
                    if(provider.state.mode==Mode.SFTP && manual!=work.localId && (!enabled("verify") || !wifi()))
                        { transfers.stop(cloudText(R.string.cl_lib_verification_pending)); ui.message=cloudText(R.string.cl_lib_uploaded_verification_pending);continue }
                    status=TransferStatus(title,cloudText(R.string.cl_lib_verifying),0,len)
                    transfers.report(TransferStatus(title,cloudText(R.string.cl_lib_verifying),0,len))
                    provider.verify(actual) {
                        job.ensureActive()
                        if(provider.state.mode==Mode.SFTP && manual!=work.localId && !wifi()) throw SetupFailure(cloudText(R.string.cl_lib_uploaded_verification_pending))
                        progress(title,cloudText(R.string.cl_lib_verifying),it,len)
                    }
                    job.ensureActive()
                    check(hash(requireNotNull(store.getFileByBookId(row.bookId)))==(digest to len))
                    refreshNow()
                    check(index!!.books[digest]==actual)
                    stamp(actual)
                    reading.bindLocal(row.bookId)
                    if(book==null && !pending[i].uncertain && row.editable()!=original(row)) {
                        val first=original(row).fields()
                        reading.saveMetadata(row,JsonObject(row.editable().fields().filter { it.value!=first[it.key] }),null)
                    }
                    dirty(row.bookId)
                } else {
                    val record=requireNotNull(book)
                    val id=work.localId
                    if (record.scope != BookGeneration(work.libraryId, work.bookHash, work.generationId) ||
                        localId(record) != id || this.record(id) != record)
                        throw SetupFailure(cloudText(R.string.cl_lib_this_download_no_longer_matches_the_selected_cloud))
                    val row=requireNotNull(ui.catalog.value.books[id]?.row(id))
                    // Room can commit the file before the queue acknowledgement survives a restart.
                    // Check live generation evidence and hash the private copy before completing it.
                    if (local?.isAvailable == true) {
                        if (local.type != row.type || local.isOpdsStream() || local.getUri()?.scheme != "file" ||
                            localCopy(local, record)?.managed == null)
                            throw SetupFailure(cloudText(R.string.cl_lib_a_different_local_file_occupies_this_download_file))
                        provider.confirmRecord(record)
                        refreshNow()
                        val current = store.getFileByBookId(id)
                        if (this.record(id) != record || localId(record) != id || current?.isAvailable != true ||
                            current.uriString != local.uriString || current.sourceFolderUri != null || current.type != row.type)
                            throw SetupFailure(cloudText(R.string.cl_lib_the_book_changed_during_verification_download_kept_refresh))
                        job.ensureActive()
                        stamp(record)
                        done=true
                        if (requestedOpen.remove(id)) withContext(Dispatchers.Main) { open(current) }
                        continue
                    }
                    val file=BookImporter(context).createBookFile(UUID.randomUUID().toString()+"."+row.type.name.lowercase())
                    var installed=false
                    try {
                        file.outputStream().use { out ->
                            provider.verify(record,out) { job.ensureActive();progress(title,cloudText(R.string.cl_lib_downloading),it,record.length, payload = true) }
                            out.fd.sync()
                        }
                        job.ensureActive()
                        refreshNow()
                        check(index!!.books[record.scope.bookHash]==record)
                        check(store.getFileByBookId(id)?.isAvailable!=true)
                        val saved=row.copy(uriString=file.toUri().toString(),isAvailable=true)
                        val image=ui.catalog.value.covers[id] ?: restoreLocalCover(saved,record)
                        val newRow=saved.copy(coverImagePath=image,
                            dateAddedTimestamp=System.currentTimeMillis(),fileContentModifiedTimestamp=file.lastModified())
                        withContext(NonCancellable) {
                            // Shelf sync can insert a detached parent while the file is in flight.
                            // A missing original still has a URI and needs its own guarded repair.
                            installed = when {
                                local == null && id in store.insertDownloads(listOf(newRow)) -> true
                                local?.uriString == null -> store.attachCloudDownload(newRow)
                                local.type != row.type -> false
                                else -> store.restoreMissingOriginal(local, file.toUri())
                            }
                            if (!installed) throw SetupFailure(cloudText(R.string.cl_lib_the_local_entry_changed_or_belongs_to_a))
                            stamp(record)
                        }
                        if (requestedOpen.remove(id)) {
                            val restored = if (local == null) newRow else local.copy(uriString = newRow.uriString, isAvailable = true)
                            withContext(Dispatchers.Main) { open(restored) }
                        }
                    } finally {
                        if(!installed && store.getFileByBookId(id)?.uriString!=file.toUri().toString()) file.delete()
                    }
                }
                done=true
            } catch (_: SftpSizeWarning) {
                // The publisher saw a larger library at its last check, before staging any bytes.
                needsApproval = true
                transfers.stop(cloudText(R.string.cl_lib_confirm_sftp_upload))
            } catch(e:Exception) {
                if(e is IntegrityFailure && book!=null) {
                    prefs.edit().remove(verifiedKey(book)).apply()
                    display(index!!)
                }
                throw e
            } finally {
                approvedAdditions.remove(work)
                q.finish(op,done)
                if (done) transfers.complete(work.localId)
            }
            if (needsApproval) {
                q.reconcile(op, false)
                waiting = review(rejectedByPublisher = true)
            }
        }
    }
    private fun stamp(r:EntryRecord) {
        check(prefs.edit().putLong(verifiedKey(r),System.currentTimeMillis()).commit())
        validLocal.add(verifiedKey(r))
        display(index!!)
    }

    fun opened(id:String) {
        if(library==null || !canSyncReading) return
        if(reading.current!=id) leave()
        reading.current=id
        if(manager.provider!=null) launch(cloudText(R.string.cl_lib_reading_data), LibraryAction.READING) {
            refreshNow()
            reading.sync(id,true)
            display(index!!)
        }
    }
    fun dirty(id:String) {
        if(library!=null && canSyncReading) prefs.edit().putString(pref("dirty/$id"),UUID.randomUUID().toString()).apply()
    }
    fun leave(id:String?=reading.current) {
        if(id==null || library==null || !canSyncReading) return
        if(reading.current==id) { reading.current=null;reading.offer=null }
        dirty(id)
        if(manager.provider!=null) launch(cloudText(R.string.cl_lib_saving_reading_data), LibraryAction.READING) {
            refreshNow()
            reading.sync(id,false)
            display(index!!)
        }
    }
    fun hide(id:String,value:Boolean) {
        reading.hide(id,value)
        index?.let(::display)
        leave(id)
    }

    fun remove(rows:List<RecentFileItem>,permanent:Boolean) {
        if (permanent && !allowManagement()) return
        if (rows.isEmpty()) return
        val selected = rows.toList()
        val expected = selected.map { record(it.bookId)?.scope }
        launch(if (permanent) cloudText(R.string.cl_lib_prepare_deletion) else cloudText(R.string.cl_lib_remove_download)) {
            refreshNow()
            val provider = remote
            val books = selected.mapIndexed { i, row ->
                val r = record(row.bookId)
                    ?: throw SetupFailure(cloudText(R.string.cl_lib_this_book_is_no_longer_in_the_cloud))
                if (r.scope != expected[i]) changedDeletion()
                if (r.damage != null || diagnostics?.problems?.containsKey(r.scope.bookHash) == true)
                    throw SetupFailure(cloudText(R.string.cl_lib_original_kept_review_the_damaged_book_in_library))
                r to row.bookId
            }
            if (permanent) {
                if (provider.readOnly) throw SecurityException()
                val plans = provider.prepareRemovals(books, AnnotationIds.device, System.currentTimeMillis())
                if (provider !== manager.provider) changedDeletion()
                removal = RemovalPrompt(provider, selected.mapIndexed { i, row ->
                    ReviewedRemoval(row, books[i].first, plans[i])
                })
                return@launch
            }
            for ((i,row) in selected.withIndex()) {
                val record = books[i].first
                val file=localCopy(row,record)
                    ?: throw SetupFailure(cloudText(R.string.cl_lib_this_download_is_already_gone_refresh_the_library))
                remote.verify(record,readBack=true)
                refreshNow()
                if (this@PrimaryLibrary.record(row.bookId)!=record || localCopy(row,record)!=file)
                    throw SetupFailure(cloudText(R.string.cl_lib_the_book_changed_during_verification_download_kept_refresh))
                detach(row,file)
            }
        }
    }

    private fun changedDeletion(): Nothing = throw SetupFailure(cloudText(R.string.cl_lib_delete_changed))

    // Membership says nothing about ownership of the source file. Only unlink direct,
    // regular children of the private books directory. Never unlink an external URI.
    private data class LocalCopy(val managed: File?)
    private suspend fun localCopy(row: RecentFileItem, r: EntryRecord): LocalCopy? {
        val db = store.getFileByBookId(row.bookId)
        if (!row.isAvailable) { check(db?.isAvailable != true); return null }
        if (db == null || !db.isAvailable || db.uriString != row.uriString)
            throw SetupFailure(cloudText(R.string.cl_lib_the_local_copy_moved_or_is_no_longer))
        if (db.sourceFolderUri != null) throw SetupFailure(cloudText(R.string.cl_lib_this_file_belongs_to_a_linked_folder_manage))
        val uri = requireNotNull(row.getUri())
        val managed = when (uri.scheme) {
            "content" -> null
            "file" -> {
                val path = File(requireNotNull(uri.path))
                val dir = File(context.filesDir, "books")
                if (!path.isAbsolute || !path.isFile || !uri.authority.isNullOrEmpty())
                    throw SetupFailure(cloudText(R.string.cl_lib_doxa_can_t_locate_the_local_file_restore))
                when {
                    path.parentFile?.canonicalFile != dir.canonicalFile -> null
                    dir.canonicalFile != File(context.filesDir.canonicalFile,"books") ||
                        path.canonicalFile != File(dir.canonicalFile,path.name) ->
                        throw SetupFailure(cloudText(R.string.cl_lib_original_kept_check_the_local_file_path))
                    else -> path.canonicalFile
                }
            }
            else -> throw SetupFailure(cloudText(R.string.cl_lib_original_kept_unsupported_local_source))
        }
        if (hash(row) != (r.scope.bookHash to r.length))
            throw IntegrityFailure(cloudText(R.string.cl_lib_local_file_changed))
        return LocalCopy(managed)
    }

    private suspend fun detach(row: RecentFileItem, copy: LocalCopy) = withContext(NonCancellable) {
        val uri = requireNotNull(row.uriString)
        if (!store.detachDownload(row.bookId, uri))
            throw SetupFailure(cloudText(R.string.cl_lib_the_local_library_entry_changed_file_kept_refresh))
        if (copy.managed != null && !copy.managed.delete()) {
            if (!store.restoreDownload(row.bookId, uri))
                throw SetupFailure(cloudText(R.string.cl_lib_doxa_couldn_t_delete_the_file_or_restore))
            throw SetupFailure(cloudText(R.string.cl_lib_android_couldn_t_delete_the_file_download_kept))
        }
        transfers.forget(row.bookId)
        record(row.bookId)?.let {
            validLocal.remove(verifiedKey(it))
            prefs.edit().remove(verifiedKey(it)).apply()
        }
        display(index!!)
    }
    fun confirm(prompt: RemovalPrompt) {
        if (removal !== prompt || !allowManagement()) return
        removal = null
        val items = prompt.items
        val size = items.size
        val title = items.singleOrNull()?.row?.displayName ?: cloudText(R.string.cl_lib_books, size)
        launch(title) {
            val provider = prompt.provider
            if (manager.provider !== provider || !canManageLibrary) changedDeletion()
            var completed = 0
            for (item in items) {
                val name = item.row.displayName
                try {
                    currentCoroutineContext().ensureActive()
                    if (size > 1) status = TransferStatus(title, cloudText(R.string.cl_lib_delete_progress,
                        completed + 1, size, name), completed.toLong(), size.toLong())
                    if (!deleteReviewed(provider, item)) {
                        val reason = cloudText(R.string.cl_lib_book_retired_leftover_files_need_review)
                        ui.message = if (size == 1) reason else cloudText(R.string.cl_lib_delete_stopped,
                            name, completed, size, reason)
                        return@launch
                    }
                    completed++
                } catch (e: Exception) {
                    if (size == 1) throw e
                    val reason = if (e is CancellationException) cloudText(R.string.cl_lib_cancelled)
                        else libraryFailure(name, e)
                    val stopped = cloudText(R.string.cl_lib_delete_stopped, name, completed, size, reason)
                    if (e is CancellationException || e is UserAccessChanged || e is CloudConnectionLost ||
                        e is SetupFailure && e.reason in setOf("ACCESS_DENIED", "DENIED")) {
                        ui.message = stopped
                        throw e
                    }
                    if (e is IOException && e !is SetupFailure && e !is IntegrityFailure) confirmedProvider = null
                    throw SetupFailure(stopped)
                }
            }
            ui.message = if (size == 1) cloudText(R.string.cl_lib_permanently_deleted)
                else cloudText(R.string.cl_lib_delete_done, size)
        }
    }

    private suspend fun deleteReviewed(provider: RemoteProvider, item: ReviewedRemoval): Boolean {
        val (row, r, plan) = item
        if (provider !== manager.provider || !canManageLibrary || record(row.bookId) != r ||
            provider.cleanRevision() != plan.scope.getValue("expectedRevision").jsonPrimitive.long) changedDeletion()
        val file=localCopy(row,r)
        if (file != null && file.managed == null)
            throw SetupFailure(cloudText(R.string.cl_lib_remove_download_first_the_original_outside_doxa_will))
        if (provider !== manager.provider || !canManageLibrary) changedDeletion()
        val gated = provider.profileReader != null && provider.state.mode == Mode.RESTRICTED
        if (gated) {
            if (prefs.contains(pref("approvedDeletion")))
                throw SetupFailure(cloudText(R.string.cl_lib_a_previous_deletion_is_awaiting_confirmation_from_the))
            check(prefs.edit().putString(pref("approvedDeletion"),plan.scope.toString()).commit())
        }
        val result=provider.removeConfirmed(plan,plan.digest)
        check(result in setOf("complete","removalPending"))
        if (provider !== manager.provider) changedDeletion()
        if (gated) check(prefs.edit().remove(pref("approvedDeletion")).commit())
        if(file!=null) detach(row,file)
        store.deleteFilePermanently(listOf(row.bookId))
        reading.erase(r)
        val before=requireNotNull(index)
        val hash=r.scope.bookHash
        val revision=provider.cleanRevision()
        if(result=="complete" && before.revision+2==revision && before.books[hash]==r)
            accept(before.copy(books=before.books-hash,views=before.views-hash,
                retired=before.retired+hash,withoutSidecars=before.withoutSidecars-hash,
                revision=revision,checked=System.currentTimeMillis()),true)
        else refreshNow(true)
        return result == "complete"
    }
}

internal fun exportOriginal(resolver:android.content.ContentResolver,source:android.net.Uri,destination:android.net.Uri) {
    require(source!=destination)
    if(source.scheme=="file" && destination.scheme=="file")
        require(File(requireNotNull(source.path)).canonicalFile!=File(requireNotNull(destination.path)).canonicalFile)
    requireNotNull(resolver.openInputStream(source)).use { input ->
        requireNotNull(resolver.openOutputStream(destination,"wt")).use { output -> input.copyTo(output) }
    }
}
