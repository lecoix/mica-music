package com.mica.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mica.music.BuildConfig
import com.mica.music.R
import com.mica.music.data.Song
import com.mica.music.data.local.StorageDiagnostics
import com.mica.music.data.scanner.AlbumArtCache
import com.mica.music.diagnostics.PlaybackCapabilityReport
import com.mica.music.diagnostics.PlaybackCapabilityReportProvider
import com.mica.music.ui.components.SettingsSectionTitle
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.ui.theme.micaAppBackground
import com.mica.music.util.DiagnosticLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AboutScreen(
    songs: List<Song>,
    playbackCapabilityReportProvider: PlaybackCapabilityReportProvider,
    onBack: () -> Unit,
    onOpenVersionUpdate: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    bottomContentClearance: Dp = 0.dp,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .micaAppBackground()
            .padding(contentPadding),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(HifiSize.topBarHeight)
                .padding(horizontal = HifiSpacing.sm),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(HifiSize.touchTarget)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = MicaTheme.colors.textPrimary,
                )
            }
            Text(
                text = stringResource(R.string.drawer_item_about),
                style = MicaTheme.typography.display,
                color = MicaTheme.colors.textPrimary,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            val context = LocalContext.current
            val coroutineScope = rememberCoroutineScope()
            var artworkRecoveryReport by remember { mutableStateOf<String?>(null) }
            var checkingArtworkRecovery by remember { mutableStateOf(false) }
            val versionName = remember(context) {
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull() ?: BuildConfig.VERSION_NAME
            }

            AboutHero()

            SettingsSectionTitle(stringResource(R.string.about_section_version))
            AboutInfoRow(
                title = "Mica Music",
                subtitle = versionName,
                onClick = onOpenVersionUpdate,
            )
            AboutInfoRow(title = stringResource(R.string.about_label_platform), subtitle = "Android · arm64-v8a")
            AboutInfoRow(title = stringResource(R.string.about_label_playback_pipeline), subtitle = "Media3 ExoPlayer · libffmpegJNI · AudioTrack")

            Spacer(Modifier.height(HifiSpacing.lg))

            SettingsSectionTitle(stringResource(R.string.about_section_licenses))
            AboutParagraph(
                stringResource(R.string.about_licenses_intro),
            )
            LicenseRow("Mica Music", "Apache License 2.0")
            LicenseRow("AndroidX Core / Activity / Lifecycle / Navigation / Room / WorkManager / Media / DocumentFile / Palette / Annotation", "Apache License 2.0")
            LicenseRow("Jetpack Compose / Material 3 / Material Icons", "Apache License 2.0")
            LicenseRow(stringResource(R.string.about_license_media3_name), "Apache License 2.0")
            LicenseRow(stringResource(R.string.about_license_media3_ffmpeg_name), "Apache License 2.0")
            LicenseRow(stringResource(R.string.about_license_ffmpeg_name), stringResource(R.string.about_license_ffmpeg_license))
            LicenseRow("Kotlin / Kotlinx Coroutines", "Apache License 2.0")
            LicenseRow("OkHttp", "Apache License 2.0")
            LicenseRow("sardine-android (WebDAV)", "Apache License 2.0")
            LicenseRow("okhttp-digest (WebDAV Digest)", "Apache License 2.0")
            LicenseRow(stringResource(R.string.about_license_smbj_name), "Apache License 2.0")
            LicenseRow(stringResource(R.string.about_license_bc_name), stringResource(R.string.about_license_bc_license))
            LicenseRow("Coil", "Apache License 2.0")
            LicenseRow("Guava", "Apache License 2.0")
            LicenseRow("Calvin Reorderable", "Apache License 2.0")
            LicenseRow("BlurView (Dimezis)", "Apache License 2.0")
            LicenseRow(stringResource(R.string.about_license_mica_taglib_name), "Apache License 2.0")
            LicenseRow("TagLib C++", stringResource(R.string.about_license_taglib_license))
            LicenseRow("utfcpp (TagLib submodule)", "Boost Software License 1.0")
            LicenseRow(stringResource(R.string.about_license_sylvakru_name), "Apache License 2.0")
            LicenseRow(stringResource(R.string.about_license_libusb_name), stringResource(R.string.about_license_libusb_license))
            LicenseRow("jAudiotagger", "LGPL 2.1")
            LicenseRow(stringResource(R.string.about_license_ebur128_name), "MIT License")
            LicenseRow(stringResource(R.string.about_license_freeverb_name), "Public Domain")
            LicenseRow(stringResource(R.string.about_license_woodworth_name), stringResource(R.string.about_license_woodworth_license))
            AboutParagraph(
                stringResource(R.string.about_licenses_footer),
            )

            Spacer(Modifier.height(HifiSpacing.lg))

            var playbackReport by remember {
                mutableStateOf<PlaybackCapabilityReport?>(null)
            }
            LaunchedEffect(context) {
                playbackReport = withContext(Dispatchers.Default) {
                    playbackCapabilityReportProvider.report()
                }
            }

            SettingsSectionTitle(stringResource(R.string.about_section_playback_capabilities))
            val report = playbackReport
            if (report == null) {
                AboutInfoRow(
                    title = stringResource(R.string.about_probing_title),
                    subtitle = stringResource(R.string.about_probing_subtitle),
                )
            } else {
                report.lines.forEach { line ->
                    AboutCapabilityRow(title = line.title, detail = line.detail)
                }
            }

            Spacer(Modifier.height(HifiSpacing.lg))

            SettingsSectionTitle(stringResource(R.string.about_section_diagnostics))
            AboutLinkRow(
                title = stringResource(
                    if (checkingArtworkRecovery) R.string.about_artwork_recovery_checking else R.string.about_artwork_recovery_title,
                ),
                url = stringResource(R.string.about_artwork_recovery_desc),
                onClick = {
                    if (!checkingArtworkRecovery) {
                        checkingArtworkRecovery = true
                        coroutineScope.launch {
                            artworkRecoveryReport = StorageDiagnostics
                                .verifyAlbumArtOnDemandRecovery(context, songs)
                            checkingArtworkRecovery = false
                        }
                    }
                },
            )
            artworkRecoveryReport?.let { report -> AboutParagraph(report) }

            AboutLinkRow(
                title = stringResource(R.string.about_export_diagnostics_title),
                url = stringResource(R.string.about_export_diagnostics_desc),
                onClick = {
                    coroutineScope.launch {
                        val health = AlbumArtCache.health(context, songs)
                        val storage = StorageDiagnostics.collect(context)
                        val storageReport = storage.toReportText()
                        DiagnosticLog.event("StorageDiagnostics", storageReport.replace("\n", " | "))
                        DiagnosticLog.shareReport(
                            context = context,
                            extraReportSection = buildString {
                                appendLine("Album art cache health:")
                                appendLine(health.toLogMessage())
                                appendLine()
                                appendLine(storageReport)
                            },
                        )
                    }
                },
            )

            Spacer(Modifier.height(HifiSpacing.lg))

            SettingsSectionTitle(stringResource(R.string.about_section_project))
            val uriHandler = LocalUriHandler.current
            AboutLinkRow(
                title = stringResource(R.string.about_github_repo),
                url = "https://github.com/lecoix/mica-music",
                onClick = { uriHandler.openUri("https://github.com/lecoix/mica-music") },
            )
            AboutParagraph(
                stringResource(R.string.about_ai_disclaimer),
            )

            Spacer(Modifier.height(HifiSpacing.xxl + bottomContentClearance))
        }
    }
}

