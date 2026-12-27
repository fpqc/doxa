package io.github.fpqc.doxa.data

import androidx.room.Room
import io.github.fpqc.doxa.pdf.data.PdfAnnotationDeletionStore
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class FolderAnnotationReplayTest {
    @Test fun independentDeletesSurviveAStalePeerAndRepeatedImport() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val id = "replay"
        val file = PdfAnnotationRepository(context).getAnnotationFilePath(id)
        fun stroke(key: String) = """{"id":"$key","pageIndex":0,"inkType":"PEN","points":[{"x":1,"y":2}]}"""
        fun ids() = JSONArray(file.readText()).let { array ->
            List(array.length()) { array.getJSONObject(it).getString("id") }
        }
        try {
            val repository = RecentFilesRepository(context, db)
            file.parentFile?.mkdirs()
            file.writeText("""[${stroke("local")},${stroke("b")}]""")
            PdfAnnotationDeletionStore.record(context, id, listOf("a"), 71L)
            val remote = """{"ink":[${stroke("a")},${stroke("peer")}],
                "pdfAnnotationDeletions":[{"id":"b","deletedAt":82},{"id":"a","deletedAt":10}]}"""
            repository.importAnnotationBundle(id, remote, 100L)
            assertEquals(listOf("local", "peer"), ids())
            val stale = """{"ink":[${stroke("a")},${stroke("b")}]}"""
            repeat(2) { repository.importAnnotationBundle(id, stale, 200L) }
            assertEquals(listOf("local", "peer"), ids())
            assertEquals(mapOf("a" to 71L, "b" to 82L), PdfAnnotationDeletionStore.read(context, id))
        } finally {
            db.close()
        }
    }

    @Test fun thePreferredVersionWinsWithoutDroppingUnrelatedItems() {
        val local = JSONArray("""[{"id":"one","note":"local"},{"id":"two"}]""")
        val remote = JSONArray("""[{"id":"one","note":"remote"},{"id":"three"}]""")
        for (preferRemote in listOf(true, false)) {
            val merged = mergeFolderAnnotationItems(local, remote, setOf("two"), preferRemote)
            assertEquals(2, merged.length())
            assertEquals(if (preferRemote) "remote" else "local", merged.getJSONObject(0).getString("note"))
            assertEquals("three", merged.getJSONObject(1).getString("id"))
        }
    }
}
