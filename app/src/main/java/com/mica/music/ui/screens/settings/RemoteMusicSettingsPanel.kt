package com.mica.music.ui.screens.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mica.music.MicaApp
import com.mica.music.R
import com.mica.music.data.preferences.RemoteAutoSyncPreferences
import com.mica.music.data.remote.RemoteAutoSyncScheduler
import com.mica.music.data.remote.RemoteSourceInstance
import com.mica.music.data.remote.RemoteSourceManager
import com.mica.music.data.remote.RemoteSourceStatus
import com.mica.music.data.remote.RemoteSourceType
import com.mica.music.data.remote.remoteFailureDetail
import com.mica.music.data.remote.remoteTrackCount
import com.mica.music.ui.components.SettingsActionRow
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.components.SettingsTipRow
import com.mica.music.ui.components.SettingsToggleRow
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.util.DiagnosticLog
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun RemoteMusicSettingsPanel(onBrowseSmb: (String) -> Unit = {}) {
    val context = LocalContext.current
    val manager = remember(context) { (context.applicationContext as MicaApp).remoteSourceManager }
    val scope = rememberCoroutineScope()
    var statuses by remember { mutableStateOf<List<RemoteSourceStatus>>(emptyList()) }
    var refreshRevision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var busySourceId by remember { mutableStateOf<String?>(null) }
    var transientMessage by remember { mutableStateOf<String?>(null) }
    var addSourceType by remember { mutableStateOf<RemoteSourceType?>(null) }
    var editSource by remember { mutableStateOf<RemoteSourceInstance?>(null) }
    var credentialSource by remember { mutableStateOf<RemoteSourceInstance?>(null) }
    var deleteSource by remember { mutableStateOf<RemoteSourceInstance?>(null) }
    var automaticSyncEnabled by remember { mutableStateOf(RemoteAutoSyncPreferences.enabled(context)) }
    val syncStatuses by manager.syncStatuses.collectAsState()
    val syncRefreshKey = remember(syncStatuses) {
        syncStatuses.entries.sortedBy { it.key }.map { (id, s) ->
            Triple(id, s.active, if (s.entriesPublished) s.discoveredTracks else -1)
        }
    }

    LaunchedEffect(refreshRevision, syncRefreshKey) {
        loading = statuses.isEmpty()
        try {
            statuses = runCatchingNonCancellation { manager.statuses() }
                .onFailure { transientMessage = it.remoteSettingsMessage(context, R.string.settings_remote_load_failed) }
                .getOrDefault(statuses)
        } finally {
            loading = false
        }
    }

    fun runSourceAction(
        sourceId: String,
        successMessage: String,
        action: suspend () -> Unit,
    ) {
        if (busySourceId != null) return
        busySourceId = sourceId
        scope.launch {
            try {
                runCatchingNonCancellation { action() }
                    .onSuccess {
                        transientMessage = successMessage
                        refreshRevision++
                    }
                    .onFailure { failure ->
                        DiagnosticLog.event(
                            "RemoteMusic",
                            "source-action failed sourceId=$sourceId type=${failure.javaClass.name} message=${failure.message.orEmpty()}",
                        )
                        transientMessage = failure.remoteSettingsMessage(context, R.string.settings_remote_action_failed)
                    }
            } finally {
                busySourceId = null
            }
        }
    }

    SettingsSectionTitle(stringResource(R.string.settings_detail_remote))
    SettingsTipRow(stringResource(R.string.settings_remote_tip))
    SettingsToggleRow(
        title = stringResource(R.string.settings_remote_auto_sync),
        subtitle = stringResource(
            if (automaticSyncEnabled) {
                R.string.settings_remote_auto_sync_on_desc
            } else {
                R.string.settings_remote_auto_sync_off_desc
            },
        ),
        checked = automaticSyncEnabled,
        onCheckedChange = { enabled ->
            automaticSyncEnabled = enabled
            RemoteAutoSyncScheduler.setEnabled(context, enabled)
        },
    )

    SettingsActionRow(
        title = stringResource(R.string.settings_remote_add_navidrome),
        subtitle = stringResource(R.string.settings_remote_add_navidrome_desc),
        onClick = { addSourceType = RemoteSourceType.NAVIDROME },
        enabled = busySourceId == null,
    )
    SettingsActionRow(
        title = stringResource(R.string.settings_remote_add_emby),
        subtitle = stringResource(R.string.settings_remote_add_emby_desc),
        onClick = { addSourceType = RemoteSourceType.EMBY },
        enabled = busySourceId == null,
    )
    SettingsActionRow(
        title = stringResource(R.string.settings_remote_add_webdav),
        subtitle = stringResource(R.string.settings_remote_add_webdav_desc),
        onClick = { addSourceType = RemoteSourceType.WEBDAV },
        enabled = busySourceId == null,
    )
    SettingsActionRow(
        title = stringResource(R.string.settings_remote_add_smb),
        subtitle = stringResource(R.string.settings_remote_add_smb_desc),
        onClick = { addSourceType = RemoteSourceType.SMB },
        enabled = busySourceId == null,
    )

    if (loading && statuses.isEmpty()) {
        SettingsTipRow(stringResource(R.string.settings_remote_loading))
    } else if (statuses.isEmpty()) {
        SettingsTipRow(stringResource(R.string.settings_remote_empty))
    } else {
        statuses.forEach { status ->
            val source = status.instance
            val syncStatus = syncStatuses[source.id]
            val syncing = syncStatus?.active == true
            val actionBusy = busySourceId == source.id
            val busy = actionBusy || syncing
            SettingsSectionTitle(source.displayName)
            SettingsActionRow(
                title = source.displayName,
                subtitle = buildSourceSubtitle(context, status),
                onClick = { editSource = source },
                enabled = !busy,
            )
            SettingsToggleRow(
                title = stringResource(R.string.settings_remote_enable),
                subtitle = if (source.enabled) null else stringResource(R.string.settings_remote_disabled_desc),
                checked = source.enabled,
                onCheckedChange = { enabled ->
                    runSourceAction(
                        sourceId = source.id,
                        successMessage = context.getString(
                            if (enabled) R.string.settings_remote_enabled_msg else R.string.settings_remote_disabled_msg,
                            source.displayName,
                        ),
                    ) {
                        manager.setEnabled(source.id, enabled)
                    }
                },
            )
            SettingsActionRow(
                title = stringResource(R.string.settings_remote_test_connection),
                subtitle = if (actionBusy) {
                    stringResource(R.string.settings_remote_running)
                } else {
                    stringResource(connectionTestSubtitleRes(source.type))
                },
                onClick = {
                    runSourceAction(source.id, context.getString(R.string.settings_remote_connection_ok, source.displayName)) {
                        manager.testConnection(source.id)
                    }
                },
                enabled = source.enabled && !busy,
            )
            if (source.type == RemoteSourceType.SMB) SettingsActionRow(
                title = stringResource(R.string.settings_remote_browse_folders),
                subtitle = stringResource(R.string.settings_remote_browse_folders_desc),
                onClick = { onBrowseSmb(source.id) },
                enabled = source.enabled && !busy,
            )
            if (source.type != RemoteSourceType.SMB) SettingsActionRow(
                title = stringResource(R.string.settings_remote_sync_library),
                subtitle = when {
                    syncing -> syncStatus?.phase?.takeIf(String::isNotBlank) ?: stringResource(R.string.settings_remote_syncing)
                    actionBusy -> stringResource(R.string.settings_remote_syncing)
                    syncStatus?.lastMessage != null -> syncStatus.lastMessage
                    else -> null
                },
                onClick = {
                    scope.launch {
                        runCatchingNonCancellation { manager.startManualSync(source.id) }
                            .onFailure { failure ->
                                transientMessage = failure.remoteSettingsMessage(context, R.string.settings_remote_sync_failed)
                            }
                    }
                },
                enabled = source.enabled && !busy,
            )
            if (source.type != RemoteSourceType.SMB && syncing) SettingsActionRow(
                title = stringResource(R.string.settings_remote_stop_sync),
                subtitle = stringResource(R.string.settings_remote_stop_sync_desc),
                onClick = {
                    scope.launch { manager.cancelSync(source.id) }
                },
                enabled = !actionBusy,
            )
            SettingsActionRow(
                title = stringResource(R.string.settings_remote_update_credentials),
                subtitle = stringResource(
                    if (source.type == RemoteSourceType.EMBY) {
                        R.string.settings_remote_api_key_hidden
                    } else {
                        R.string.settings_remote_password_hidden
                    },
                ),
                onClick = { credentialSource = source },
                enabled = !busy,
            )
            SettingsActionRow(
                title = stringResource(R.string.settings_remote_delete_source),
                subtitle = stringResource(R.string.settings_remote_delete_source_desc),
                onClick = { deleteSource = source },
                enabled = !actionBusy,
            )
        }
    }

    transientMessage?.let { message ->
        SettingsTipRow(message)
    }

    addSourceType?.let { sourceType ->
        RemoteSourceDialog(
            sourceType = sourceType,
            title = stringResource(
                when (sourceType) {
                    RemoteSourceType.NAVIDROME -> R.string.settings_remote_dialog_add_navidrome
                    RemoteSourceType.WEBDAV -> R.string.settings_remote_add_webdav
                    RemoteSourceType.SMB -> R.string.settings_remote_add_smb
                    RemoteSourceType.EMBY -> R.string.settings_remote_add_emby
                },
            ),
            initialName = when (sourceType) {
                RemoteSourceType.NAVIDROME -> "Navidrome"
                RemoteSourceType.WEBDAV -> "WebDAV"
                RemoteSourceType.SMB -> "SMB"
                RemoteSourceType.EMBY -> "Emby"
            },
            initialEndpoint = "",
            includeCredentials = true,
            confirmLabel = stringResource(R.string.settings_action_add),
            onDismiss = { addSourceType = null },
            onConfirm = { name, endpoint, username, password ->
                if (busySourceId != null) return@RemoteSourceDialog
                busySourceId = NEW_SOURCE_BUSY_ID
                scope.launch {
                    try {
                        runCatchingNonCancellation {
                            when (sourceType) {
                                RemoteSourceType.NAVIDROME -> manager.createNavidrome(name, endpoint, username, password)
                                RemoteSourceType.WEBDAV -> manager.createWebDav(name, endpoint, username, password)
                                RemoteSourceType.SMB -> manager.createSmb(name, endpoint, username, password)
                                RemoteSourceType.EMBY -> manager.createEmby(name, endpoint, password)
                            }
                        }.onSuccess {
                            addSourceType = null
                            transientMessage = context.getString(
                                if (it.type == RemoteSourceType.SMB) {
                                    R.string.settings_remote_added_smb_msg
                                } else {
                                    R.string.settings_remote_added_msg
                                },
                                it.displayName,
                            )
                            refreshRevision++
                            if (it.type == RemoteSourceType.SMB) onBrowseSmb(it.id)
                        }.onFailure {
                            transientMessage = it.remoteSettingsMessage(context, R.string.settings_remote_add_failed)
                        }
                    } finally {
                        busySourceId = null
                    }
                }
            },
        )
    }

    editSource?.let { source ->
        RemoteSourceDialog(
            sourceType = source.type,
            title = stringResource(R.string.settings_remote_dialog_edit),
            initialName = source.displayName,
            initialEndpoint = source.endpoint,
            includeCredentials = false,
            confirmLabel = stringResource(R.string.action_save),
            onDismiss = { editSource = null },
            onConfirm = { name, endpoint, _, _ ->
                runSourceAction(source.id, context.getString(R.string.settings_remote_saved_msg, source.displayName)) {
                    manager.updateSourceConfig(
                        sourceInstanceId = source.id,
                        displayName = name,
                        endpoint = endpoint,
                        enabled = source.enabled,
                    )
                    editSource = null
                }
            },
        )
    }

    deleteSource?.let { source ->
        AlertDialog(
            onDismissRequest = { deleteSource = null },
            shape = RectangleShape,
            title = {
                Text(
                    stringResource(R.string.settings_remote_dialog_delete_title),
                    style = MicaTheme.typography.titleMd,
                    color = MicaTheme.colors.textPrimary,
                )
            },
            text = {
                Text(
                    stringResource(R.string.settings_remote_dialog_delete_body, source.displayName),
                    style = MicaTheme.typography.bodyMd,
                    color = MicaTheme.colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        runSourceAction(source.id, context.getString(R.string.settings_remote_deleted_msg, source.displayName)) {
                            manager.deleteSource(source.id)
                            deleteSource = null
                        }
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteSource = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    credentialSource?.let { source ->
        RemoteCredentialDialog(
            sourceName = source.displayName,
            smb = source.type == RemoteSourceType.SMB,
            emby = source.type == RemoteSourceType.EMBY,
            onDismiss = { credentialSource = null },
            onConfirm = { username, password ->
                runSourceAction(
                    source.id,
                    context.getString(R.string.settings_remote_credentials_updated, source.displayName),
                ) {
                    when (source.type) {
                        RemoteSourceType.NAVIDROME -> manager.rotateNavidromeCredentials(source.id, username, password)
                        RemoteSourceType.WEBDAV -> manager.rotateWebDavCredentials(source.id, username, password)
                        RemoteSourceType.SMB -> manager.rotateSmbCredentials(source.id, username, password)
                        RemoteSourceType.EMBY -> manager.rotateEmbyApiKey(source.id, password)
                    }
                    credentialSource = null
                }
            },
        )
    }
}

@Composable
private fun RemoteSourceDialog(
    sourceType: RemoteSourceType,
    title: String,
    initialName: String,
    initialEndpoint: String,
    includeCredentials: Boolean,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, endpoint: String, username: String, password: String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var endpoint by remember(initialEndpoint) { mutableStateOf(initialEndpoint) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var anonymous by remember { mutableStateOf(sourceType == RemoteSourceType.SMB) }
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.7f).coerceIn(300.dp, 600.dp)
    val canSubmit = name.isNotBlank() && endpoint.isNotBlank() &&
        (!includeCredentials || (sourceType == RemoteSourceType.SMB && anonymous) ||
            (sourceType == RemoteSourceType.EMBY && password.isNotBlank()) ||
            (username.isNotBlank() && (sourceType == RemoteSourceType.SMB || password.isNotBlank())))

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        title = { Text(title, style = MicaTheme.typography.titleMd, color = MicaTheme.colors.textPrimary) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(HifiSpacing.md),
                modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.settings_remote_field_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    enabled = includeCredentials || sourceType != RemoteSourceType.SMB,
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text(stringResource(R.string.settings_remote_field_server)) },
                    placeholder = {
                        Text(
                            stringResource(
                                when (sourceType) {
                                    RemoteSourceType.SMB -> R.string.settings_remote_placeholder_smb
                                    RemoteSourceType.WEBDAV -> R.string.settings_remote_placeholder_webdav
                                    else -> R.string.settings_remote_placeholder_http
                                },
                            ),
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (includeCredentials && sourceType == RemoteSourceType.SMB) {
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_remote_anonymous),
                        checked = anonymous,
                        onCheckedChange = { anonymous = it },
                    )
                }
                if (includeCredentials && !anonymous) {
                    if (sourceType != RemoteSourceType.EMBY) OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text(stringResource(R.string.settings_remote_field_username)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = {
                            Text(
                                if (sourceType == RemoteSourceType.EMBY) {
                                    "API Key"
                                } else {
                                    stringResource(R.string.settings_remote_field_password)
                                },
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = stringResource(
                        if (sourceType == RemoteSourceType.SMB) {
                            R.string.settings_remote_hint_smb
                        } else {
                            R.string.settings_remote_hint_http
                        },
                    ),
                    style = MicaTheme.typography.caption,
                    color = MicaTheme.colors.textTertiary,
                )
                if (sourceType != RemoteSourceType.SMB && endpoint.trim().startsWith("http://", ignoreCase = true)) {
                    Text(
                        text = stringResource(R.string.settings_remote_http_warning),
                        style = MicaTheme.typography.caption,
                        color = MicaTheme.colors.textTertiary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSubmit,
                onClick = { onConfirm(name, endpoint, if (anonymous) "" else username, if (anonymous) "" else password) },
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun RemoteCredentialDialog(
    sourceName: String,
    smb: Boolean = false,
    emby: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (username: String, password: String) -> Unit,
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var anonymous by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RectangleShape,
        title = {
            Text(
                stringResource(R.string.settings_remote_update_credentials),
                style = MicaTheme.typography.titleMd,
                color = MicaTheme.colors.textPrimary,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HifiSpacing.md)) {
                if (smb) SettingsToggleRow(
                    title = stringResource(R.string.settings_remote_anonymous),
                    checked = anonymous,
                    onCheckedChange = { anonymous = it },
                )
                Text(
                    text = sourceName,
                    style = MicaTheme.typography.caption,
                    color = MicaTheme.colors.textTertiary,
                )
                if (!emby) OutlinedTextField(
                    enabled = !anonymous,
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.settings_remote_field_username)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    enabled = !anonymous,
                    value = password,
                    onValueChange = { password = it },
                    label = {
                        Text(
                            stringResource(
                                if (emby) {
                                    R.string.settings_remote_field_new_api_key
                                } else {
                                    R.string.settings_remote_field_new_password
                                },
                            ),
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = (smb && anonymous) || (emby && password.isNotBlank()) ||
                    (username.isNotBlank() && (smb || password.isNotBlank())),
                onClick = { onConfirm(if (anonymous) "" else username, if (anonymous) "" else password) },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@StringRes
private fun connectionTestSubtitleRes(type: RemoteSourceType): Int = when (type) {
    RemoteSourceType.NAVIDROME -> R.string.settings_remote_test_navidrome
    RemoteSourceType.WEBDAV -> R.string.settings_remote_test_webdav
    RemoteSourceType.SMB -> R.string.settings_remote_test_smb
    RemoteSourceType.EMBY -> R.string.settings_remote_test_emby
}

private fun buildSourceSubtitle(context: Context, status: RemoteSourceStatus): String {
    val source = status.instance
    val typeLabel = when (source.type) {
        RemoteSourceType.NAVIDROME -> "Navidrome / OpenSubsonic"
        RemoteSourceType.WEBDAV -> "WebDAV"
        RemoteSourceType.SMB -> "SMB"
        RemoteSourceType.EMBY -> "Emby"
    }
    val syncLabel = if (status.authorizationRequired) {
        context.getString(R.string.settings_remote_reauth_required)
    } else if (status.lastSyncAtMs > 0L) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(status.lastSyncAtMs))
    } else {
        context.getString(R.string.settings_remote_never_synced)
    }
    return context.getString(
        R.string.settings_remote_source_subtitle,
        typeLabel,
        context.remoteTrackCount(status.trackCount),
        syncLabel,
        source.endpoint,
    )
}

internal inline fun <T> runCatchingNonCancellation(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

private fun Throwable.remoteSettingsMessage(context: Context, @StringRes prefixRes: Int): String {
    val detail = remoteFailureDetail(context)
    return context.getString(R.string.settings_remote_error_format, context.getString(prefixRes), detail)
}

private const val NEW_SOURCE_BUSY_ID = "__new_remote_source__"
