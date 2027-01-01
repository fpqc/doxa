package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test

class CollectionOptionsTest {
    @Test fun folderFilterDistinguishesStreamsLocalFilesAndExplicitFolders() {
        val local = RecentFileItem("b", "file:///b", FileType.EPUB, "Book", 1)
        val cloud = local.copy(uriString = null, isAvailable = false)
        val stream = local.copy(uriString = "opds-pse://catalog/book")
        val folder = local.copy(sourceFolderUri = "content://folder")
        val inApp = CollectionOptions(LibraryFilters(sourceFolders = setOf("IN_APP_STORAGE")))
        val picked = CollectionOptions(LibraryFilters(sourceFolders = setOf("content://folder")))
        assertTrue(inApp.matches(local))
        assertTrue(inApp.matches(cloud))
        assertFalse(inApp.matches(stream))
        assertFalse(inApp.matches(folder))
        assertTrue(picked.matches(folder))
        assertFalse(picked.matches(local))
        assertFalse(picked.matches(folder.copy(sourceFolderUri = "content://folder2")))
        assertTrue(CollectionOptions().matches(stream))
    }

    @Test fun intersectionAndResetPreserveOrderingAndView() {
        val book = RecentFileItem("a", null, FileType.EPUB, "One", 1, author = " Ana ", progressPercentage = 22f)
        val options = CollectionOptions(
            LibraryFilters(fileTypes = setOf(FileType.EPUB), readStatus = ReadStatusFilter.IN_PROGRESS),
            setOf("Ana"), SortOrder.AUTHOR_ASC, LibraryLayout.GRID,
        )
        assertTrue(options.matches(book))
        assertFalse(options.matches(book.copy(author = "Jan")))
        assertFalse(options.matches(book.copy(type = FileType.PDF)))
        assertFalse(options.matches(book.copy(progressPercentage = 100f)))
        assertEquals(CollectionOptions(sort = SortOrder.AUTHOR_ASC, layout = LibraryLayout.GRID), options.clear())
    }
}
