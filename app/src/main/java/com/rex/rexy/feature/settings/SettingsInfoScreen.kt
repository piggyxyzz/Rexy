package com.rex.rexy.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rex.rexy.BuildConfig
import com.rex.rexy.R
import com.rex.rexy.ui.navigation.RexyCollapsingPage
import com.rex.rexy.ui.navigation.topScrollOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

internal enum class SettingsInfoPage(
    val title: String,
    @param:DrawableRes val icon: Int,
    val subtitle: String? = null,
    val licenseAssets: List<String> = emptyList(),
    val heading: String = title
) {
    ReleaseNotes("What's new", R.drawable.rexy_library_history),
    About("About Rexy", R.drawable.rexy_information),
    Privacy("Privacy", R.drawable.rexy_privacy),
    Licenses("Open-source licenses", R.drawable.rexy_clipboard),
    Credits(
        "Credits & acknowledgements",
        R.drawable.rexy_profile_outline,
        heading = "Credits"
    ),
    RexyLicense(
        "Rexy",
        R.drawable.rexy_clipboard,
        "GNU General Public License v3.0 only (GPL-3.0-only)",
        listOf("gpl-3.0.txt"),
        heading = "Rexy license"
    ),
    Apache(
        "Apache License 2.0",
        R.drawable.rexy_clipboard,
        "AndroidX, JetBrains Kotlin and annotations, kotlinx libraries, Guava, and JSpecify",
        listOf("apache-2.0.txt")
    ),
    TagLib(
        "TagLib and Android wrapper",
        R.drawable.rexy_clipboard,
        "GNU GPL v3.0 only, Apache 2.0, and dependency notices",
        listOf(
            "audio-tag-editor-notices.txt", "taglib-authors.txt", "gpl-3.0.txt",
            "kyant-taglib-apache-2.0.txt", "utfcpp-boost-1.0.txt", "taglib-mpl-1.1.txt",
            "llvm-runtime-notices.txt"
        )
    ),
    Inter("Inter", R.drawable.rexy_clipboard, "SIL Open Font License 1.1", listOf("inter-ofl-1.1.txt")),
    ThirdPartyNotices(
        "Third-party notices",
        R.drawable.rexy_clipboard,
        "Attributions for libraries and native components",
        listOf("third-party-notices.txt")
    );

    val parent: SettingsInfoPage?
        get() = if (licenseAssets.isEmpty()) null else Licenses
}

@Composable
internal fun SettingsInfoRow(page: SettingsInfoPage, onOpen: (SettingsInfoPage) -> Unit) {
    SettingsNavigationRow(page.icon, page.title, page.subtitle) { onOpen(page) }
}

