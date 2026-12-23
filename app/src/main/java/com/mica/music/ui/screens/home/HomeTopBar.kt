package com.mica.music.ui.screens.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.mica.music.R
import com.mica.music.ui.motion.MicaMotion
import com.mica.music.ui.theme.HifiSize
import com.mica.music.ui.theme.HifiSpacing
import com.mica.music.data.FolderBrowseMode
import com.mica.music.ui.theme.MicaTheme
import com.mica.music.util.UiText
import kotlinx.coroutines.delay

internal fun resolveTopBarTitle(
    appName: String,
    section: HomeSection,
    playlistName: String?,
    searchOpen: Boolean,
    browseDestination: BrowseDestination,
    folderBrowseMode: FolderBrowseMode = FolderBrowseMode.HIERARCHY,
): UiText = when {
    searchOpen -> UiText.res(R.string.action_search)
    browseDestination is BrowseDestination.Album -> UiText.res(R.string.drawer_item_albums)
    browseDestination is BrowseDestination.Folder -> when {
        browseDestination.scopePathSegments.isNotEmpty() ->
            UiText.dynamic(
                if (folderBrowseMode == FolderBrowseMode.MUSIC_FOLDERS) {
                    browseDestination.scopePathSegments.last()
                } else {
                    browseDestination.scopePathSegments.joinToString(" / ")
                },
            )
        browseDestination.depth > 0 ->
            UiText.res(R.string.top_bar_folder_depth, browseDestination.depth + 1)
        else -> UiText.res(R.string.drawer_item_folders)
    }
    section == HomeSection.Playlist && playlistName != null -> UiText.dynamic(playlistName)
    else -> when (section) {
        HomeSection.Songs -> UiText.dynamic(appName)
        HomeSection.Artists -> UiText.res(R.string.drawer_item_artists)
        HomeSection.Albums -> UiText.res(R.string.drawer_item_albums)
        HomeSection.Folders -> UiText.res(R.string.drawer_item_folders)
        HomeSection.Remote -> UiText.res(R.string.drawer_item_remote)
        HomeSection.Recent -> UiText.res(R.string.drawer_item_recent)
        HomeSection.LibraryAnalysis -> UiText.res(R.string.drawer_item_library_analysis)
        HomeSection.Settings -> UiText.res(R.string.drawer_item_settings)
        HomeSection.Playlist -> UiText.res(R.string.drawer_item_playlists)
    }
}

@Composable
internal fun HomeTopBar(
    title: String,
    showBack: Boolean,
    searchOpen: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    motionEnabled: Boolean,
    showSearchAction: Boolean = true,
    onLeadingClick: () -> Unit,
    onSearchClick: () -> Unit,
) {
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HifiSize.topBarHeight)
            .padding(horizontal = HifiSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = showBack,
            transitionSpec = {
                fadeIn(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs)) togetherWith
                    fadeOut(MicaMotion.tweenFloat(motionEnabled, MicaMotion.DurationShortMs))
            },
            label = "topBarLeading",
        ) { back ->
            IconButton(
                onClick = onLeadingClick,
                modifier = Modifier.size(HifiSize.touchTarget),
            ) {
                Icon(
                    imageVector = if (back) {
                        Icons.AutoMirrored.Outlined.ArrowBack
                    } else {
                        Icons.Outlined.Menu
                    },
                    contentDescription = stringResource(if (back) R.string.action_back else R.string.cd_menu),
                    tint = MicaTheme.colors.textPrimary,
                    modifier = Modifier.size(HifiSize.iconLg),
                )
            }
        }

        AnimatedContent(
            targetState = searchOpen,
            modifier = Modifier.weight(1f),
            transitionSpec = MicaMotion.topBarSearchTransition(motionEnabled),
            label = "topBarSearch",
        ) { open ->
            if (open) {
                LaunchedEffect(Unit) {
                    if (motionEnabled) delay(MicaMotion.DurationShortMs.toLong())
                    searchFocusRequester.requestFocus()
                    keyboardController?.show()
                }
                TextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(searchFocusRequester),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.home_search_placeholder),
                            style = MicaTheme.typography.bodyMd,
                            color = MicaTheme.colors.textTertiary,
                        )
                    },
                    textStyle = MicaTheme.typography.bodyMd,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions.Default,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.cd_clear),
                                    tint = MicaTheme.colors.textSecondary,
                                )
                            }
                        }
                    },
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MicaTheme.typography.titleMd.copy(
                            fontSize = 22.sp,
                            lineHeight = 30.sp,
                        ),
                        color = MicaTheme.colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = HifiSpacing.xs),
                        textAlign = TextAlign.Center,
                    )
                    if (showSearchAction) {
                        IconButton(
                            onClick = onSearchClick,
                            modifier = Modifier.size(HifiSize.touchTarget),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = stringResource(R.string.action_search),
                                tint = MicaTheme.colors.textPrimary,
                                modifier = Modifier.size(HifiSize.iconLg),
                            )
                        }
                    } else {
                        Spacer(Modifier.size(HifiSize.touchTarget))
                    }
                }
            }
        }
    }
}