@Composable
private fun AboutHero() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.md),
    ) {
        Text(
            text = "Mica",
            style = MicaTheme.typography.titleLg,
            color = MicaTheme.colors.textPrimary,
        )
        Text(
            text = stringResource(R.string.about_tagline),
            style = MicaTheme.typography.bodyMd,
            color = MicaTheme.colors.textSecondary,
            modifier = Modifier.padding(top = HifiSpacing.xxs),
        )
        Text(
            text = stringResource(R.string.about_subtitle),
            style = MicaTheme.typography.caption,
            color = MicaTheme.colors.textTertiary,
            modifier = Modifier.padding(top = HifiSpacing.sm),
        )
    }
}

@Composable
private fun AboutInfoRow(
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = HifiSize.touchTarget)
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                },
            )
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
    ) {
        Text(
            text = title,
            style = MicaTheme.typography.bodyLg,
            color = MicaTheme.colors.textPrimary,
        )
        Text(
            text = subtitle,
            style = MicaTheme.typography.caption,
            color = if (onClick == null) MicaTheme.colors.textTertiary else MicaTheme.colors.accent,
            modifier = Modifier.padding(top = HifiSpacing.xxs),
        )
    }
}

@Composable
private fun LicenseRow(
    name: String,
    license: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
    ) {
        Text(
            text = name,
            style = MicaTheme.typography.bodyMd,
            color = MicaTheme.colors.textPrimary,
        )
        Text(
            text = license,
            style = MicaTheme.typography.monoSm,
            color = MicaTheme.colors.textSecondary,
            modifier = Modifier.padding(top = HifiSpacing.xxs),
        )
        HorizontalDivider(
            color = MicaTheme.colors.divider,
            modifier = Modifier.padding(top = HifiSpacing.sm),
        )
    }
}

@Composable
private fun AboutCapabilityRow(
    title: String,
    detail: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.xs),
    ) {
        Text(
            text = title,
            style = MicaTheme.typography.bodyMd,
            color = MicaTheme.colors.textPrimary,
        )
        Text(
            text = detail,
            style = MicaTheme.typography.monoSm,
            color = MicaTheme.colors.textSecondary,
            modifier = Modifier.padding(top = HifiSpacing.xxs),
        )
    }
}

@Composable
private fun AboutLinkRow(
    title: String,
    url: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
    ) {
        Text(
            text = title,
            style = MicaTheme.typography.bodyLg,
            color = MicaTheme.colors.accent,
        )
        Text(
            text = url,
            style = MicaTheme.typography.caption,
            color = MicaTheme.colors.textTertiary,
            modifier = Modifier.padding(top = HifiSpacing.xxs),
        )
    }
}

@Composable
private fun AboutParagraph(text: String) {
    Text(
        text = text,
        style = MicaTheme.typography.bodyMd,
        color = MicaTheme.colors.textSecondary,
        modifier = Modifier.padding(horizontal = HifiSpacing.lg, vertical = HifiSpacing.sm),
    )
}
