package com.rex.rexy.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.BuildConfig
import com.rex.rexy.R
import com.rex.rexy.data.metadata.MusicBrainzHttp
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.ui.navigation.detailTransition
import java.net.URI

@Composable
fun SettingsScreen(
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
    onBack: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenBackup: () -> Unit
) {
    var page by rememberSaveable { mutableStateOf<SettingsInfoPage?>(null) }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val scroll = rememberScrollState()
    fun backFromInfo() { page = page?.parent }

    BackHandler(enabled = page != null, onBack = ::backFromInfo)
    AnimatedContent(
        targetState = page,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val back = targetState == null || initialState?.parent == targetState
            detailTransition(if (back) -direction else direction)
        },
        label = "Settings navigation"
    ) { destination ->
        if (destination == null) {
            SettingsHome(appearance, onAppearanceChange, onBack, onOpenStorage, onOpenBackup, scroll) { page = it }
        } else {
            SettingsInfoScreen(destination, onBack = ::backFromInfo, onOpen = { page = it })
        }
    }
}

@Composable
private fun SettingsHome(
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit,
    onBack: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenBackup: () -> Unit,
    scroll: ScrollState,
    onOpenInfo: (SettingsInfoPage) -> Unit
) {
    val context = LocalContext.current
    var keepAwake by remember(context) { mutableStateOf(RexySettings.keepLyricsScreenAwake(context)) }
    var autoFetch by remember(context) { mutableStateOf(RexySettings.autoFetchLyrics(context)) }
    var feedbackOpen by rememberSaveable { mutableStateOf(false) }
    var hiddenOpen by remember { mutableStateOf(false) }
    var supportUnavailable by remember { mutableStateOf(false) }
    val links = LocalUriHandler.current
    val supportUrl = remember { configuredSupportUrl(BuildConfig.SUPPORT_URL) }
    val versionEntry = remember { VersionEntryGesture() }

    val enrichLibrary by remember(context) { RexySettings.observeAutoEnrichMusicLibrary(context) }
        .collectAsState(initial = RexySettings.autoEnrichMusicLibrary(context))
    val artistDownloads by remember(context) { RexySettings.observeDownloadArtistProfiles(context) }
        .collectAsState(initial = RexySettings.downloadArtistProfiles(context))

    Column(
        modifier = Modifier.fillMaxWidth()
            .then(versionEntry.resetOutsideVersion())
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(scroll)
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column {
            SettingsBackButton(onClick = onBack)
            Text("Settings", Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        }

        SettingsSection(title = "Appearance") {
            Column(Modifier.padding(vertical = 8.dp)) {
                AppearanceOptions(appearance, onAppearanceChange)
                SettingsDivider(afterIcon = false)
                LauncherIconOptions()
            }
        }

        SettingsSection(title = "Lyrics") {
            SettingsToggleRow(
                icon = R.drawable.rexy_sleep_timer,
                title = "Keep screen awake",
                subtitle = "Prevent the screen from turning off while viewing lyrics.",
                checked = keepAwake
            ) {
                keepAwake = it
                RexySettings.setKeepLyricsScreenAwake(context, it)
            }
            SettingsDivider()
            SettingsToggleRow(
                icon = R.drawable.rexy_lyrics,
                title = "Automatically fetch lyrics",
                subtitle = "Fetch missing lyrics when opening the Lyrics view.",
                checked = autoFetch
            ) {
                autoFetch = it
                RexySettings.setAutoFetchLyrics(context, it)
            }
        }

        SettingsSection(title = "Library & Data") {
            SettingsToggleRow(
                icon = R.drawable.rexy_library_album,
                title = "Automatically enrich music library",
                subtitle = if (MusicBrainzHttp.configured) {
                    "Match track tags with MusicBrainz. Saved metadata stays available offline."
                } else {
                    "MusicBrainz lookup is paused until a project contact is configured."
                },
                checked = enrichLibrary
            ) { RexySettings.setAutoEnrichMusicLibrary(context, it) }
            SettingsDivider()
            SettingsToggleRow(
                icon = R.drawable.rexy_library_artist,
                title = "Download artist profiles",
                subtitle = "Match artist and album names on Wikimedia. Saved portraits stay available offline.",
                checked = artistDownloads
            ) { RexySettings.setDownloadArtistProfiles(context, it) }
            SettingsDivider()
            SettingsNavigationRow(
                icon = R.drawable.rexy_library_folder,
                title = "Cache & Storage",
                subtitle = "View cache usage and manage downloads.",
                onClick = onOpenStorage
            )
            SettingsDivider()
            SettingsNavigationRow(
                icon = R.drawable.rexy_backup_archive,
                title = "Backup & Restore",
                subtitle = "Save and recover your personal music data.",
                onClick = onOpenBackup
            )
        }

        SettingsSection(title = "Support") {
            SettingsNavigationRow(
                icon = R.drawable.rexy_feedback_email,
                title = "Send feedback",
                subtitle = "Share a bug report, feature idea, or other feedback.",
                onClick = { feedbackOpen = true }
            )
            if (supportUrl != null) {
                SettingsDivider()
                SettingsNavigationRow(
                    icon = R.drawable.rexy_favorite_outline,
                    title = "Support Rexy",
                    subtitle = if (supportUnavailable) "No browser is available to open this link." else "Open the project’s support page.",
                    onClick = {
                        supportUnavailable = try {
                            links.openUri(supportUrl)
                            false
                        } catch (_: IllegalArgumentException) {
                            true
                        } catch (_: SecurityException) {
                            true
                        }
                    }
                )
            }
            SettingsDivider()
            SettingsInfoRow(SettingsInfoPage.ReleaseNotes, onOpenInfo)
        }

        SettingsSection(title = "About") {
            val pages = listOf(SettingsInfoPage.About, SettingsInfoPage.Privacy, SettingsInfoPage.Licenses, SettingsInfoPage.Credits)
            pages.forEachIndexed { index, info ->
                if (index > 0) SettingsDivider()
                SettingsInfoRow(info, onOpenInfo)
            }
        }

        SettingsFooter(versionEntry, onUnlock = { hiddenOpen = true })
    }

    if (feedbackOpen) {
        SettingsFeedbackSheet(onDismiss = { feedbackOpen = false })
    }
    if (hiddenOpen) HiddenEntrySheet(onDismiss = { hiddenOpen = false })
}


internal fun configuredSupportUrl(value: String): String? =
    runCatching { URI(value.trim()) }.getOrNull()?.takeIf {
        it.scheme.equals("https", ignoreCase = true) && !it.host.isNullOrBlank() && it.userInfo == null
    }?.toASCIIString()
