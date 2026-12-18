package com.example.musiccafe.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musiccafe.MainActivity
import com.example.musiccafe.Playlist
import com.example.musiccafe.loadDownloadedSongs
import com.example.musiccafe.loadPlaylists
import com.example.musiccafe.loadRecentlyPlayed
import com.example.musiccafe.addRecentlyPlayed
import com.example.musiccafe.deleteDownloadedSong
import com.example.musiccafe.deleteAllDownloadedSongs
import com.example.musiccafe.loadImportedSongs
import com.example.musiccafe.loadDriveImportedSongs
import com.example.musiccafe.saveDriveImportedSongs
import com.example.musiccafe.saveDownloadedSongs
import com.example.musiccafe.savePlaylists
import com.example.musiccafe.saveImportedSongs
import com.example.musiccafe.DriveApiException
import com.example.musiccafe.downloadDriveFile
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
fun MusicCafeApp(activity: MainActivity) {
    val context = LocalContext.current
    var selectedItem by remember { mutableStateOf("Home") }
    var isImportScreenOpen by remember { mutableStateOf(false) }
    var importedSongs by remember { mutableStateOf(loadImportedSongs(context)) }
    var driveImportedSongs by remember {
        mutableStateOf(loadDriveImportedSongs(context).filterValues { it in importedSongs })
    }
    var playlists by remember { mutableStateOf(loadPlaylists(context)) }
    var recentlyPlayed by remember { mutableStateOf(loadRecentlyPlayed(context)) }
    var selectedPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var playingSong by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isShuffleEnabled by remember { mutableStateOf(false) }
    var isRepeatEnabled by remember { mutableStateOf(false) }
    var isNowPlayingOpen by remember { mutableStateOf(false) }
    var downloadedSongs by remember { mutableStateOf(loadDownloadedSongs(context)) }
    var isDevicePickerOpen by remember { mutableStateOf(false) }
    var isGoogleDriveScreenOpen by remember { mutableStateOf(false) }
    var driveAccessToken by remember { mutableStateOf<String?>(null) }
    var driveIsAuthorizing by remember { mutableStateOf(false) }
    var driveAuthorizationError by remember { mutableStateOf<String?>(null) }
    var driveImportingFileId by remember { mutableStateOf<String?>(null) }
    var driveImportError by remember { mutableStateOf<String?>(null) }
    var driveImportMessage by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(importedSongs) {
        saveImportedSongs(context, importedSongs)
        val activeDriveImports = driveImportedSongs.filterValues { it in importedSongs }
        if (activeDriveImports != driveImportedSongs) {
            driveImportedSongs = activeDriveImports
        }
    }

    LaunchedEffect(driveImportedSongs) {
        saveDriveImportedSongs(context, driveImportedSongs)
    }

    LaunchedEffect(downloadedSongs) {
        saveDownloadedSongs(context, downloadedSongs)
    }

    LaunchedEffect(playlists) {
        savePlaylists(context, playlists)
    }

    val requestAudioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        isDevicePickerOpen = granted
    }

    val driveAuthorizationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        driveIsAuthorizing = false
        if (result.resultCode != Activity.RESULT_OK || result.data == null) {
            driveAuthorizationError = "Google Drive access was not granted."
        } else {
            try {
                val authorizationResult = Identity.getAuthorizationClient(activity)
                    .getAuthorizationResultFromIntent(result.data!!)
                val token = authorizationResult.accessToken
                if (token.isNullOrBlank()) {
                    driveAuthorizationError = "Google did not return a Drive access token."
                } else {
                    driveAccessToken = token
                    driveAuthorizationError = null
                }
            } catch (exception: ApiException) {
                driveAuthorizationError = exception.localizedMessage
                    ?: "Couldn't authorize access to Google Drive."
            }
        }
    }

    val authorizeGoogleDrive: () -> Unit = {
        driveAuthorizationError = null
        driveIsAuthorizing = true
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(Scope("https://www.googleapis.com/auth/drive.readonly"))
            )
            .build()
        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { authorizationResult ->
                if (authorizationResult.hasResolution()) {
                    val pendingIntent = authorizationResult.pendingIntent
                    if (pendingIntent == null) {
                        driveIsAuthorizing = false
                        driveAuthorizationError = "Google couldn't start Drive authorization."
                    } else {
                        driveAuthorizationLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        )
                    }
                } else {
                    val token = authorizationResult.accessToken
                    driveIsAuthorizing = false
                    if (token.isNullOrBlank()) {
                        driveAuthorizationError = "Google did not return a Drive access token."
                    } else {
                        driveAccessToken = token
                    }
                }
            }
            .addOnFailureListener { exception ->
                driveIsAuthorizing = false
                driveAuthorizationError = exception.localizedMessage
                    ?: "Couldn't authorize access to Google Drive."
            }
    }

    Column(modifier = Modifier.fillMaxSize().background(ContentBackground)) {
        Box(modifier = Modifier.weight(1f)) {
            if (isGoogleDriveScreenOpen) {
                GoogleDriveImportScreen(
                    accessToken = driveAccessToken,
                    isAuthorizing = driveIsAuthorizing,
                    authorizationError = driveAuthorizationError,
                    importingFileId = driveImportingFileId,
                    importedDriveSongs = driveImportedSongs.filterValues { it in importedSongs },
                    importError = driveImportError,
                    importMessage = driveImportMessage,
                    onAuthorize = authorizeGoogleDrive,
                    onImportFile = { file ->
                        val token = driveAccessToken
                        if (token != null && driveImportingFileId == null) {
                            driveImportingFileId = file.id
                            driveImportError = null
                            driveImportMessage = null
                            coroutineScope.launch {
                                try {
                                    val savedUri = withContext(Dispatchers.IO) {
                                        downloadDriveFile(context, file, token)
                                    }
                                    importedSongs = (importedSongs + savedUri).distinct()
                                    downloadedSongs = downloadedSongs + savedUri
                                    driveImportedSongs = driveImportedSongs + (file.id to savedUri)
                                    driveImportMessage = "Imported ${file.name}"
                                } catch (exception: IOException) {
                                    if (exception is DriveApiException && exception.statusCode == 401) {
                                        driveAccessToken = null
                                        driveAuthorizationError = "Drive access expired. Reconnect to continue."
                                    } else {
                                        driveImportError = "Couldn't import ${file.name}: " +
                                            (exception.localizedMessage ?: "Drive request failed.")
                                    }
                                } finally {
                                    driveImportingFileId = null
                                }
                            }
                        }
                    },
                    onBack = {
                        isGoogleDriveScreenOpen = false
                        driveAccessToken = null
                        driveAuthorizationError = null
                        driveImportError = null
                        driveImportMessage = null
                    }
                )
            } else if (isNowPlayingOpen && playingSong != null) {
                NowPlayingContent(
                    activity = activity,
                    songUri = playingSong!!.first,
                    songTitle = playingSong!!.second,
                    isPlaying = isPlaying,
                    isShuffleEnabled = isShuffleEnabled,
                    isRepeatEnabled = isRepeatEnabled,
                    onBack = { isNowPlayingOpen = false },
                    onPlayingChanged = { isPlaying = it },
                    onShuffleChanged = { isShuffleEnabled = it },
                    onRepeatChanged = {
                        isRepeatEnabled = it
                        activity.getPlaybackService()?.setRepeatEnabled(it)
                    }
                )
            } else {
                LandingContent(
                    selectedItem = selectedItem,
                    selectedPlaylist = selectedPlaylist,
                    isImportScreenOpen = isImportScreenOpen,
                    isDevicePickerOpen = isDevicePickerOpen,
                    importedSongs = importedSongs,
                    downloadedSongs = downloadedSongs,
                    recentlyPlayed = recentlyPlayed,
                    onChooseAudioFiles = {
                        isImportScreenOpen = true
                        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Manifest.permission.READ_MEDIA_AUDIO
                        } else {
                            Manifest.permission.READ_EXTERNAL_STORAGE
                        }
                        requestAudioPermission.launch(permission)
                    },
                    onCloseDevicePicker = { isDevicePickerOpen = false },
                    onAddDeviceSong = { audioUri ->
                        importedSongs = (importedSongs + audioUri).distinct()
                    },
                    onOpenSavedSongs = {
                    selectedItem = "Saved songs"
                    isImportScreenOpen = false
                },
                    onBackToLibrary = {
                    selectedItem = "Library"
                    isImportScreenOpen = false
                },
                    onBackFromImport = {
                    selectedItem = "Library"
                    isImportScreenOpen = false
                },
                    onPlaySong = { uri, song ->
                    val service = activity.getPlaybackService()
                    if (service != null) {
                        service.playSong(uri, song)
                        recentlyPlayed = addRecentlyPlayed(context, uri)
                        playingSong = uri to song
                        isNowPlayingOpen = false
                        isPlaying = true
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            context.startForegroundService(Intent(context, com.example.musiccafe.MediaPlaybackService::class.java))
                        } else {
                            context.startService(Intent(context, com.example.musiccafe.MediaPlaybackService::class.java))
                        }
                    }
                    },
                    onDeleteSong = { uri ->
                    if (uri in downloadedSongs && !deleteDownloadedSong(uri)) return@LandingContent
                    importedSongs = importedSongs.filterNot { it == uri }
                    downloadedSongs = downloadedSongs - uri
                    playlists = playlists.map { playlist ->
                        playlist.copy(songs = playlist.songs - uri)
                    }
                    if (playingSong?.first == uri) {
                        activity.getPlaybackService()?.stopPlayback()
                        playingSong = null
                        isPlaying = false
                    }
                    },
                    onDeleteAllDownloads = {
                    val deletedSongs = deleteAllDownloadedSongs(downloadedSongs)
                    importedSongs = importedSongs.filterNot { it in deletedSongs }
                    downloadedSongs = downloadedSongs - deletedSongs
                    playlists = playlists.map { playlist ->
                        playlist.copy(songs = playlist.songs - deletedSongs)
                    }
                    if (playingSong?.first in deletedSongs) {
                        activity.getPlaybackService()?.stopPlayback()
                        playingSong = null
                        isPlaying = false
                    }
                    },
                    onOpenImportSongs = {
                    selectedItem = "Import songs"
                    isImportScreenOpen = true
                    },
                    onOpenCreatePlaylist = {
                        selectedPlaylist = null
                    selectedItem = "Create playlist"
                    isImportScreenOpen = false
                    },
                    onOpenPlaylist = { playlist ->
                    selectedPlaylist = playlist
                    selectedItem = "Playlist"
                    isImportScreenOpen = false
                    },
                    onClosePlaylist = {
                        selectedPlaylist = null
                        selectedItem = "Library"
                    },
                    onEditPlaylist = {
                        selectedItem = "Create playlist"
                    },
                    playlists = playlists,
                    onSavePlaylist = { name, songs ->
                        playlists = selectedPlaylist?.let { current ->
                            playlists.map { playlist ->
                                if (playlist == current) Playlist(name, songs) else playlist
                            }
                        } ?: (playlists + Playlist(name, songs))
                        selectedPlaylist = null
                    selectedItem = "Library"
                    isImportScreenOpen = false
                    },
                    onChooseGoogleDriveFiles = {
                        isImportScreenOpen = true
                        isGoogleDriveScreenOpen = true
                        driveImportError = null
                        driveImportMessage = null
                        authorizeGoogleDrive()
                    }
                )
            }
        }
        if (playingSong != null) {
            MiniPlayer(playingSong!!.first, playingSong!!.second, isPlaying, onOpen = { isNowPlayingOpen = true }) {
                val service = activity.getPlaybackService()
                if (service != null) {
                    if (service.isCurrentlyPlaying()) {
                        service.pausePlayback()
                        isPlaying = false
                    } else {
                        service.resumePlayback()
                        isPlaying = true
                    }
                }
            }
        }
        BottomNavigationBar(selectedItem) { destination ->
            isNowPlayingOpen = false
            isImportScreenOpen = false
            isGoogleDriveScreenOpen = false
            driveAccessToken = null
            selectedPlaylist = null
            selectedItem = destination
        }
    }
}

