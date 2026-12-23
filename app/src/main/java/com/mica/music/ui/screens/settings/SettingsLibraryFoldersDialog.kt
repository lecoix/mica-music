package com.mica.music.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.mica.music.R
import com.mica.music.data.LibraryFolderAddOutcome
import com.mica.music.data.LibraryFolderEntry
import com.mica.music.data.LibraryFolderSet
import com.mica.music.data.LibraryFolderStore
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme

@Composable
internal fun LibraryFoldersDialog(
    folders: List<LibraryFolderEntry>,
    isScanning: Boolean,
    onConfirm: (List<LibraryFolderEntry>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val initialUris = remember(folders) { folders.mapTo(linkedSetOf()) { it.treeUri } }
    var pendingFolders by remember(folders) {
        mutableStateOf(LibraryFolderSet.normalize(folders))
    }
    var newlyGrantedUris by remember(folders) { mutableStateOf(emptySet<String>()) }
    var statusMessage by remember(folders) { mutableStateOf<String?>(null) }

    val addFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        LibraryFolderStore.persistTreeAccess(context, uri)
        val label = LibraryFolderStore.displayName(context, uri)
        val uriString = uri.toString()
        val result = LibraryFolderSet.add(
            existing = pendingFolders,
            candidate = LibraryFolderEntry(treeUri = uriString, label = label),
        )
        pendingFolders = result.folders
        if (uriString !in initialUris && result.folders.any { it.treeUri == uriString }) {
            newlyGrantedUris = newlyGrantedUris + uriString
        }
        statusMessage = when (result.outcome) {
            LibraryFolderAddOutcome.ADDED -> context.getString(R.string.settings_folders_added, label)
            LibraryFolderAddOutcome.ALREADY_PRESENT -> context.getString(R.string.settings_folders_already_present, label)
            LibraryFolderAddOutcome.COVERED_BY_EXISTING -> {
                if (uriString !in initialUris) {
                    LibraryFolderStore.releaseTreeAccess(context, uri)
                }
                val parent = result.coveringParentLabel ?: context.getString(R.string.settings_folders_existing_fallback)
                context.getString(R.string.settings_folders_covered, label, parent)
            }
            LibraryFolderAddOutcome.REPLACED_SUBFOLDERS ->
                context.getString(R.string.settings_folders_replaced_subfolders, label)
        }
    }

    fun releaseUnconfirmedGrants() {
        newlyGrantedUris
            .filterNot { it in initialUris }
            .forEach { uri -> LibraryFolderStore.releaseTreeAccess(context, uri.toUri()) }
    }

    val listMaxHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.55f)
        .coerceIn(180.dp, 360.dp)
    val hasChanged = pendingFolders != LibraryFolderSet.normalize(folders)

    AlertDialog(
        onDismissRequest = {
            releaseUnconfirmedGrants()
            onDismiss()
        },
        shape = RectangleShape,
        title = {
            Text(
                text = stringResource(R.string.settings_library_folders),
                style = MicaTheme.typography.titleMd,
                color = MicaTheme.colors.textPrimary,
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(HifiSpacing.md),
                modifier = Modifier
                    .heightIn(max = listMaxHeight)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = stringResource(R.string.settings_folders_dialog_desc),
                    style = MicaTheme.typography.bodySm,
                    color = MicaTheme.colors.textSecondary,
                )

                Text(
                    text = stringResource(R.string.settings_folders_authorized_count, pendingFolders.size),
                    style = MicaTheme.typography.titleSm,
                    color = MicaTheme.colors.textPrimary,
                )
                if (pendingFolders.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_folders_none_desc),
                        style = MicaTheme.typography.bodySm,
                        color = MicaTheme.colors.textSecondary,
                    )
                } else {
                    pendingFolders.forEach { folder ->
                        DirectoryActionRow(
                            path = folder.label,
                            action = stringResource(R.string.settings_action_remove),
                            destructive = true,
                            enabled = !isScanning,
                            onClick = {
                                pendingFolders = LibraryFolderSet.remove(pendingFolders, folder.treeUri)
                                statusMessage = null
                            },
                        )
                    }
                }

                statusMessage?.let { message ->
                    Text(
                        text = message,
                        style = MicaTheme.typography.bodySm,
                        color = MicaTheme.colors.accent,
                    )
                }

                TextButton(
                    enabled = !isScanning,
                    onClick = { addFolderLauncher.launch(null) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_folders_add_button))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isScanning && (hasChanged || pendingFolders.isNotEmpty()),
                onClick = {
                    val keptUris = pendingFolders.mapTo(linkedSetOf()) { it.treeUri }
                    newlyGrantedUris
                        .filterNot { it in keptUris || it in initialUris }
                        .forEach { uri -> LibraryFolderStore.releaseTreeAccess(context, uri.toUri()) }
                    onConfirm(pendingFolders)
                },
            ) {
                Text(
                    stringResource(
                        when {
                            pendingFolders.isEmpty() -> R.string.settings_folders_clear_button
                            hasChanged -> R.string.settings_folders_save_rescan_button
                            else -> R.string.settings_folders_rescan_button
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    releaseUnconfirmedGrants()
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