@Composable
internal fun SettingsInfoScreen(page: SettingsInfoPage, onBack: () -> Unit, onOpen: (SettingsInfoPage) -> Unit) {
    val context = LocalContext.current
    val license by produceState<LicenseText?>(null, page) {
        if (page.licenseAssets.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                val blocks = page.licenseAssets.flatMap { name ->
                    context.assets.open("licenses/$name").bufferedReader().use { reader ->
                        reader.readText().trim().split(Regex("\\n[ \\t\\r]*\\n+"))
                    }
                }
                LicenseText.Ready(blocks)
            } catch (_: IOException) {
                LicenseText.Unavailable
            }
        }
    }

    val listState = rememberLazyListState()
    RexyCollapsingPage(
        page.heading,
        navigationIcon = { SettingsBackButton(onClick = onBack) },
        scrollOffset = listState::topScrollOffset
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (page) {
                SettingsInfoPage.ReleaseNotes -> item { ReleaseNotes() }
                SettingsInfoPage.About -> item {
                    SettingsPanel {
                        InfoParagraph(
                            "Rexy is an Android music player for the audio files you keep on your device. " +
                                "It brings listening, lyrics, playlists, and song memories together in one place.\n\n" +
                                "The focus is on keeping your collection under your control and making it easy to enjoy offline."
                        )
                    }
                }
                SettingsInfoPage.Privacy -> {
                    item { PrivacyStorage() }
                    item { PrivacyServices() }
                    item {
                        SettingsSection("Feedback and links") {
                            InfoParagraph(
                                "Send feedback opens a draft in your email app. Bug reports prefill the Rexy version, " +
                                    "Android version, and device model. You decide what to send. External links open in another app."
                            )
                        }
                    }
                }
                SettingsInfoPage.Licenses -> item {
                    SettingsPanel {
                        androidx.compose.foundation.layout.Column {
                            SettingsInfoPage.entries.filter { it.parent == SettingsInfoPage.Licenses }
                                .forEachIndexed { index, entry ->
                                    if (index > 0) SettingsDivider()
                                    SettingsInfoRow(entry, onOpen)
                                }
                        }
                    }
                }
                SettingsInfoPage.Credits -> item { Credits() }
                SettingsInfoPage.RexyLicense, SettingsInfoPage.Apache, SettingsInfoPage.TagLib,
                SettingsInfoPage.Inter, SettingsInfoPage.ThirdPartyNotices -> when (val text = license) {
                    null -> item { InfoParagraph("Loading license…") }
                    LicenseText.Unavailable -> item { InfoParagraph("The bundled license couldn’t be opened.") }
                    is LicenseText.Ready -> items(text.blocks) { block ->
                        SelectionContainer {
                            Text(block, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

private sealed interface LicenseText {
    data class Ready(val blocks: List<String>) : LicenseText
    data object Unavailable : LicenseText
}

@Composable
private fun ReleaseNotes() {
    SettingsSection("Version ${BuildConfig.VERSION_NAME}") {
        InfoParagraph(
            "Edit embedded tags in MP3, FLAC, and M4A files. Review MusicBrainz matches before saving. " +
                "Rexy keeps a song’s playlists, lyrics, and history linked when its tags change.",
            "Song information"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "The song information sheet now follows the scroll before dismissing on a pull. Metadata search preserves your draft and offers Retry after a temporary connection failure.",
            "Smoother editing"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Playlist destinations show cover art and indicate where a song is already saved. You can create a playlist from the same sheet.",
            "Add to playlist"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph("Settings now includes release notes, privacy information, licenses, and credits.", "Support and About")
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "White panels stand out against a soft gray background. Search fields and selected items have distinct shades, and the mini-player and navigation bar cast softer shadows.",
            "Light appearance"
        )
    }
}

@Composable
private fun PrivacyStorage() {
    SettingsSection("On your device") {
        InfoParagraph(
            "Rexy uses Android’s audio permission to read your local music. It stores settings, favorites, " +
                "playlists, searches, listening history, saved lyrics and timing, and song memories on your device. " +
                "Artwork and online lookup results may be cached for offline use."
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Confirmed tag edits update the selected file, and Android may ask for write access. " +
                "Rexy allows Android to back up or transfer only appearance, online lookup, screen awake, " +
                "repeat and shuffle preferences."
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Manual backups can include listening history, searches, lyrics and memory notes. " +
                "Rexy saves them without encryption to the location you choose. Keep them private.",
            "Backup & Restore"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Android and trusted media controllers can access your queue and control playback. " +
                "A paired Rexy Connect computer can also receive current track details, artwork and " +
                "Memory Radio clip details over USB. Memory notes stay private. " +
                "You can revoke computer access in Now Playing.",
            "Playback controls"
        )
    }
}

@Composable
private fun PrivacyServices() {
    SettingsSection("Optional online lookups") {
        InfoParagraph(
            "All three lookups are on by default. You can turn each one off in Settings under Lyrics or " +
                "Library & Data. Saved results remain available offline."
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Looks up lyrics using the track title, artist, and any available album and duration. " +
                "You can turn off automatic fetching or request lyrics manually.",
            "LRCLIB"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Library enrichment searches by title, artist or album, and a duration range. " +
                "Find metadata sends the title and artist you entered and a duration range, " +
                "even when automatic enrichment is off.",
            "MusicBrainz"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Wikidata receives artist and album names or a MusicBrainz artist ID. Rexy requests the " +
                "portrait and credits from Wikimedia Commons by image filename.",
            "Wikimedia"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph("Online services receive these lookup terms and standard connection information such as your IP address. Your audio stays on your device during lookups.")
    }
}

@Composable
private fun Credits() {
    SettingsSection("Contributors") {
        InfoParagraph("Lyrics lookup and synced lyrics, made possible by the LRCLIB community.", "LRCLIB")
        SettingsDivider(afterIcon = false)
        InfoParagraph("Recording and release metadata maintained by MusicBrainz editors and the MetaBrainz Foundation.", "MusicBrainz")
        SettingsDivider(afterIcon = false)
        InfoParagraph(
            "Wikidata editors, Wikimedia Commons contributors, and the photographers and artists who share their work. " +
                "Individual portrait credits and license details are available from the portrait.",
            "Wikimedia"
        )
        SettingsDivider(afterIcon = false)
        InfoParagraph("Embedded audio tag editing from the TagLib contributors and Kyant0’s Android wrapper.", "TagLib")
        SettingsDivider(afterIcon = false)
        InfoParagraph("The AndroidX and Media3 teams, Kotlin and its library contributors, and the Inter Project Authors.", "Libraries and typography")
    }
}

@Composable
private fun InfoParagraph(text: String, title: String? = null) {
    androidx.compose.foundation.layout.Column(
        Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        title?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
