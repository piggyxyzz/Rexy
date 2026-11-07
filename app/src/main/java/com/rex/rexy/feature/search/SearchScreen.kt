
package com.rex.rexy.feature.search

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.feature.library.LocalSongRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current

    val permission = if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    ) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    var permissionGranted by remember {
        mutableStateOf(
            context.checkSelfPermission(permission) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    var songs by remember {
        mutableStateOf<List<LocalSong>>(emptyList())
    }

    var isLoading by remember {
        mutableStateOf(permissionGranted)
    }

    var hasError by remember {
        mutableStateOf(false)
    }

    var query by rememberSaveable {
        mutableStateOf("")
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
    }

    LaunchedEffect(permissionGranted) {
        if (permissionGranted) {
            isLoading = true

            try {
                songs = withContext(Dispatchers.IO) {
                    LocalSongReader.read(context.applicationContext)
                }
                hasError = false
            } catch (e: Exception) {
                hasError = true
            }

            isLoading = false
        } else {
            songs = emptyList()
            isLoading = false
        }
    }

    // Filter the existing local library, not the storage
    // database on every keystroke.
    val matches = remember(songs, query) {
        val term = query.trim()

        if (term.isEmpty()) {
            emptyList()
        } else {
            songs.filter { song ->
                song.title.contains(term, ignoreCase = true) ||
                        song.artist.contains(term, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(12.dp))

        Text(
            text = "search",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text("Search songs or artists")
            },
            leadingIcon = {
                Icon(
                    painter = painterResource(
                        R.drawable.baseline_search_24
                    ),
                    contentDescription = null
                )
            },
            shape = RoundedCornerShape(20.dp),
            singleLine = true
        )

        Spacer(Modifier.height(20.dp))

        when {
            !permissionGranted -> {
                Text(
                    text = "Allow access to search music stored on your phone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = {
                        permissionLauncher.launch(permission)
                    }
                ) {
                    Text("Allow music access")
                }
            }

            isLoading -> {
                CircularProgressIndicator()
            }

            hasError -> {
                Text("Unable to read your music library.")
            }

            songs.isEmpty() -> {
                Text("No local music found.")
            }

            query.isBlank() -> {
                Text(
                    text = "Find a song in your local library.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            matches.isEmpty() -> {
                Text(
                    text = "No matching songs.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            else -> {
                Text(
                    text = "${matches.size} matching songs",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 210.dp)
                ) {
                    items(matches, key = { it.id }) { song ->
                        LocalSongRow(
                            song = song,
                            onClick = {
                                keyboard?.hide()
                                onSongSelected(song, matches)
                            }
                        )
                    }
                }
            }
        }
    }
}
