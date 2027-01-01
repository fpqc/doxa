package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.Alignment
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PaginatedTableTest {
    private val base = TextStyle(fontWeight = FontWeight.Normal, textAlign = TextAlign.Justify)

    @Test
    fun ordinaryRowsKeepCellAlignmentAndOnlyBoldHeaders() {
        val cell = cell(TextAlign.Center)
        assertEquals(Alignment.CenterHorizontally, cell.horizontalAlignment(false))
        assertEquals(Alignment.End, cell(TextAlign.End).horizontalAlignment(false))
        assertEquals(Alignment.Start, cell(TextAlign.Justify).horizontalAlignment(false))
        assertSame(base, cell.renderedStyle(base, false))
        assertEquals(base.copy(fontWeight = FontWeight.Bold), cell.copy(isHeader = true).renderedStyle(base, false))
    }

    @Test
    fun stackedRowsAlignSpeakerAndDialogueAtStartRetainingHeaderWeight() {
        val speaker = cell(TextAlign.End).copy(isHeader = true)
        assertEquals(Alignment.Start, speaker.horizontalAlignment(true))
        assertEquals(base.copy(fontWeight = FontWeight.Bold, textAlign = TextAlign.Left), speaker.renderedStyle(base, true))
        assertEquals(base.copy(textAlign = TextAlign.Left), cell(TextAlign.Center).renderedStyle(base, true))
    }

    private fun cell(align: TextAlign) = TableCell(
        content = emptyList(),
        style = CssStyle(paragraphStyle = ParagraphStyle(textAlign = align))
    )
}
