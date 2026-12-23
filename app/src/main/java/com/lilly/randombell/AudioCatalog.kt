package com.lilly.randombell

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile

enum class AudioTab(val databaseKey: String) {
    RINGTONE("RINGTONE"),
    NOTIFICATION("NOTIFICATION")
}


data class SelectedAudioTrack(
    val id: Long,
    val tab: AudioTab,
    val sourceUri: String,
    val displayName: String,
    val systemUri: String?,
    val status: String
)

sealed class AudioRow {
    data class Folder(
        val sourceId: Long,
        val name: String,
        val status: String,
        val trackCount: Int
    ) : AudioRow()

    data class Track(
        val id: Long,
        val sourceId: Long,
        val name: String,
        val durationMs: Long,
        val selected: Boolean,
        val status: String,
        val systemUri: String? = null
    ) : AudioRow()
}

/**
 * Local audio catalog. Failed scans and expired URI grants never delete existing rows.
 */
class AudioCatalog(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE sources (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                tab_key TEXT NOT NULL,
                uri TEXT NOT NULL,
                display_name TEXT NOT NULL,
                source_type TEXT NOT NULL,
                status TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                UNIQUE(tab_key, uri)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE tracks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_id INTEGER NOT NULL,
                tab_key TEXT NOT NULL,
                uri TEXT NOT NULL,
                display_name TEXT NOT NULL,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                mime_type TEXT,
                system_uri TEXT,
                selected INTEGER NOT NULL DEFAULT 1,
                status TEXT NOT NULL,
                last_seen_at INTEGER NOT NULL,
                UNIQUE(tab_key, uri),
                FOREIGN KEY(source_id) REFERENCES sources(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_tracks_source ON tracks(source_id)")
        db.execSQL("CREATE INDEX index_tracks_tab ON tracks(tab_key)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE tracks ADD COLUMN system_uri TEXT")
        }
    }

    fun addSource(
        tab: AudioTab,
        uri: String,
        displayName: String,
        sourceType: String,
        status: String = STATUS_SCANNING
    ): Long {
        val values = ContentValues().apply {
            put("tab_key", tab.databaseKey)
            put("uri", uri)
            put("display_name", displayName)
            put("source_type", sourceType)
            put("status", status)
            put("created_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("sources", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        readableDatabase.rawQuery(
            "SELECT id FROM sources WHERE tab_key=? AND uri=?",
            arrayOf(tab.databaseKey, uri)
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        }
    }

    fun setSourceStatus(sourceId: Long, status: String) {
        writableDatabase.update(
            "sources",
            ContentValues().apply { put("status", status) },
            "id=?",
            arrayOf(sourceId.toString())
        )
    }

    fun validatePersistedGrants(persistedUris: Set<Uri>) {
        val changes = mutableListOf<Pair<Long, String>>()
        readableDatabase.rawQuery("SELECT id, uri, status FROM sources", null).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val uri = Uri.parse(cursor.getString(1))
                val currentStatus = cursor.getString(2)
                val newStatus = when {
                    !persistedUris.contains(uri) -> STATUS_NEEDS_PERMISSION
                    currentStatus == STATUS_NEEDS_PERMISSION -> STATUS_RECHECK
                    else -> null
                }
                if (newStatus != null && newStatus != currentStatus) {
                    changes.add(id to newStatus)
                }
            }
        }
        changes.forEach { (id, status) -> setSourceStatus(id, status) }
    }

    fun resolveDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun scanFolder(context: Context, sourceId: Long, treeUri: Uri) {
        val root = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (_: Exception) {
            null
        }
        if (root == null || !root.exists() || !root.canRead()) {
            setSourceStatus(sourceId, STATUS_NEEDS_PERMISSION)
            return
        }

        // This scan only adds/updates discovered tracks. It never deletes or clears old rows.
        var scanComplete = true
        fun visit(directory: DocumentFile, depth: Int) {
            if (depth > MAX_SCAN_DEPTH) return
            if (!directory.isDirectory || !directory.canRead()) {
                scanComplete = false
                return
            }
            val children = try {
                directory.listFiles()
            } catch (_: Exception) {
                scanComplete = false
                return
            }
            for (child in children) {
                try {
                    when {
                        child.isDirectory -> visit(child, depth + 1)
                        child.isFile && isAudioFile(child.name, child.type) -> {
                            val uri = child.uri
                            val name = child.name ?: uri.lastPathSegment ?: "audio"
                            upsertTrack(
                                sourceId = sourceId,
                                uri = uri.toString(),
                                name = name,
                                durationMs = readDuration(context, uri),
                                mimeType = child.type,
                                status = STATUS_AVAILABLE
                            )
                        }
                    }
                } catch (_: Exception) {
                    // One inaccessible child must not affect existing rows.
                    scanComplete = false
                }
            }
        }

        visit(root, 0)
        setSourceStatus(sourceId, if (scanComplete) STATUS_AVAILABLE else STATUS_RECHECK)
    }

    fun importSingleFile(context: Context, sourceId: Long, uri: Uri) {
        val name = resolveDisplayName(context.contentResolver, uri)
            ?: uri.lastPathSegment
            ?: "audio"
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use {
                upsertTrack(
                    sourceId = sourceId,
                    uri = uri.toString(),
                    name = name,
                    durationMs = readDuration(context, uri),
                    mimeType = context.contentResolver.getType(uri),
                    status = STATUS_AVAILABLE
                )
                setSourceStatus(sourceId, STATUS_AVAILABLE)
            } ?: setSourceStatus(sourceId, STATUS_MISSING)
        } catch (_: SecurityException) {
            setSourceStatus(sourceId, STATUS_NEEDS_PERMISSION)
        } catch (_: Exception) {
            setSourceStatus(sourceId, STATUS_MISSING)
        }
    }

    private fun upsertTrack(
        sourceId: Long,
        uri: String,
        name: String,
        durationMs: Long,
        mimeType: String?,
        status: String
    ) {
        val tabKey = tabKeyForSource(sourceId)
        val values = ContentValues().apply {
            put("source_id", sourceId)
            put("tab_key", tabKey)
            put("uri", uri)
            put("display_name", name)
            put("duration_ms", durationMs)
            put("mime_type", mimeType)
            put("status", status)
            put("last_seen_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("tracks", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        // Update metadata without touching the user's selection state or deleting old records.
        writableDatabase.update(
            "tracks",
            ContentValues().apply {
                put("display_name", name)
                put("duration_ms", durationMs)
                put("mime_type", mimeType)
                put("status", status)
                put("last_seen_at", System.currentTimeMillis())
            },
            "tab_key=? AND uri=?",
            arrayOf(tabKey, uri)
        )
    }

    private fun tabKeyForSource(sourceId: Long): String {
        readableDatabase.rawQuery(
            "SELECT tab_key FROM sources WHERE id=?",
            arrayOf(sourceId.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else AudioTab.RINGTONE.databaseKey
        }
    }

    fun setTrackSystemUri(trackId: Long, systemUri: String?) {
        writableDatabase.update(
            "tracks",
            ContentValues().apply { put("system_uri", systemUri) },
            "id=?",
            arrayOf(trackId.toString())
        )
    }

    fun setTrackStatus(trackId: Long, status: String) {
        writableDatabase.update(
            "tracks",
            ContentValues().apply { put("status", status) },
            "id=?",
            arrayOf(trackId.toString())
        )
    }

    fun getTrackById(trackId: Long): SelectedAudioTrack? {
        readableDatabase.rawQuery(
            "SELECT id, tab_key, uri, display_name, system_uri, status FROM tracks WHERE id=?",
            arrayOf(trackId.toString())
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val tab = if (cursor.getString(1) == AudioTab.NOTIFICATION.databaseKey) {
                AudioTab.NOTIFICATION
            } else {
                AudioTab.RINGTONE
            }
            return SelectedAudioTrack(
                id = cursor.getLong(0),
                tab = tab,
                sourceUri = cursor.getString(2),
                displayName = cursor.getString(3),
                systemUri = cursor.getString(4),
                status = cursor.getString(5)
            )
        }
    }

    fun getTracks(tab: AudioTab): List<SelectedAudioTrack> {
        val result = mutableListOf<SelectedAudioTrack>()
        readableDatabase.rawQuery(
            """
            SELECT id, uri, display_name, system_uri, status
            FROM tracks
            WHERE tab_key=?
            ORDER BY display_name COLLATE NOCASE, id
            """.trimIndent(),
            arrayOf(tab.databaseKey)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    SelectedAudioTrack(
                        id = cursor.getLong(0),
                        tab = tab,
                        sourceUri = cursor.getString(1),
                        displayName = cursor.getString(2),
                        systemUri = cursor.getString(3),
                        status = cursor.getString(4)
                    )
                )
            }
        }
        return result
    }

    fun getSelectedTracks(tab: AudioTab): List<SelectedAudioTrack> {
        val result = mutableListOf<SelectedAudioTrack>()
        readableDatabase.rawQuery(
            """
            SELECT id, uri, display_name, system_uri, status
            FROM tracks
            WHERE tab_key=? AND selected=1
            ORDER BY display_name COLLATE NOCASE, id
            """.trimIndent(),
            arrayOf(tab.databaseKey)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    SelectedAudioTrack(
                        id = cursor.getLong(0),
                        tab = tab,
                        sourceUri = cursor.getString(1),
                        displayName = cursor.getString(2),
                        systemUri = cursor.getString(3),
                        status = cursor.getString(4)
                    )
                )
            }
        }
        return result
    }

    fun setTrackSelected(trackId: Long, selected: Boolean) {
        writableDatabase.update(
            "tracks",
            ContentValues().apply { put("selected", if (selected) 1 else 0) },
            "id=?",
            arrayOf(trackId.toString())
        )
    }

    fun loadRows(tab: AudioTab): List<AudioRow> {
        val result = mutableListOf<AudioRow>()
        readableDatabase.rawQuery(
            "SELECT id, display_name, source_type, status FROM sources WHERE tab_key=? ORDER BY created_at, id",
            arrayOf(tab.databaseKey)
        ).use { sources ->
            while (sources.moveToNext()) {
                val sourceId = sources.getLong(0)
                val displayName = sources.getString(1)
                val sourceType = sources.getString(2)
                val sourceStatus = sources.getString(3)
                val tracks = loadTracks(sourceId, sourceStatus)
                if (sourceType == SOURCE_FOLDER) {
                    result.add(AudioRow.Folder(sourceId, displayName, sourceStatus, tracks.size))
                }
                result.addAll(tracks)
            }
        }
        return result
    }

    fun addPlaceholderTrack(sourceId: Long, uri: Uri, name: String, status: String) {
        upsertTrack(
            sourceId = sourceId,
            uri = uri.toString(),
            name = name,
            durationMs = 0L,
            mimeType = null,
            status = status
        )
    }

    private fun loadTracks(sourceId: Long, sourceStatus: String): List<AudioRow.Track> {
        val result = mutableListOf<AudioRow.Track>()
        readableDatabase.rawQuery(
            """
            SELECT id, source_id, display_name, duration_ms, selected, status, system_uri
            FROM tracks WHERE source_id=? ORDER BY display_name COLLATE NOCASE, id
            """.trimIndent(),
            arrayOf(sourceId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    AudioRow.Track(
                        id = cursor.getLong(0),
                        sourceId = cursor.getLong(1),
                        name = cursor.getString(2),
                        durationMs = cursor.getLong(3),
                        selected = cursor.getInt(4) == 1,
                        status = if (sourceStatus == STATUS_NEEDS_PERMISSION) {
                            STATUS_NEEDS_PERMISSION
                        } else if (sourceStatus == STATUS_RECHECK) {
                            STATUS_RECHECK
                        } else {
                            cursor.getString(5)
                        },
                        systemUri = cursor.getString(6)
                    )
                )
            }
        }
        return result
    }

    private fun readDuration(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try { retriever.release() } catch (_: Exception) { }
        }
    }

    private fun isAudioFile(name: String?, mimeType: String?): Boolean {
        if (mimeType?.startsWith("audio/") == true) return true
        val lower = name?.lowercase().orEmpty()
        return AUDIO_EXTENSIONS.any { lower.endsWith(it) }
    }

    companion object {
        const val SOURCE_FOLDER = "FOLDER"
        const val SOURCE_FILE = "FILE"
        const val STATUS_AVAILABLE = "AVAILABLE"
        const val STATUS_SCANNING = "SCANNING"
        const val STATUS_NEEDS_PERMISSION = "NEEDS_PERMISSION"
        const val STATUS_MISSING = "MISSING"
        const val STATUS_EMPTY = "EMPTY"
        const val STATUS_RECHECK = "RECHECK"
        const val STATUS_COPY_FAILED = "COPY_FAILED"

        private const val DATABASE_NAME = "random_ringtone_catalog.db"
        private const val DATABASE_VERSION = 2
        private const val MAX_SCAN_DEPTH = 32
        private val AUDIO_EXTENSIONS = listOf(
            ".mp3", ".m4a", ".aac", ".wav", ".ogg", ".flac",
            ".opus", ".amr", ".3gp", ".mid", ".midi", ".wma"
        )
    }
}
