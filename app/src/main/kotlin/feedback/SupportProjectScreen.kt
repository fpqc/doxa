package io.github.fpqc.doxa.feedback

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R

@Composable
fun SupportProjectScreen(onNavigateBack: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding()) {
            Image(
                painter = painterResource(R.drawable.support_mouse),
                contentDescription = stringResource(R.string.support_mouse_description),
                modifier = Modifier.fillMaxSize()
            )
            FilledTonalIconButton(
                onClick = onNavigateBack,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
            }
        }
    }
}
