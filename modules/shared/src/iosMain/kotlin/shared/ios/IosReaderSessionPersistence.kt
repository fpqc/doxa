package io.github.fpqc.doxa.shared.ios

import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.MobileReaderSessionRestoreAction
import io.github.fpqc.doxa.shared.MobileReaderSessionRestoreCandidate
import io.github.fpqc.doxa.shared.MobileStartupBehavior
import io.github.fpqc.doxa.shared.mobileReaderSessionRestoreAction
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDefaults

private const val IosLastOpenBookIdDefaultsKey = "reader_ios_last_open_book_id_v1"
private const val IosLastOpenFileTypeDefaultsKey = "reader_ios_last_open_file_type_v1"
private const val IosStartupBehaviorDefaultsKey = "reader_ios_startup_behavior_v1"

internal fun loadIosReaderSessionBook(books: Collection<BookItem>): BookItem? {
    val defaults = NSUserDefaults.standardUserDefaults
    val bookId = defaults.stringForKey(IosLastOpenBookIdDefaultsKey)
    val fileTypeName = defaults.stringForKey(IosLastOpenFileTypeDefaultsKey)
    val book = books.firstOrNull { it.id == bookId }
    val action = mobileReaderSessionRestoreAction(
        persistedBookId = bookId,
        persistedFileTypeName = fileTypeName,
        candidate = book?.let { candidate ->
            MobileReaderSessionRestoreCandidate(
                bookId = candidate.id,
                fileType = candidate.type,
                isAvailable = candidate.isAvailable,
                hasReadableLocation = candidate.path
                    ?.let(NSFileManager.defaultManager::fileExistsAtPath) == true,
            )
        },
    )
    return when (action) {
        MobileReaderSessionRestoreAction.NONE -> null
        MobileReaderSessionRestoreAction.CLEAR_PERSISTED_SESSION -> {
            clearIosReaderSession()
            null
        }
        MobileReaderSessionRestoreAction.RESTORE -> book
    }
}

internal fun loadIosStartupBehavior(): MobileStartupBehavior =
    MobileStartupBehavior.fromPersisted(
        NSUserDefaults.standardUserDefaults.stringForKey(IosStartupBehaviorDefaultsKey),
    )

internal fun saveIosStartupBehavior(behavior: MobileStartupBehavior) {
    NSUserDefaults.standardUserDefaults.setObject(behavior.persistedValue, forKey = IosStartupBehaviorDefaultsKey)
}

internal fun persistIosReaderSession(book: BookItem) {
    val defaults = NSUserDefaults.standardUserDefaults
    defaults.setObject(book.id, forKey = IosLastOpenBookIdDefaultsKey)
    defaults.setObject(book.type.name, forKey = IosLastOpenFileTypeDefaultsKey)
}

internal fun clearIosReaderSession() {
    val defaults = NSUserDefaults.standardUserDefaults
    defaults.removeObjectForKey(IosLastOpenBookIdDefaultsKey)
    defaults.removeObjectForKey(IosLastOpenFileTypeDefaultsKey)
}
