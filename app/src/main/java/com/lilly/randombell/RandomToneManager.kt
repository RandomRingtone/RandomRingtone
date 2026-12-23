package com.lilly.randombell

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.util.Log

object RandomToneManager {
    private const val PREFS_NAME = "RandomToneState"
    private const val LOG_TAG = "RandomToneManager"

    fun prepareSelected(context: Context, catalog: AudioCatalog, tab: AudioTab) {
        val store = AudioMediaStore(context)
        catalog.getSelectedTracks(tab).forEach { track ->
            prepareTrack(context, catalog, store, track)
        }
    }

    fun prepareTrack(context: Context, catalog: AudioCatalog, trackId: Long) {
        val track = catalog.getTrackById(trackId) ?: return
        prepareTrack(context, catalog, AudioMediaStore(context), track)
    }

    private fun prepareTrack(
        context: Context,
        catalog: AudioCatalog,
        store: AudioMediaStore,
        track: SelectedAudioTrack
    ) {
        try {
            val uri = store.ensureSystemCopy(track)
            if (uri == null) {
                catalog.setTrackStatus(track.id, AudioCatalog.STATUS_COPY_FAILED)
                return
            }
            catalog.setTrackSystemUri(track.id, uri.toString())
            catalog.setTrackStatus(track.id, AudioCatalog.STATUS_AVAILABLE)
        } catch (_: SecurityException) {
            catalog.setTrackStatus(track.id, AudioCatalog.STATUS_NEEDS_PERMISSION)
        } catch (e: Exception) {
            Log.w(LOG_TAG, "시스템용 음악 사본 준비 실패: ${track.displayName}", e)
            catalog.setTrackStatus(track.id, AudioCatalog.STATUS_COPY_FAILED)
        }
    }

    fun applyNext(context: Context, tab: AudioTab, trigger: String): Boolean {
        if (!Settings.System.canWrite(context)) {
            Log.w(LOG_TAG, "WRITE_SETTINGS 권한이 없어 기본 소리를 변경하지 못했습니다.")
            return false
        }

        val catalog = AudioCatalog(context)
        val candidates = try {
            val store = AudioMediaStore(context)
            catalog.getSelectedTracks(tab).mapNotNull { track ->
                val uri = track.systemUri?.let(Uri::parse) ?: return@mapNotNull null
                if (!store.isReadable(uri)) return@mapNotNull null
                track to uri
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "랜덤 후보 조회 실패", e)
            return false
        } finally {
            // The candidate data is copied to memory before this database is closed.
        }

        if (candidates.isEmpty()) {
            catalog.close()
            Log.w(LOG_TAG, "사용 가능한 랜덤 후보가 없습니다: $tab")
            return false
        }

        val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastTrackId = preferences.getLong("last_${tab.databaseKey}", -1L)
        val withoutRepeat = candidates.filterNot { it.first.id == lastTrackId }
        val pool = if (withoutRepeat.isNotEmpty()) withoutRepeat else candidates
        val selected = pool.random()
        val type = when (tab) {
            AudioTab.RINGTONE -> RingtoneManager.TYPE_RINGTONE
            AudioTab.NOTIFICATION -> RingtoneManager.TYPE_NOTIFICATION
        }

        return try {
            RingtoneManager.setActualDefaultRingtoneUri(context, type, selected.second)
            preferences.edit()
                .putLong("last_${tab.databaseKey}", selected.first.id)
                .putString("last_name_${tab.databaseKey}", selected.first.displayName)
                .putString("last_trigger_${tab.databaseKey}", trigger)
                .putLong("last_time_${tab.databaseKey}", System.currentTimeMillis())
                .apply()
            true
        } catch (e: Exception) {
            Log.e(LOG_TAG, "기본 소리 변경 실패", e)
            false
        } finally {
            catalog.close()
        }
    }
}
