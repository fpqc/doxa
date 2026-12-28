package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.*

/** One decision for the exact queued additions on this SSH binding. Never persist approval. */
internal data class SftpUploadWarning(val binding: Binding, val uploads: Set<Pending>, val atLimit: Boolean) {
    fun covers(state: ConnectionState, work: Pending) =
        state.mode == Mode.SFTP && state.binding == binding && work in uploads
}

internal fun sftpUploadWarning(
    state: ConnectionState, live: Set<String>, retired: Set<String>, pending: List<Pending>,
    approved: SftpUploadWarning? = null, rejectedByPublisher: Boolean = false
): SftpUploadWarning? {
    if (state.mode != Mode.SFTP) return null
    val additions = pending.filter { work ->
        work.libraryId == state.binding.libraryId && work.work == Work.UPLOAD && !work.uncertain &&
            work.bookHash !in live && work.bookHash !in retired
    }
    if (!rejectedByPublisher && !needsSftpSizeWarning(state.mode, live, additions.map { it.bookHash })) return null
    val waiting = additions.filterNot { approved?.covers(state, it) == true }.toSet()
    if (waiting.isEmpty()) return null
    return SftpUploadWarning(state.binding, waiting, rejectedByPublisher || live.size >= SFTP_BOOK_LIMIT)
}
