package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun ReaderBookTitle(title: String, fileInfoLabel: String?, openInfo: () -> Unit, modifier: Modifier) {
    val target = if (fileInfoLabel == null) modifier else modifier
        .clickable(onClickLabel = fileInfoLabel, onClick = openInfo)
        .heightIn(min = 48.dp).wrapContentHeight()
    Text(
        if (title.length > 40) title.take(40) + "..." else title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleMedium,
        modifier = target.semantics(mergeDescendants = true) { heading(); contentDescription = title }
    )
}
