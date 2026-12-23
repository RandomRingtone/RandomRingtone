package com.lilly.randombell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log

class PhoneStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return

        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val preferences = context.getSharedPreferences(EVENT_PREFS, Context.MODE_PRIVATE)

        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                preferences.edit().putBoolean(KEY_INCOMING_CALL, true).apply()
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                val wasIncomingCall = preferences.getBoolean(KEY_INCOMING_CALL, false)
                if (wasIncomingCall) {
                    preferences.edit().putBoolean(KEY_INCOMING_CALL, false).apply()
                    try {
                        RandomToneManager.applyNext(
                            context.applicationContext,
                            AudioTab.RINGTONE,
                            "INCOMING_CALL_ENDED"
                        )
                    } catch (e: Exception) {
                        Log.e("PhoneStateReceiver", "통화 종료 후 벨소리 변경 실패", e)
                    }
                }
            }
        }
    }

    private companion object {
        const val EVENT_PREFS = "RandomToneEvents"
        const val KEY_INCOMING_CALL = "incoming_call_was_ringing"
    }
}
