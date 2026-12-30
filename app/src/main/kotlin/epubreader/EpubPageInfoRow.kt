package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R

@Composable
internal fun footerChapterTitle(title: String?, index: Int): String {
    val label = title?.trim().orEmpty()
    if (label.isEmpty()) return stringResource(R.string.chapter_number, index + 1)
    val number = label.toIntOrNull() ?: return label
    return stringResource(R.string.chapter_number, number)
}

@Composable
internal fun EpubPageInfoRow(
    pageText: String,
    progressText: String?,
    color: Color,
    showingBookPages: Boolean,
    onToggle: (() -> Unit)?,
) {
    val toggle = if (onToggle == null) Modifier else Modifier.clickable(
        role = Role.Button,
        onClickLabel = stringResource(if (showingBookPages) R.string.show_chapter_pages else R.string.show_book_pages),
        onClick = onToggle,
    )
    Row(
        // A single line sits 15 dp from the page edge. The outer strip keeps
        // its full hit area and can still accommodate a wrapped translation.
        if (onToggle == null) Modifier.fillMaxWidth().heightIn(min = 30.dp) else Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            pageText,
            modifier = Modifier.weight(1f, fill = false).then(toggle),
            color = color,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (progressText != null) {
            Text(progressText, Modifier.padding(start = 8.dp), color = color, style = MaterialTheme.typography.bodySmall)
        }
    }
}
