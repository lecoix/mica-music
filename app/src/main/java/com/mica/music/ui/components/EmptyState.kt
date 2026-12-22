package com.mica.music.ui.components



import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.Arrangement

import androidx.compose.foundation.layout.Box

import androidx.compose.foundation.layout.Column

import androidx.compose.foundation.layout.fillMaxSize

import androidx.compose.foundation.layout.padding

import androidx.compose.foundation.layout.size

import androidx.compose.material.icons.Icons

import androidx.compose.material.icons.outlined.LibraryMusic

import androidx.compose.material3.CircularProgressIndicator

import androidx.compose.material3.Icon

import androidx.compose.material3.Text

import androidx.compose.runtime.Composable

import androidx.compose.ui.Alignment

import androidx.compose.ui.Modifier

import androidx.compose.ui.graphics.vector.ImageVector

import androidx.compose.ui.res.stringResource

import androidx.compose.ui.text.style.TextAlign

import androidx.compose.ui.unit.dp

import com.mica.music.R

import com.mica.music.ui.theme.HifiSize

import com.mica.music.ui.theme.HifiSpacing

import com.mica.music.ui.theme.MicaTheme



/**

 * 通用空态：图标 + 标题 + 副标题 + 可选的主/次 CTA。

 */

@Composable

fun EmptyState(

    icon: ImageVector,

    title: String,

    subtitle: String,

    primaryActionLabel: String? = null,

    onPrimaryAction: (() -> Unit)? = null,

    secondaryActionLabel: String? = null,

    onSecondaryAction: (() -> Unit)? = null,

    isLoading: Boolean = false,

    modifier: Modifier = Modifier,

) {

    Box(

        modifier = modifier

            .fillMaxSize()

            .padding(HifiSpacing.xl),

        contentAlignment = Alignment.Center,

    ) {

        Column(

            horizontalAlignment = Alignment.CenterHorizontally,

            verticalArrangement = Arrangement.spacedBy(HifiSpacing.md),

        ) {

            if (isLoading) {

                CircularProgressIndicator(

                    color = MicaTheme.colors.accent,

                    strokeWidth = 1.5.dp,

                    modifier = Modifier.size(HifiSize.iconXl),

                )

            } else {

                Icon(

                    imageVector = icon,

                    contentDescription = null,

                    tint = MicaTheme.colors.textTertiary,

                    modifier = Modifier.size(HifiSize.iconXxl),

                )

            }



            Text(

                text = title,

                style = MicaTheme.typography.titleMd,

                color = MicaTheme.colors.textPrimary,

                textAlign = TextAlign.Center,

            )

            Text(

                text = subtitle,

                style = MicaTheme.typography.bodyMd,

                color = MicaTheme.colors.textSecondary,

                textAlign = TextAlign.Center,

            )



            if (primaryActionLabel != null && onPrimaryAction != null) {

                CtaLink(label = primaryActionLabel, isPrimary = true, onClick = onPrimaryAction)

            }

            if (secondaryActionLabel != null && onSecondaryAction != null) {

                CtaLink(label = secondaryActionLabel, isPrimary = false, onClick = onSecondaryAction)

            }

        }

    }

}



@Composable

private fun CtaLink(label: String, isPrimary: Boolean, onClick: () -> Unit) {

    Text(

        text = label,

        style = if (isPrimary) MicaTheme.typography.titleSm else MicaTheme.typography.bodyMd,

        color = MicaTheme.colors.accent,

        textAlign = TextAlign.Center,

        modifier = Modifier

            .padding(top = if (isPrimary) HifiSpacing.md else HifiSpacing.xs)

            .clickable(onClick = onClick)

            .padding(horizontal = HifiSpacing.sm, vertical = HifiSpacing.xxs),

    )

}



/** 几种预设场景，避免在 HomeScreen 里写一大堆字串 */

object EmptyStatePresets {



    /** 首次进入：选文件夹（无需整机权限）或全盘扫描 */

    @Composable

    fun InitialLibrarySetup(

        onPickFolderClick: () -> Unit,

        onScanAllClick: () -> Unit,

    ) {

        EmptyState(

            icon = Icons.Outlined.LibraryMusic,

            title = stringResource(R.string.empty_no_music_title),

            subtitle = stringResource(R.string.empty_no_music_subtitle),

            primaryActionLabel = stringResource(R.string.empty_select_music_folder),

            onPrimaryAction = onPickFolderClick,

            secondaryActionLabel = stringResource(R.string.empty_scan_system_library),

            onSecondaryAction = onScanAllClick,

        )

    }



    @Composable

    fun PermissionDeniedOpenSettings(onOpenSettings: () -> Unit) {

        EmptyState(

            icon = Icons.Outlined.LibraryMusic,

            title = stringResource(R.string.empty_permission_title),

            subtitle = stringResource(R.string.empty_permission_subtitle),

            primaryActionLabel = stringResource(R.string.empty_open_settings),

            onPrimaryAction = onOpenSettings,

        )

    }



    @Composable

    fun ReadyToScan(

        folderLabel: String?,

        onScanClick: () -> Unit,

    ) {

        val subtitle = if (!folderLabel.isNullOrBlank()) {

            stringResource(R.string.empty_scan_folder_subtitle, folderLabel)

        } else {

            stringResource(R.string.empty_scan_device_subtitle)

        }

        EmptyState(

            icon = Icons.Outlined.LibraryMusic,

            title = stringResource(R.string.empty_no_local_music_title),

            subtitle = subtitle,

            primaryActionLabel = stringResource(R.string.empty_start_scan),

            onPrimaryAction = onScanClick,

        )

    }



    @Composable

    fun Scanning(progressLabel: String? = null) {

        EmptyState(

            icon = Icons.Outlined.LibraryMusic,

            title = stringResource(R.string.empty_scanning_title),

            subtitle = progressLabel ?: stringResource(R.string.empty_scanning_default_subtitle),

            isLoading = true,

        )

    }



    @Composable

    fun NoMusicFound(

        folderLabel: String?,

        onRescanClick: () -> Unit,

        onPickFolderClick: (() -> Unit)? = null,

    ) {

        val subtitle = if (!folderLabel.isNullOrBlank()) {

            stringResource(R.string.empty_not_found_folder_subtitle, folderLabel)

        } else {

            stringResource(R.string.empty_not_found_device_subtitle)

        }

        EmptyState(

            icon = Icons.Outlined.LibraryMusic,

            title = stringResource(R.string.empty_not_found_title),

            subtitle = subtitle,

            primaryActionLabel = stringResource(R.string.empty_rescan),

            onPrimaryAction = onRescanClick,

            secondaryActionLabel = onPickFolderClick?.let {
                if (folderLabel.isNullOrBlank()) {
                    stringResource(R.string.empty_select_music_folder)
                } else {
                    stringResource(R.string.empty_change_music_folder)
                }
            },

            onSecondaryAction = onPickFolderClick,

        )

    }

}
