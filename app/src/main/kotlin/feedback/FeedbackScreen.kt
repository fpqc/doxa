/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.feedback

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R

@Composable
fun FeedbackScreen(
    onNavigateBack: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    io.github.fpqc.doxa.shared.ui.SharedAndroidUtilityLinkScreen(
        strings = io.github.fpqc.doxa.shared.ui.SharedAndroidUtilityLinkStrings(
            title = stringResource(R.string.drawer_help_feedback),
            backDescription = stringResource(R.string.action_back),
            heading = stringResource(R.string.get_in_touch),
            description = stringResource(R.string.github_issues_desc),
            firstTitle = stringResource(R.string.github_issues),
            firstDescription = stringResource(R.string.github_issues_desc),
            secondTitle = stringResource(R.string.doxa_new_issue),
            secondDescription = stringResource(R.string.doxa_new_issue_desc),
            openDescription = stringResource(R.string.action_open),
        ),
        onNavigateBack = onNavigateBack,
        onFirstClick = { uriHandler.openUri("https://github.com/fpqc/doxa/issues") },
        onSecondClick = { uriHandler.openUri("https://github.com/fpqc/doxa/issues/new") },
        heroIcon = {
            Icon(
                Icons.Outlined.Feedback,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        firstIcon = {
            Icon(
                painterResource(R.drawable.github),
                contentDescription = stringResource(R.string.github_issues),
                modifier = Modifier.size(28.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        secondIcon = {
            Icon(
                Icons.Outlined.Feedback,
                contentDescription = stringResource(R.string.doxa_new_issue),
                modifier = Modifier.size(28.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
    )
}