@Composable
private fun BottomNavigationBar(selectedItem: String, onItemSelected: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(SidebarBackground)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceAround
    ) {
        BottomNavigationItem("Home", Icons.Outlined.Home, selectedItem, onItemSelected)
        BottomNavigationItem("Library", Icons.Outlined.LibraryMusic, selectedItem, onItemSelected)
    }
}

@Composable
private fun BottomNavigationItem(
    label: String,
    icon: ImageVector,
    selectedItem: String,
    onItemSelected: (String) -> Unit
) {
    Column(
        modifier = Modifier.width(76.dp).clickable { onItemSelected(label) },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selectedItem == label) AccentGreen else SidebarText,
            modifier = Modifier.height(30.dp)
        )
        Text(label, color = if (selectedItem == label) AccentGreen else SidebarText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LandingContent(
    selectedItem: String,
    selectedPlaylist: Playlist?,
    isImportScreenOpen: Boolean,
    isDevicePickerOpen: Boolean,
    importedSongs: List<Uri>,
    downloadedSongs: Set<Uri>,
    recentlyPlayed: List<Uri>,
    onChooseAudioFiles: () -> Unit,
    onCloseDevicePicker: () -> Unit,
    onAddDeviceSong: (Uri) -> Unit,
    onOpenSavedSongs: () -> Unit,
    onBackToLibrary: () -> Unit,
    onBackFromImport: () -> Unit,
    onPlaySong: (Uri, String) -> Unit,
    onDeleteSong: (Uri) -> Unit,
    onDeleteAllDownloads: () -> Unit,
    onOpenImportSongs: () -> Unit,
    onOpenCreatePlaylist: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onClosePlaylist: () -> Unit,
    onEditPlaylist: () -> Unit,
    playlists: List<Playlist>,
    onSavePlaylist: (String, Set<Uri>) -> Unit,
    onChooseGoogleDriveFiles: () -> Unit
) {
    if (isImportScreenOpen) {
        ImportSongsContent(
            onBack = onBackFromImport,
            importedSongs = importedSongs,
            downloadedSongs = downloadedSongs,
            onChooseAudioFiles = onChooseAudioFiles,
            isDevicePickerOpen = isDevicePickerOpen,
            onCloseDevicePicker = onCloseDevicePicker,
            onAddDeviceSong = onAddDeviceSong,
            onChooseGoogleDriveFiles = onChooseGoogleDriveFiles,
            onDeleteAllDownloads = onDeleteAllDownloads
        )
        return
    }

    when (selectedItem) {
        "Library" -> LibraryContent(importedSongs, onOpenSavedSongs, playlists, onOpenCreatePlaylist, onOpenPlaylist)
        "Saved songs" -> SavedSongsContent(
            importedSongs,
            downloadedSongs,
            onBackToLibrary,
            onPlaySong,
            onOpenImportSongs,
            onDeleteSong,
            onDeleteAllDownloads
        )
        "Create playlist" -> CreatePlaylistContent(
            importedSongs,
            downloadedSongs,
            onSavePlaylist = onSavePlaylist,
            onBack = onBackToLibrary,
            initialPlaylist = selectedPlaylist
        )
        "Playlist" -> selectedPlaylist?.let { playlist ->
            PlaylistDetailContent(
                playlist = playlist,
                onBack = onClosePlaylist,
                onEdit = onEditPlaylist,
                onPlaySong = onPlaySong
            )
        }
        else -> HomeContent(
            onOpenSavedSongs = onOpenSavedSongs,
            importedSongs = importedSongs,
            playlists = playlists,
            onOpenPlaylist = onOpenPlaylist,
            recentlyPlayed = recentlyPlayed,
            onPlaySong = onPlaySong
        )
    }
}
