package com.example.musiccafe.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musiccafe.DriveAudioFile
import com.example.musiccafe.TrackMetadata
import com.example.musiccafe.listDriveFiles
import com.example.musiccafe.loadDrivePreviewMetadata
import com.example.musiccafe.loadDriveThumbnail
import com.example.musiccafe.loadTrackMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private data class DriveFolder(val id: String, val name: String)

@Composable
fun GoogleDriveImportScreen(
    accessToken: String?,
    isAuthorizing: Boolean,
    authorizationError: String?,
    importingFileId: String?,
    importedDriveSongs: Map<String, Uri>,
    importError: String?,
    importMessage: String?,
    onAuthorize: () -> Unit,
    onImportFile: (DriveAudioFile) -> Unit,
    onBack: () -> Unit
) {
    var folderStack by remember { mutableStateOf(listOf(DriveFolder("root", "My Drive"))) }
    val currentFolder = folderStack.last()
    var searchText by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var files by remember { mutableStateOf<List<DriveAudioFile>>(emptyList()) }
    var nextPageToken by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var listingError by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val previewSemaphore = remember { Semaphore(2) }

    BackHandler {
        if (folderStack.size > 1) {
            folderStack = folderStack.dropLast(1)
            searchText = ""
        } else {
            onBack()
        }
    }

    LaunchedEffect(accessToken, currentFolder.id, refreshKey) {
        val token = accessToken ?: return@LaunchedEffect
        isLoading = true
        files = emptyList()
        nextPageToken = null
        listingError = null
        try {
            val page = withContext(Dispatchers.IO) {
                listDriveFiles(token, currentFolder.id)
            }
            files = page.files
            nextPageToken = page.nextPageToken
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            listingError = exception.message ?: "Couldn't load this Google Drive folder."
        } finally {
            isLoading = false
        }
    }

    val importedDriveIds = importedDriveSongs.keys
    val audioFiles = files.filter { !it.isFolder }
    val filteredFiles = files.filter { file ->
        val isImported = file.id in importedDriveIds
        val matchesFilter = when {
            file.isFolder -> selectedFilter != "Added"
            selectedFilter == "Added" -> isImported
            selectedFilter == "Not added" -> !isImported
            else -> true
        }
        matchesFilter && (
            searchText.isBlank() || file.name.contains(searchText, ignoreCase = true)
            )
    }
    val loadMore: () -> Unit = {
        val token = accessToken
        val pageToken = nextPageToken
        if (token != null && pageToken != null && !isLoadingMore) {
            scope.launch {
                isLoadingMore = true
                listingError = null
                try {
                    val page = withContext(Dispatchers.IO) {
                        listDriveFiles(token, currentFolder.id, pageToken)
                    }
                    files = (files + page.files).distinctBy { it.id }
                    nextPageToken = page.nextPageToken
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    listingError = exception.message ?: "Couldn't load more Drive files."
                } finally {
                    isLoadingMore = false
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (folderStack.size > 1) {
                    folderStack = folderStack.dropLast(1)
                    searchText = ""
                } else {
                    onBack()
                }
            }) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = if (folderStack.size > 1) "Back to parent folder" else "Back to imports",
                    tint = Color.White
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Google Drive", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                Text(currentFolder.name, color = AccentGreen, fontSize = 14.sp)
                Text(
                    "${audioFiles.count { it.id in importedDriveIds }} of ${audioFiles.size} listed songs added",
                    color = SoftText,
                    fontSize = 12.sp
                )
            }
            if (accessToken != null) {
                Icon(
                    Icons.Outlined.Cloud,
                    contentDescription = null,
                    tint = AccentGreen,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        Text(
            "MusicCafe can read Drive files to import selected songs. It won't change your Drive files.",
            color = SoftText,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 16.dp)
        )
        Text(
            "Visible songs are temporarily cached to check for cover art (up to 100 MB per song).",
            color = SoftText,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 12.dp, bottom = 12.dp)
        )

        if (importError != null) {
            Text(importError, color = Color(0xFFFF8A80), fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))
        } else if (importMessage != null) {
            Text(importMessage, color = AccentGreen, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (accessToken == null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(top = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Outlined.Cloud,
                    contentDescription = null,
                    tint = AccentGreen,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text("Connect to Google Drive", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    authorizationError ?: "Choose a Google account and allow read-only access to browse your audio.",
                    color = SoftText,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = onAuthorize, enabled = !isAuthorizing) {
                    if (isAuthorizing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = AccentGreen,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        if (isAuthorizing) "Connecting…" else "Connect Google Drive",
                        color = AccentGreen
                    )
                }
            }
            return
        }

        Row(
            modifier = Modifier.fillMaxWidth()
                .background(CardBackground, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = SoftText)
            Spacer(modifier = Modifier.width(10.dp))
            BasicTextField(
                value = searchText,
                onValueChange = { searchText = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { innerTextField ->
                    if (searchText.isBlank()) Text("Search this folder", color = SoftText)
                    innerTextField()
                }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Not added", "Added").forEach { filter ->
                Text(
                    text = filter,
                    color = if (selectedFilter == filter) Color.Black else SoftText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .background(
                            if (selectedFilter == filter) AccentGreen else CardBackground,
                            RoundedCornerShape(20.dp)
                        )
                        .clickable { selectedFilter = filter }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        when {
            isLoading -> {
                CircularProgressIndicator(color = AccentGreen)
            }
            listingError != null -> {
                Text(listingError!!, color = Color(0xFFFF8A80), fontSize = 15.sp)
                TextButton(onClick = { refreshKey++ }) {
                    Text("Try again", color = AccentGreen)
                }
            }
            filteredFiles.isEmpty() -> {
                Column {
                    Text(
                        when {
                            searchText.isNotBlank() && nextPageToken != null ->
                                "No matches on this page. Load more to search further."
                            searchText.isNotBlank() -> "No files match \"$searchText\"."
                            selectedFilter == "Not added" -> "All audio in this folder has been added."
                            selectedFilter == "Added" -> "No added audio files in this folder."
                            else -> "No folders or audio files here."
                        },
                        color = SoftText,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(top = 16.dp)
                    )
                    if (nextPageToken != null) {
                        TextButton(onClick = loadMore, enabled = !isLoadingMore) {
                            Text(if (isLoadingMore) "Loading…" else "Load more", color = AccentGreen)
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredFiles, key = { it.id }) { file ->
                        DriveFileRow(
                            file = file,
                            accessToken = accessToken,
                            previewSemaphore = previewSemaphore,
                            importedUri = importedDriveSongs[file.id],
                            isImported = file.id in importedDriveIds,
                            isImporting = importingFileId == file.id,
                            isImportEnabled = importingFileId == null,
                            onClick = {
                                if (file.isFolder) {
                                    folderStack = folderStack + DriveFolder(file.id, file.name)
                                    searchText = ""
                                } else if (file.id !in importedDriveIds) {
                                    onImportFile(file)
                                }
                            }
                        )
                    }
                    if (nextPageToken != null) {
                        item {
                            TextButton(
                                onClick = loadMore,
                                enabled = !isLoadingMore
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = AccentGreen,
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text(if (isLoadingMore) "Loading…" else "Load more", color = AccentGreen)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveFileRow(
    file: DriveAudioFile,
    accessToken: String,
    previewSemaphore: Semaphore,
    importedUri: Uri?,
    isImported: Boolean,
    isImporting: Boolean,
    isImportEnabled: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var metadata by remember(file.id, importedUri) {
        mutableStateOf<TrackMetadata?>(null)
    }
    var artwork by remember(file.id, importedUri) {
        mutableStateOf<Bitmap?>(null)
    }
    var isLoadingPreview by remember(file.id, importedUri) { mutableStateOf(false) }

    LaunchedEffect(file.id, accessToken, importedUri, file.thumbnailLink) {
        isLoadingPreview = !file.isFolder && importedUri == null
        try {
            if (importedUri != null) {
                metadata = withContext(Dispatchers.IO) {
                    loadTrackMetadata(context, importedUri)
                }
            } else if (!file.isFolder) {
                metadata = previewSemaphore.withPermit {
                    withContext(Dispatchers.IO) {
                        loadDrivePreviewMetadata(context, file, accessToken)
                    }
                }
            }
            artwork = metadata?.artwork
            if (!file.isFolder && artwork == null && file.thumbnailLink != null) {
                artwork = previewSemaphore.withPermit {
                    withContext(Dispatchers.IO) {
                        loadDriveThumbnail(accessToken, file.thumbnailLink)
                    }
                }
            }
        } finally {
            isLoadingPreview = false
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .background(
                if (isImported) Color(0xFF102316) else CardBackground,
                RoundedCornerShape(12.dp)
            )
            .clickable(
                enabled = file.isFolder || (!isImported && isImportEnabled),
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            file.isFolder -> Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = AccentGreen,
                modifier = Modifier.size(56.dp).padding(10.dp)
            )
            isLoadingPreview && artwork == null -> CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                color = AccentGreen,
                strokeWidth = 2.dp
            )
            artwork != null -> Image(
                bitmap = artwork!!.asImageBitmap(),
                contentDescription = "Artwork for ${file.name}",
                modifier = Modifier.size(56.dp)
            )
            else -> Icon(
                imageVector = Icons.Outlined.AudioFile,
                contentDescription = null,
                tint = AccentGreen,
                modifier = Modifier.size(56.dp).padding(10.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                metadata?.title?.takeIf(String::isNotBlank) ?: file.name,
                color = Color.White,
                fontSize = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!file.isFolder) {
                Text(
                    metadata?.artist ?: "Google Drive audio",
                    color = SoftText,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!file.isFolder && isImported) {
            Text(
                "Already added",
                color = SoftText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        } else if (!file.isFolder) {
            Spacer(modifier = Modifier.width(8.dp))
            if (isImporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = AccentGreen,
                    strokeWidth = 2.dp
                )
            } else {
                IconButton(onClick = onClick, enabled = isImportEnabled) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = "Import ${file.name}",
                        tint = if (isImportEnabled) AccentGreen else SoftText
                    )
                }
            }
        }
    }
}
