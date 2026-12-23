package com.lilly.randombell

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.IOException

class AudioMediaStore(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    fun ensureSystemCopy(track: SelectedAudioTrack): Uri? {
        val existing = track.systemUri?.let(Uri::parse)
        if (existing != null && isReadable(existing)) return existing

        val sourceUri = Uri.parse(track.sourceUri)
        val mimeType = resolver.getType(sourceUri) ?: guessMimeType(track.displayName)
        val relativePath = when (track.tab) {
            AudioTab.RINGTONE -> "Ringtones/RandomRingtone/${track.id}/"
            AudioTab.NOTIFICATION -> "Notifications/RandomRingtone/${track.id}/"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, sanitizeFileName(track.displayName))
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(
                MediaStore.Audio.Media.IS_RINGTONE,
                if (track.tab == AudioTab.RINGTONE) 1 else 0
            )
            put(
                MediaStore.Audio.Media.IS_NOTIFICATION,
                if (track.tab == AudioTab.NOTIFICATION) 1 else 0
            )
        }

        val targetUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null

        try {
            val input = resolver.openInputStream(sourceUri)
                ?: throw IOException("원본 음악을 열 수 없습니다.")
            val output = resolver.openOutputStream(targetUri, "w")
                ?: throw IOException("시스템용 음악 파일을 만들 수 없습니다.")
            input.use { source ->
                output.use { destination ->
                    source.copyTo(destination)
                }
            }
            resolver.update(
                targetUri,
                ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                null,
                null
            )
            return targetUri
        } catch (security: SecurityException) {
            resolver.delete(targetUri, null, null)
            throw security
        } catch (_: Exception) {
            resolver.delete(targetUri, null, null)
            return null
        }
    }

    fun isReadable(uri: Uri): Boolean {
        return try {
            resolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun sanitizeFileName(value: String): String {
        val name = value.substringAfterLast('/').trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return name.ifBlank { "random-tone.mp3" }
    }

    private fun guessMimeType(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "audio/mpeg"
    }
}
