package io.github.fpqc.doxa

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MainViewModelIoPolicyTest {

    @Test
    fun `saveOriginalPdf copies bytes on IO dispatcher`() {
        val viewModel = readSource("MainViewModel.kt")
        assertTrue(viewModel.contains("fun saveOriginalPdf(sourceUri: Uri, destUri: Uri) = exports.savePdf(sourceUri, destUri)"))
        val source = readSource("ReaderFileExports.kt")
        val save = source.substringAfter("private fun save(").substringBefore("fun savePdf(")
        assertTrue(save.contains("withContext(Dispatchers.IO) { write() }"))
        val pdf = source.substringAfter("fun savePdf(").substringBefore("fun saveOriginal(")
        assertTrue(pdf.contains("save("))
        assertTrue(pdf.contains("openNewCopy(context, source, destination).use"))
        assertTrue(pdf.contains("writeDocument(source, output, true, edits)"))
        val write = source.substringAfter("private suspend fun writeDocument(").substringBefore("suspend fun share(")
        assertTrue(write.contains("copyExportSource(context.contentResolver.openInputStream(source), output, pdf)"))
    }


    @Test
    fun `both direct and imported provider reads stay on IO`() {
        val imports = readSource("LibraryImports.kt")
        val describe = imports.substringAfter("suspend fun describe(").substringBefore("suspend fun prepare(")
        val prepare = imports.substringAfter("suspend fun prepare(").substringBefore("suspend fun batch(")
        assertTrue(describe.contains("withContext(Dispatchers.IO)"))
        assertTrue(describe.contains("getFileNameFromUri(uri, context)"))
        assertTrue(describe.contains("context.contentResolver.getType(uri)"))
        assertTrue(prepare.contains("withContext(Dispatchers.IO)"))
        assertTrue(prepare.contains("prepareCopy(uri, describe(uri))"))
        assertTrue(prepare.contains("FileHasher.calculateSha256"))
    }

    @Test
    fun `selection routes do not repeat URI probes on main`() {
        val viewModel = readSource("MainViewModel.kt")
        val single = viewModel.substringAfter("private suspend fun importExternalFile(")
            .substringBefore("internal suspend fun saveHighlights")
        val multiple = viewModel.substringAfter("fun onFilesSelected(").substringBefore("fun onFileSelected(")
        assertTrue(single.contains("imports.openSelection(externalUri, request,"))
        assertTrue(single.contains("imports.describe(externalUri)"))
        assertTrue(multiple.contains("imports.batch(uris)"))
        for (body in listOf(single, multiple)) {
            assertTrue("getFileNameFromUri" !in body && "contentResolver" !in body && "FileHasher" !in body)
        }
    }

    private fun readSource(name: String): String {
        return listOf(
            File("src/main/kotlin/$name"),
            File("app/src/main/kotlin/$name")
        ).first { it.isFile }.readText()
    }
}