package com.example.musiccafe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class DriveAudioFile(
    val id: String,
    val name: String,
    val mimeType: String,
    val isFolder: Boolean,
    val sizeBytes: Long?,
    val thumbnailLink: String? = null
)

data class DriveFilePage(
    val files: List<DriveAudioFile>,
    val nextPageToken: String?
)

class DriveApiException(
    val statusCode: Int,
    message: String
) : IOException(message)

private const val DRIVE_API_BASE_URL = "https://www.googleapis.com/drive/v3/files"
private const val DRIVE_FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
private const val MAX_DRIVE_PREVIEW_FILE_BYTES = 100L * 1024 * 1024
private const val MAX_DRIVE_PREVIEW_CACHE_BYTES = 200L * 1024 * 1024

fun listDriveFiles(
    accessToken: String,
    folderId: String,
    pageToken: String? = null
): DriveFilePage {
    val query = "'$folderId' in parents and trashed = false"
    val uriBuilder = Uri.parse(DRIVE_API_BASE_URL).buildUpon()
        .appendQueryParameter("q", query)
        .appendQueryParameter("pageSize", "100")
        .appendQueryParameter("orderBy", "folder,name")
        .appendQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,thumbnailLink)")
    if (pageToken != null) {
        uriBuilder.appendQueryParameter("pageToken", pageToken)
    }

    val response = executeDriveRequest(accessToken, uriBuilder.build().toString())
    val json = JSONObject(response)
    val filesJson = json.optJSONArray("files")
    val files = buildList {
        if (filesJson != null) {
            for (index in 0 until filesJson.length()) {
                val file = filesJson.getJSONObject(index)
                val mimeType = file.optString("mimeType")
                val name = file.optString("name")
                val isFolder = mimeType == DRIVE_FOLDER_MIME_TYPE
                if (isFolder || isAudioFile(mimeType, name)) {
                    add(
                        DriveAudioFile(
                            id = file.getString("id"),
                            name = name,
                            mimeType = mimeType,
                            isFolder = isFolder,
                            sizeBytes = file.optString("size").toLongOrNull(),
                            thumbnailLink = file.optString("thumbnailLink").takeIf(String::isNotBlank)
                        )
                    )
                }
            }
        }
    }
    return DriveFilePage(files, json.optString("nextPageToken").takeIf(String::isNotBlank))
}

fun downloadDriveFile(
    context: Context,
    file: DriveAudioFile,
    accessToken: String
): Uri {
    val safeName = sanitizeFileName(file.name)
    val extension = safeName.substringAfterLast('.', "")
    val baseName = if (extension.isBlank()) safeName else safeName.removeSuffix(".$extension")
    var destination = File(context.filesDir, safeName)
    var suffix = 1
    while (destination.exists()) {
        val nextName = if (extension.isBlank()) {
            "$baseName-$suffix"
        } else {
            "$baseName-$suffix.$extension"
        }
        destination = File(context.filesDir, nextName)
        suffix++
    }

    val previewFile = drivePreviewFile(context, file)
    if (previewFile.isFile) {
        try {
            previewFile.copyTo(destination)
        } catch (exception: IOException) {
            destination.delete()
            throw exception
        }
        return Uri.fromFile(destination)
    }

    val url = Uri.parse("$DRIVE_API_BASE_URL/${Uri.encode(file.id)}")
        .buildUpon()
        .appendQueryParameter("alt", "media")
        .build()
        .toString()
    try {
        val connection = createDriveConnection(accessToken, url)
        try {
            checkResponse(connection)
            connection.inputStream.use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
        } finally {
            connection.disconnect()
        }
    } catch (exception: IOException) {
        destination.delete()
        throw exception
    }
    return Uri.fromFile(destination)
}

fun loadDrivePreviewMetadata(
    context: Context,
    file: DriveAudioFile,
    accessToken: String
): TrackMetadata? {
    if (file.sizeBytes != null && file.sizeBytes > MAX_DRIVE_PREVIEW_FILE_BYTES) {
        Log.i("MusicCafeDrive", "Skipping artwork preview for an audio file larger than 100 MB.")
        return null
    }

    return try {
        val previewFile = drivePreviewFile(context, file)
        if (!previewFile.isFile &&
            !downloadDrivePreview(context, file, accessToken, previewFile)
        ) {
            return null
        }
        loadTrackMetadata(context, Uri.fromFile(previewFile))
    } catch (exception: IOException) {
        Log.w("MusicCafeDrive", "Couldn't prepare a temporary audio preview.", exception)
        null
    }
}

