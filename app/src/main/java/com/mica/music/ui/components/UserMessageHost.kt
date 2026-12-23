package com.mica.music.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mica.music.data.UserMessage

@Composable
fun UserMessageHost(
    message: UserMessage?,
    onMessageConsumed: () -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    LaunchedEffect(message?.id) {
        val msg = message ?: return@LaunchedEffect
        snackbarHostState.showMicaSnackbar(
            msg.resolve(context),
            if (msg.isError) MicaSnackbarKind.Error else MicaSnackbarKind.Info,
        )
        onMessageConsumed()
    }
    MicaSnackbarHost(hostState = snackbarHostState, modifier = modifier)
}
