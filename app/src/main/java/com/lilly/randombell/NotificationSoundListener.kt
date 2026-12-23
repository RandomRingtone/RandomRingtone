package com.lilly.randombell

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

class NotificationSoundListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)

        try {
            if (sbn.packageName == packageName) return
            if (sbn.isOngoing) return
            if ((sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
            if ((sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

            val preferences = getSharedPreferences(EVENT_PREFS, MODE_PRIVATE)
            val lastKey = preferences.getString(KEY_LAST_NOTIFICATION_KEY, null)
            val lastPostTime = preferences.getLong(KEY_LAST_NOTIFICATION_TIME, -1L)
            if (lastKey == sbn.key && lastPostTime == sbn.postTime) return

            preferences.edit()
                .putString(KEY_LAST_NOTIFICATION_KEY, sbn.key)
                .putLong(KEY_LAST_NOTIFICATION_TIME, sbn.postTime)
                .apply()

            // Notification posted is not proof that its sound played. This changes the
            // system default sound for the next notification that uses the default sound.
            RandomToneManager.applyNext(
                applicationContext,
                AudioTab.NOTIFICATION,
                "NOTIFICATION_POSTED"
            )
        } catch (e: Exception) {
            Log.e("NotificationSoundListener", "알림 게시 처리 실패", e)
        }
    }

    private companion object {
        const val EVENT_PREFS = "RandomToneEvents"
        const val KEY_LAST_NOTIFICATION_KEY = "last_notification_key"
        const val KEY_LAST_NOTIFICATION_TIME = "last_notification_post_time"
    }
}