fun loadDriveThumbnail(accessToken: String, thumbnailLink: String): Bitmap? {
    val thumbnailUri = Uri.parse(thumbnailLink)
    val host = thumbnailUri.host.orEmpty()
    if (thumbnailUri.scheme != "https" ||
        (host != "drive.google.com" && !host.endsWith(".googleusercontent.com"))
    ) {
        return null
    }

    val connection = createDriveConnection(accessToken, thumbnailLink)
    return try {
        checkResponse(connection)
        connection.inputStream.use(BitmapFactory::decodeStream)
    } catch (exception: IOException) {
        Log.w("MusicCafeDrive", "Couldn't load a Google Drive thumbnail.", exception)
        null
    } finally {
        connection.disconnect()
    }
}

private fun drivePreviewFile(context: Context, file: DriveAudioFile): File {
    val directory = File(context.cacheDir, "drive-audio-previews")
    if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
        throw IOException("Couldn't create the temporary Drive preview cache.")
    }
    val fileHash = MessageDigest.getInstance("SHA-256")
        .digest(file.id.toByteArray())
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    val previewFile = File(directory, fileHash)
    if (previewFile.isFile && file.sizeBytes != null &&
        previewFile.length() != file.sizeBytes
    ) {
        previewFile.delete()
    }
    return previewFile
}

private fun downloadDrivePreview(
    context: Context,
    file: DriveAudioFile,
    accessToken: String,
    destination: File
): Boolean {
    val temporaryFile = File(destination.parentFile, "${destination.name}.tmp")
    val url = Uri.parse("$DRIVE_API_BASE_URL/${Uri.encode(file.id)}")
        .buildUpon()
        .appendQueryParameter("alt", "media")
        .build()
        .toString()
    val connection = createDriveConnection(accessToken, url)
    try {
        checkResponse(connection)
        if (connection.contentLengthLong > MAX_DRIVE_PREVIEW_FILE_BYTES) {
            Log.i("MusicCafeDrive", "Skipping artwork preview for an audio file larger than 100 MB.")
            return false
        }
        val totalBytes = connection.inputStream.use { input ->
            FileOutputStream(temporaryFile).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var copied = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    copied += read
                    if (copied > MAX_DRIVE_PREVIEW_FILE_BYTES) {
                        Log.i("MusicCafeDrive", "Skipping artwork preview after reaching the 100 MB limit.")
                        return false
                    }
                    output.write(buffer, 0, read)
                }
                copied
            }
        }
        if (file.sizeBytes != null && totalBytes != file.sizeBytes) {
            throw IOException("Google Drive returned an incomplete audio preview.")
        }
        if (!temporaryFile.renameTo(destination)) {
            temporaryFile.copyTo(destination, overwrite = true)
            temporaryFile.delete()
        }
        trimDrivePreviewCache(context.cacheDir, destination)
        return true
    } catch (exception: IOException) {
        destination.delete()
        Log.w("MusicCafeDrive", "Couldn't prepare a temporary audio preview.", exception)
        return false
    } finally {
        temporaryFile.delete()
        connection.disconnect()
    }
}

private fun trimDrivePreviewCache(cacheDir: File, keepFile: File) {
    val previewDirectory = File(cacheDir, "drive-audio-previews")
    val previews = previewDirectory.listFiles()
        ?.filterNot { it.name.endsWith(".tmp") || it == keepFile }
        ?.sortedBy(File::lastModified)
        ?: return
    var totalBytes = previews.sumOf(File::length) + keepFile.length()
    for (preview in previews) {
        if (totalBytes <= MAX_DRIVE_PREVIEW_CACHE_BYTES) break
        val previewSize = preview.length()
        if (preview.delete()) totalBytes -= previewSize
    }
}

private fun isAudioFile(mimeType: String, name: String): Boolean {
    if (isSupportedAudioMimeType(mimeType)) return true
    val normalizedName = name.lowercase()
    return listOf(".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus")
        .any(normalizedName::endsWith)
}

private fun executeDriveRequest(accessToken: String, url: String): String {
    val connection = createDriveConnection(accessToken, url)
    try {
        checkResponse(connection)
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

private fun createDriveConnection(accessToken: String, url: String): HttpURLConnection {
    return (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("Authorization", "Bearer $accessToken")
        setRequestProperty("Accept", "*/*")
    }
}

private fun checkResponse(connection: HttpURLConnection) {
    val statusCode = connection.responseCode
    if (statusCode !in 200..299) {
        val responseMessage = connection.errorStream?.bufferedReader()?.use { it.readText() }
        throw DriveApiException(
            statusCode,
            responseMessage?.takeIf(String::isNotBlank)
                ?: "Google Drive returned HTTP $statusCode."
        )
    }
}
